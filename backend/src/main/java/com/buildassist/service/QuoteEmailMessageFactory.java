package com.buildassist.service;

import com.buildassist.model.CompanyProfile;
import jakarta.activation.DataHandler;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import jakarta.mail.util.ByteArrayDataSource;
import org.springframework.stereotype.Component;

import java.util.Properties;

@Component
public class QuoteEmailMessageFactory {

    private final MiraEmailTemplate emailTemplate;

    public QuoteEmailMessageFactory(MiraEmailTemplate emailTemplate) {
        this.emailTemplate = emailTemplate;
    }

    public MimeMessage create(
            String fromAddress,
            String toAddress,
            String subject,
            byte[] pdf,
            String filename,
            String clientName,
            CompanyProfile profile) throws MessagingException {
        MimeMessage message = new MimeMessage(Session.getDefaultInstance(new Properties(), null));
        message.setFrom(new InternetAddress(fromAddress));
        message.addRecipient(MimeMessage.RecipientType.TO, new InternetAddress(toAddress));
        message.setSubject(subject, "UTF-8");

        String salutation = clientName == null || clientName.isBlank() ? "Érdeklődő" : clientName;
        String companyName = profile == null || profile.getCompanyName() == null
                || profile.getCompanyName().isBlank() ? null : profile.getCompanyName().trim();
        String offerIntroduction = companyName == null
                ? "Csatoltan küldjük az Ön részére készített árajánlatot."
                : "Csatoltan küldjük Önnek a " + companyName + " által készített árajánlatot.";
        String introduction = "Tisztelt " + salutation + "!\n\n"
                + offerIntroduction + "\n\n"
                + "Amennyiben kérdése merülne fel, készséggel állunk rendelkezésére.";
        String signature = buildSignature(profile);
        String plainText = introduction + "\n\n" + signature;
        String htmlText = emailTemplate.render(
                "Az árajánlatot PDF formátumban csatoltuk.",
                "ÁRAJÁNLAT",
                "Elkészült az árajánlat",
                introduction,
                null,
                null,
                "Az árajánlatot PDF formátumban csatoltuk ehhez az e-mailhez.",
                "Kérdés esetén keresse bizalommal az ajánlat aláírásában megadott kapcsolattartót.",
                signature);

        MimeBodyPart plainPart = new MimeBodyPart();
        plainPart.setText(plainText, "UTF-8");
        MimeBodyPart htmlPart = new MimeBodyPart();
        htmlPart.setContent(htmlText, "text/html; charset=UTF-8");
        MimeMultipart alternative = new MimeMultipart("alternative");
        alternative.addBodyPart(plainPart);
        alternative.addBodyPart(htmlPart);
        MimeBodyPart bodyPart = new MimeBodyPart();
        bodyPart.setContent(alternative);

        MimeBodyPart attachmentPart = new MimeBodyPart();
        attachmentPart.setDataHandler(new DataHandler(new ByteArrayDataSource(pdf, "application/pdf")));
        attachmentPart.setFileName(filename);
        attachmentPart.setDisposition(MimeBodyPart.ATTACHMENT);

        MimeMultipart multipart = new MimeMultipart();
        multipart.addBodyPart(bodyPart);
        multipart.addBodyPart(attachmentPart);
        message.setContent(multipart);
        message.saveChanges();
        return message;
    }

    private String buildSignature(CompanyProfile profile) {
        StringBuilder signature = new StringBuilder("Üdvözlettel,");
        if (profile != null && profile.getOfferorName() != null && !profile.getOfferorName().isBlank()) {
            signature.append('\n').append(profile.getOfferorName());
        }
        if (profile != null && profile.getCompanyName() != null && !profile.getCompanyName().isBlank()) {
            signature.append('\n').append(profile.getCompanyName());
        }
        if (profile != null && profile.getOfferorPhone() != null && !profile.getOfferorPhone().isBlank()) {
            signature.append("\nTelefon: ").append(profile.getOfferorPhone());
        }
        return signature.toString();
    }
}
