package com.buildassist.service;

import com.buildassist.model.CompanyProfile;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuoteEmailMessageFactoryTest {

    @Test
    void createsBrandedHtmlAndPlainEmailWithPdfAttachmentAndOfferorSignature() throws Exception {
        CompanyProfile profile = new CompanyProfile();
        profile.setCompanyName("Mira Építő Kft.");
        profile.setOfferorName("Kovács János");
        profile.setOfferorPhone("+36 30 123 4567");
        byte[] pdf = "%PDF-test".getBytes(StandardCharsets.US_ASCII);

        MimeMessage message = new QuoteEmailMessageFactory(new MiraEmailTemplate()).create(
            "sender@example.com",
            "client@example.com",
            "Re: Árajánlatkérés",
            pdf,
            "arajanlat-12.pdf",
            "Teszt Megrendelő",
            profile
        );

        MimeMultipart multipart = (MimeMultipart) message.getContent();
        assertEquals(2, multipart.getCount());
        MimeMultipart alternative = (MimeMultipart) multipart.getBodyPart(0).getContent();
        assertEquals(2, alternative.getCount());
        String text = (String) alternative.getBodyPart(0).getContent();
        String html = (String) alternative.getBodyPart(1).getContent();
        assertTrue(text.contains("Tisztelt Teszt Megrendelő!"));
        assertTrue(text.contains("Csatoltan küldjük Önnek a Mira Építő Kft. által készített árajánlatot."));
        assertTrue(text.contains("Kovács János\nMira Építő Kft.\nTelefon: +36 30 123 4567"));
        assertTrue(html.contains("MIRA"));
        assertTrue(html.contains("Elk"));
        assertTrue(html.contains("Mira") && html.contains("Kft."));
        assertTrue(html.contains("Kov"));
        assertTrue(html.contains("+36 30 123 4567"));

        MimeBodyPart attachment = (MimeBodyPart) multipart.getBodyPart(1);
        assertTrue(attachment.getContentType().startsWith("application/pdf"));
        assertEquals("arajanlat-12.pdf", attachment.getFileName());
        assertArrayEquals(pdf, attachment.getInputStream().readAllBytes());
        assertEquals("client@example.com", message.getRecipients(MimeMessage.RecipientType.TO)[0].toString());
    }
}
