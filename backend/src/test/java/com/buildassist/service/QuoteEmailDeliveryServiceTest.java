package com.buildassist.service;

import com.buildassist.config.AppProperties;
import com.buildassist.model.Email;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class QuoteEmailDeliveryServiceTest {

    @Mock private JavaMailSender mailSender;

    @Test
    void sendsQuoteFromConfiguredAddressWithPdfAttachment() throws Exception {
        QuoteEmailDeliveryService service = service("quotes@example.test");
        Email email = new Email();
        email.setFromAddress("customer@example.test");
        email.setSubject("Ajánlatkérés");
        byte[] pdf = "%PDF-test".getBytes(StandardCharsets.US_ASCII);

        service.sendQuote(email, pdf, "arajanlat-81.pdf", "Teszt Ügyfél", null);

        ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender).send(captor.capture());
        MimeMessage message = captor.getValue();
        assertEquals("quotes@example.test", message.getFrom()[0].toString());
        assertEquals("customer@example.test", message.getRecipients(MimeMessage.RecipientType.TO)[0].toString());
        assertEquals("Re: Ajánlatkérés", message.getSubject());
        MimeMultipart parts = (MimeMultipart) message.getContent();
        var attachment = parts.getBodyPart(1);
        assertEquals("arajanlat-81.pdf", attachment.getFileName());
        assertArrayEquals(pdf, attachment.getInputStream().readAllBytes());
    }

    @Test
    void exposesSmtpDeliveryFailure() throws Exception {
        QuoteEmailDeliveryService service = service("quotes@example.test");
        Email email = new Email();
        email.setFromAddress("customer@example.test");
        doThrow(new MailSendException("SMTP unavailable"))
                .when(mailSender).send(any(MimeMessage.class));

        assertThrows(MailSendException.class,
                () -> service.sendQuote(email, new byte[0], "quote.pdf", null, null));
    }

    private QuoteEmailDeliveryService service(String fromAddress) {
        AppProperties properties = new AppProperties();
        properties.getQuoteEmail().setFromAddress(fromAddress);
        return new QuoteEmailDeliveryService(
                mailSender, new QuoteEmailMessageFactory(new MiraEmailTemplate()), properties);
    }
}
