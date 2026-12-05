package com.globallogix.notifications;

import com.globallogix.kafka.NotificationKafkaListener;
import com.globallogix.kafka.events.PaymentEventDto;
import com.globallogix.service.EmailLookup;
import com.globallogix.service.EmailService;
import com.globallogix.service.SendMailService;
import jakarta.mail.Message;
import jakarta.mail.Multipart;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
        when(mailSender.createMimeMessage()).thenAnswer(invocation -> new MimeMessage(Session.getInstance(new Properties())));
        var resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setCharacterEncoding("UTF-8");
        var templates = new SpringTemplateEngine();
        templates.setTemplateResolver(resolver);
        var emailLookup = mock(EmailLookup.class);
        when(emailLookup.getEmail(7L)).thenReturn("sender@example.test");
        listener = new NotificationKafkaListener(new EmailService(mailService, templates), emailLookup);
    }

    @Test
    void sendsThePaymentLinkInBothEmailFormatsToTheSender() throws Exception {
        listener.sendPaymentUrlToSender(paymentEvent());

        var email = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender).send(email.capture());
        var message = email.getValue();
        message.saveChanges();
        assertEquals("sender@example.test", message.getRecipients(Message.RecipientType.TO)[0].toString());
        var mixed = (Multipart) message.getContent();
        var alternative = (Multipart) mixed.getBodyPart(0).getContent();
        var text = alternative.getBodyPart(0);
        var html = alternative.getBodyPart(1);
        assertTrue(text.isMimeType("text/plain"));
        assertTrue(html.isMimeType("text/html"));
        assertTrue(text.getContent().toString().contains(LINK));
        assertTrue(html.getContent().toString().contains("href=\"" + LINK + "\""));
    }

    @Test
    void letsKafkaRetryWhenSmtpFails() {
        doThrow(new MailSendException("SMTP unavailable")).when(mailSender).send(any(MimeMessage.class));

        assertThrows(MailSendException.class, () -> listener.sendPaymentUrlToSender(paymentEvent()));
    }

    private static ConsumerRecord<String, PaymentEventDto> paymentEvent() {
        return new ConsumerRecord<>("payment-notification", 0, 0, "42", new PaymentEventDto(7L, LINK, 42L));
    }
}
