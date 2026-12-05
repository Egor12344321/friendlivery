package com.globallogix.service;

public interface MailDelivery {

    void sendSimpleMail(String email, String subject, String text);

    void sendHtmlMail(String email, String subject, String plainText, String html);
}
