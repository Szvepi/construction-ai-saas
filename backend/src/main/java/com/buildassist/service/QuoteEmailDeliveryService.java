package com.buildassist.service;

import com.buildassist.config.AppProperties;
import com.buildassist.model.CompanyProfile;
import com.buildassist.model.Email;
import jakarta.mail.MessagingException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

@Service
public class QuoteEmailDeliveryService {

    private final JavaMailSender mailSender;
    private final QuoteEmailMessageFactory messageFactory;
    private final AppProperties.QuoteEmail quoteEmailProperties;

    public QuoteEmailDeliveryService(
            JavaMailSender mailSender,
            QuoteEmailMessageFactory messageFactory,
            AppProperties appProperties) {
        this.mailSender = mailSender;
        this.messageFactory = messageFactory;
        this.quoteEmailProperties = appProperties.getQuoteEmail();
    }

    public void sendQuote(
            Email email,
            byte[] pdf,
            String filename,
            String clientName,
            CompanyProfile profile) throws MessagingException {
        String recipient = email.getCustomerEmail();
        if (recipient == null || recipient.isBlank()) {
            recipient = email.getFromAddress();
        }
        if (recipient == null || recipient.isBlank()) {
            throw new IllegalArgumentException("Az ajánlat elküldéséhez ügyfél e-mail-cím szükséges.");
        }
        String subject = email.getSource() == com.buildassist.model.EmailSource.MANUAL
                ? "Árajánlat" + (email.getSubject() == null ? "" : ": " + email.getSubject())
                : "Re: " + (email.getSubject() == null ? "(no subject)" : email.getSubject());
        mailSender.send(messageFactory.create(
                quoteEmailProperties.getFromAddress(),
                recipient,
                subject,
                pdf,
                filename,
                clientName,
                profile));
    }
}
