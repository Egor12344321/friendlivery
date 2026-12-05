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
        String subject = "New delivery created successfully";
        String text = """
                Congratulations! Your delivery: %s created successfully
                """.formatted(deliveryId);
        log.info("EMAIL-SERVICE: Sending delivery creation to: {}", email);
        sendMailService.sendSimpleMail(email, subject, text);
    }

    @Override
    public void sendMatchedDelivery(Long deliveryId, String courierEmail) {
        String subject = "New matched delivery " + deliveryId;
        log.info("NOTIFICATION_matched: To: {}, Subject: {}", courierEmail, subject);
    }

    @Override
    public void sendDeliveryAssigned(Long deliveryId, String courierEmail) {
        String subject = "Delivery Assigned " + deliveryId;
        log.info("NOTIFICATION1: To: {}, Subject: {}", courierEmail, subject);
    }

    @Override
    public void sendHandoverConfirmedToSender(Long deliveryId, String email) {
        String subject = "Handover Confirmed " + deliveryId;
        log.info("NOTIFICATION2: To: {}, Subject: {}", email, subject);
    }

    @Override
    public void sendHandoverConfirmedToCourier(Long deliveryId, String email) {
        String subject = "Delivery Details " + deliveryId;
        log.info("NOTIFICATION3: To: {}, Subject: {}", email, subject);
    }

    @Override
    public void sendDeliveryCompletedToSender(Long deliveryId, String email) {
        String subject = "Delivery Completed " + deliveryId;
        log.info("NOTIFICATION4: To: {}, Subject: {}", email, subject);
    }

    @Override
    public void sendDeliveryCompletedToCourier(Long deliveryId, String email) {
        String subject = "Payment Processed " + deliveryId;
        log.info("NOTIFICATION5: To: {}, Subject: {}", email, subject);
    }

    @Override
    public void sendDeliveryCancelled(Long deliveryId, String email) {
        String subject = "Delivery Cancelled " + deliveryId;
        log.info("NOTIFICATION6: To: {}, Subject: {}", email, subject);
    }

    @Override
    public void sendDeliveryCancelledToCourier(Long deliveryId, String email) {
        String subject = "Delivery Cancelled " + deliveryId;
        log.info("NOTIFICATION7: To: {}, Subject: {}", email, subject);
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
        var context = new Context(Locale.forLanguageTag("ru"), Map.of(
                "deliveryId", deliveryId,
                "confirmationUrl", confirmationUrl
        ));
        String html = templates.process("mail/payment-confirmation", context);
        sendMailService.sendHtmlMail(senderEmail, subject, plainText, html);
    }
}
