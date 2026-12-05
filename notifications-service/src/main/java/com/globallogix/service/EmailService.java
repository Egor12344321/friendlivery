package com.globallogix.service;


import lombok.RequiredArgsConstructor;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.thymeleaf.ITemplateEngine;
import org.thymeleaf.context.Context;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Map;

@Service
@Slf4j
@RequiredArgsConstructor
public class EmailService implements DeliveryEmailNotifications {
    private static final Locale RUSSIAN = Locale.forLanguageTag("ru");

    private final MailDelivery sendMailService;
    private final ITemplateEngine templates;


    public void sendDeliveryOfferEmail(String email, String route, BigDecimal price){
        String subject = "Новая доставка для вас!";
        String text = """
            Появилась новая доставка!
            
            Маршрут: %s
            Стоимость: %s
            
            Успейте первым - доставки быстро разбирают!""".formatted(route, price);
        log.info("EMAIL-SERVICE: Sending delivery offer to {}", email);
        sendMailService.sendSimpleMail(email, subject, text);
    }
    @Override
    public void sendDeliveryCreated(Long deliveryId, String email){
        sendDeliveryUpdate(deliveryId, email, "Заявка на доставку создана",
                "Мы начали поиск курьера. Сообщим, когда он возьмёт доставку.");
    }

    @Override
    public void sendMatchedDelivery(Long deliveryId, String courierEmail) {
        sendDeliveryUpdate(deliveryId, courierEmail, "Новая доставка по вашему маршруту",
                "Откройте заявку в Friendlivery, чтобы посмотреть детали и взять доставку.");
    }

    @Override
    public void sendDeliveryAssignedToSender(Long deliveryId, String senderEmail) {
        sendDeliveryUpdate(deliveryId, senderEmail, "Курьер найден",
                "Договоритесь с курьером о встрече и подтвердите передачу в Friendlivery.");
    }

    @Override
    public void sendDeliveryAssignedToCourier(Long deliveryId, String courierEmail) {
        sendDeliveryUpdate(deliveryId, courierEmail, "Вы взяли доставку",
                "Договоритесь с отправителем о встрече. При передаче посылки отсканируйте его QR-код.");
    }

    @Override
    public void sendHandoverConfirmedToSender(Long deliveryId, String email) {
        sendDeliveryUpdate(deliveryId, email, "Подготовьте посылку к передаче",
                "Подтвердите оплату по ссылке из отдельного письма. На встрече покажите курьеру QR-код передачи.");
    }

    @Override
    public void sendHandoverConfirmedToCourier(Long deliveryId, String email) {
        sendDeliveryUpdate(deliveryId, email, "Посылка ожидает приёма",
                "При встрече отсканируйте QR-код отправителя. Приём подтвердится после проверки резерва оплаты.");
    }

    @Override
    public void sendDeliveryCompletedToSender(Long deliveryId, String email) {
        sendDeliveryUpdate(deliveryId, email, "Посылка доставлена",
                "Вручение посылки подтверждено. Спасибо, что воспользовались Friendlivery.");
    }

    @Override
    public void sendDeliveryCompletedToCourier(Long deliveryId, String email) {
        sendDeliveryUpdate(deliveryId, email, "Доставка завершена",
                "Отправитель подтвердил вручение посылки. Спасибо за доставку.");
    }

    @Override
    public void sendDeliveryCancelled(Long deliveryId, String email) {
        sendDeliveryUpdate(deliveryId, email, "Доставка отменена",
                "Заявка закрыта. Её статус можно посмотреть в Friendlivery.");
    }

    @Override
    public void sendDeliveryCancelledToCourier(Long deliveryId, String email) {
        sendDeliveryUpdate(deliveryId, email, "Доставка отменена",
                "Заявка закрыта. Встреча с отправителем по этой доставке больше не требуется.");
    }

    @Override
    public void sendPaymentUrl(Long deliveryId, String senderEmail, String confirmationUrl) {
        String subject = "Оплата доставки №" + deliveryId;
        String plainText = """
                Подтвердите оплату доставки №%s в ЮKassa.

                Сумма будет зарезервирована до списания после подтверждения вручения.

                Ссылка на оплату
                %s
                """.formatted(deliveryId, confirmationUrl);
        var context = new Context(RUSSIAN, Map.of(
                "deliveryId", deliveryId,
                "confirmationUrl", confirmationUrl
        ));
        String html = templates.process("mail/payment-confirmation", context);
        sendMailService.sendHtmlMail(senderEmail, subject, plainText, html);
    }

    private void sendDeliveryUpdate(Long deliveryId, String email, String title, String message) {
        String subject = "%s · Доставка №%s".formatted(title, deliveryId);
        String plainText = "%s%n%n%s".formatted(subject, message);
        var context = new Context(RUSSIAN, Map.of(
                "deliveryId", deliveryId,
                "title", title,
                "message", message
        ));
        String html = templates.process("mail/delivery-update", context);
        sendMailService.sendHtmlMail(email, subject, plainText, html);
    }
}
