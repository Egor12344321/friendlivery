-- Старый обработчик мог создать несколько чатов одной доставки.
-- Объединяем только чаты с одинаковыми участниками.
DO $$
BEGIN
    IF EXISTS (
        SELECT delivery_id
        FROM chats
        GROUP BY delivery_id
        HAVING COUNT(DISTINCT (sender_id, courier_id)) > 1
    ) THEN
        RAISE EXCEPTION 'Duplicate chats have different participants';
    END IF;
END;
$$;

WITH canonical_chats AS (
    SELECT delivery_id, MIN(id) AS chat_id
    FROM chats
    GROUP BY delivery_id
)
UPDATE messages message
SET chat_id = canonical.chat_id
FROM chats duplicate
JOIN canonical_chats canonical ON canonical.delivery_id = duplicate.delivery_id
WHERE message.chat_id = duplicate.id AND duplicate.id <> canonical.chat_id;

DELETE FROM chats duplicate
USING chats earlier
WHERE duplicate.delivery_id = earlier.delivery_id AND duplicate.id > earlier.id;

ALTER TABLE chats ADD CONSTRAINT uq_chats_delivery UNIQUE (delivery_id);

ALTER TABLE messages
    ALTER COLUMN sender_id DROP NOT NULL,
    ADD COLUMN system_event VARCHAR(255),
    ADD CONSTRAINT uq_messages_system_event UNIQUE (chat_id, system_event);

CREATE INDEX idx_messages_chat_history ON messages (chat_id, id);
