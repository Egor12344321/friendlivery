package com.globallogix.notifications;

import com.globallogix.kafka.NotificationKafkaListener;
import com.globallogix.kafka.events.PaymentEventDto;
import com.globallogix.service.EmailLookup;
import com.globallogix.service.EmailService;
import com.globallogix.service.SendMailService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentEmailTest {
    private static final String LINK = "https://yookassa.example/confirmation";
    private final JavaMailSender mailSender = mock(JavaMailSender.class);
    private NotificationKafkaListener listener;

    @BeforeEach
    void setUp() {
        var mailService = new SendMailService(mailSender);
        ReflectionTestUtils.setField(mailService, "from", "friendlivery@example.test");
        var emailLookup = mock(EmailLookup.class);
        when(emailLookup.getEmail(7L)).thenReturn("sender@example.test");
        listener = new NotificationKafkaListener(new EmailService(mailService), emailLookup);
    }

    @Test
    void sendsThePaymentLinkFromTheKafkaEventToTheSender() {
        listener.sendPaymentUrlToSender(paymentEvent());

        var email = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(email.capture());
        assertArrayEquals(new String[]{"sender@example.test"}, email.getValue().getTo());
        assertTrue(email.getValue().getText().contains(LINK));
    }

    @Test
    void letsKafkaRetryWhenSmtpFails() {
        doThrow(new MailSendException("SMTP unavailable")).when(mailSender).send(any(SimpleMailMessage.class));

        assertThrows(MailSendException.class, () -> listener.sendPaymentUrlToSender(paymentEvent()));
    }

    private static ConsumerRecord<String, PaymentEventDto> paymentEvent() {
        return new ConsumerRecord<>("payment-notification", 0, 0, "42", new PaymentEventDto(7L, LINK, 42L));
    }
}
