package com.buildassist.service;

import com.buildassist.dto.EmailDtos;
import com.buildassist.model.Email;
import com.buildassist.model.EmailCategory;
import com.buildassist.model.EmailDraft;
import com.buildassist.model.EmailSource;
import com.buildassist.model.GmailConnection;
import com.buildassist.model.User;
import com.buildassist.repository.EmailDraftRepository;
import com.buildassist.repository.EmailRepository;
import com.buildassist.repository.GmailConnectionRepository;
import com.buildassist.repository.UserRepository;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EmailServiceSearchTest {

    @Mock
    private EmailRepository emailRepository;
    @Mock
    private EmailDraftRepository emailDraftRepository;
    @Mock
    private GmailConnectionRepository gmailConnectionRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private AiDraftService aiDraftService;

    private EmailService emailService;

    @BeforeEach
    void setUp() {
        emailService = new EmailService(
                emailRepository,
                emailDraftRepository,
                gmailConnectionRepository,
                userRepository,
                aiDraftService);
    }

    @Test
    void manualRequestUsesAClassificationOriginAllowedByTheDatabase() {
        User user = new User();
        user.setId(5L);
        when(userRepository.findById(5L)).thenReturn(Optional.of(user));
        when(emailRepository.save(any(Email.class))).thenAnswer(invocation -> {
            Email email = invocation.getArgument(0);
            email.setId(41L);
            return email;
        });
        when(emailDraftRepository.findTopByEmailIdOrderByCreatedAtDesc(41L))
                .thenReturn(Optional.empty());

        emailService.createManualRequest(5L, new EmailDtos.CreateManualRequest(
                "Ajánlatkérés", "Szobafestés", "client@example.test"));

        ArgumentCaptor<Email> emailCaptor = ArgumentCaptor.forClass(Email.class);
        verify(emailRepository).save(emailCaptor.capture());
        assertEquals(EmailSource.MANUAL, emailCaptor.getValue().getSource());
        assertEquals("MANUAL", emailCaptor.getValue().getClassificationQueueType());
        assertEquals("MANUAL", emailCaptor.getValue().getClassificationOrigin());
    }

    @Test
    void searchUsesAuthenticatedUserIdAndEscapesSearchWildcards() {
        when(emailRepository.searchEmailsAscending(eq(5L), eq("%a!!b!%!_%"), eq("QUOTE_REQUEST"),
                eq("PENDING_REVIEW"), any()))
                .thenReturn(Page.empty(PageRequest.of(0, 25)));
        when(emailRepository.countSearchEmailsByCategory(5L, "%a!!b!%!_%"))
                .thenReturn(List.of());
        when(emailRepository.countReviewEmails(5L, "%a!!b!%!_%")).thenReturn(3L);

        var response = emailService.searchEmails(
                5L, " A!B%_ ", EmailCategory.QUOTE_REQUEST,
                "PENDING_REVIEW", 0, 25, "receivedAt", "ASC");

        assertEquals(0, response.totalElements());
        assertEquals(0, response.categoryCounts().get(EmailCategory.QUOTE_REQUEST));
        assertEquals(5, response.categoryCounts().size());
        assertEquals(3, response.reviewCount());
        verify(emailRepository).searchEmailsAscending(eq(5L), any(), any(), any(), any());
        verify(emailDraftRepository, never()).findTopByEmailIdOrderByCreatedAtDesc(any());
    }

    @Test
    void searchRunsWithoutAGmailConnection() {
        when(emailRepository.searchEmailsDescending(eq(8L), eq(null), eq(null), eq(null), any()))
                .thenReturn(Page.empty(PageRequest.of(2, 25)));
        when(emailRepository.countSearchEmailsByCategory(8L, null)).thenReturn(List.of());
        when(emailRepository.countReviewEmails(8L, null)).thenReturn(0L);

        var response = emailService.searchEmails(8L, null, null, null, 2, 25, "receivedAt", "desc");

        assertEquals(2, response.page());
        assertEquals(25, response.size());
        assertEquals(0, response.totalElements());
        verify(emailRepository).searchEmailsDescending(eq(8L), eq(null), eq(null), eq(null), any());
    }

    @Test
    void searchDefaultsToNewestModificationDate() {
        when(emailRepository.searchEmailsByModifiedAtDescending(eq(8L), eq(null), eq(null), eq(null), any()))
                .thenReturn(Page.empty(PageRequest.of(0, 25)));
        when(emailRepository.countSearchEmailsByCategory(8L, null)).thenReturn(List.of());
        when(emailRepository.countReviewEmails(8L, null)).thenReturn(0L);

        emailService.searchEmails(8L, null, null, null, 0, 25, null, "desc");

        verify(emailRepository).searchEmailsByModifiedAtDescending(eq(8L), eq(null), eq(null), eq(null), any());
    }

    @Test
    void quoteLifecycleFilterAndCountsArePassedThrough() {
        when(emailRepository.searchEmailsDescending(
                eq(5L), eq(null), eq("QUOTE_REQUEST"), eq("QUOTE_ACCEPTED"), any()))
                .thenReturn(Page.empty(PageRequest.of(0, 25)));
        when(emailRepository.countSearchEmailsByCategory(5L, null)).thenReturn(List.of());
        when(emailRepository.countReviewEmails(5L, null)).thenReturn(0L);
        EmailRepository.QuoteLifecycleCount acceptedCount =
                org.mockito.Mockito.mock(EmailRepository.QuoteLifecycleCount.class);
        when(acceptedCount.getStatus()).thenReturn("QUOTE_ACCEPTED");
        when(acceptedCount.getCount()).thenReturn(3L);
        when(emailRepository.countQuoteLifecycleStatuses(5L, null)).thenReturn(List.of(acceptedCount));

        var response = emailService.searchEmails(
                5L, null, EmailCategory.QUOTE_REQUEST, "QUOTE_ACCEPTED", 0, 25, "receivedAt", "desc");

        assertEquals(3L, response.quoteLifecycleCounts().get("QUOTE_ACCEPTED"));
        assertEquals(0L, response.quoteLifecycleCounts().get("QUOTE_IN_PROGRESS"));
        verify(emailRepository).searchEmailsDescending(
                5L, null, "QUOTE_REQUEST", "QUOTE_ACCEPTED", PageRequest.of(0, 25));
    }

    @Test
    void emailDetailsReturnSavedNotesWithoutTreatingThemAsAnAnalyzedDraft() {
        GmailConnection connection = new GmailConnection();
        connection.setId(77L);
        Email email = new Email();
        email.setId(42L);
        email.setGmailConnection(connection);
        email.setSource(EmailSource.GMAIL);
        email.setEmailReceivedAt(OffsetDateTime.parse("2026-10-20T10:00:00Z"));
        when(emailRepository.findByIdAndUserId(42L, 5L)).thenReturn(Optional.of(email));

        EmailDraft notesDraft = new EmailDraft();
        notesDraft.setAdditionalNotes("Telefonon egyeztetett kiegészítés");
        when(emailDraftRepository.findTopByEmailIdOrderByCreatedAtDesc(42L))
                .thenReturn(Optional.of(notesDraft));

        var response = emailService.getEmail(5L, 42L);

        assertEquals("Telefonon egyeztetett kiegészítés", response.additionalNotes());
        assertNull(response.draftEmail());
    }

    @Test
    void reviewFilterAndCounterUseAuthenticatedUserId() {
        when(emailRepository.searchEmailsDescending(eq(14L), eq("%roof%"),
                eq(null), eq("REVIEW"), any()))
                .thenReturn(Page.empty(PageRequest.of(0, 25)));
        when(emailRepository.countSearchEmailsByCategory(14L, "%roof%")).thenReturn(List.of());
        when(emailRepository.countReviewEmails(14L, "%roof%")).thenReturn(2L);

        var response = emailService.searchEmails(14L, "roof", null, "REVIEW", 0, 25, "receivedAt", "desc");

        assertEquals(2, response.reviewCount());
        verify(emailRepository).searchEmailsDescending(14L, "%roof%", null, "REVIEW", PageRequest.of(0, 25));
        verify(emailRepository).countReviewEmails(14L, "%roof%");
    }

    @Test
    void mapsNativeSearchInstantToUtcOffsetDateTime() {
        EmailRepository.SearchRow row = org.mockito.Mockito.mock(EmailRepository.SearchRow.class);
        Instant receivedAt = Instant.parse("2026-10-22T14:15:16Z");
        when(row.getId()).thenReturn(22L);
        when(row.getSubject()).thenReturn("Test subject");
        when(row.getFromAddress()).thenReturn("sender@example.com");
        when(row.getReceivedAt()).thenReturn(receivedAt);
        when(row.getModifiedAt()).thenReturn(receivedAt.plusSeconds(60));
        when(row.getReplied()).thenReturn(false);
        when(row.getCategory()).thenReturn("SPAM");
        when(row.getSource()).thenReturn("GMAIL");
        when(emailRepository.searchEmailsDescending(eq(9L), any(), eq("SPAM"), eq(null), any()))
                .thenReturn(new PageImpl<>(List.of(row), PageRequest.of(0, 25), 1));
        when(emailRepository.countSearchEmailsByCategory(9L, null)).thenReturn(List.of());
        when(emailRepository.countReviewEmails(9L, null)).thenReturn(0L);

        var response = emailService.searchEmails(9L, null, EmailCategory.SPAM, null, 0, 25, "receivedAt", "desc");

        assertEquals(OffsetDateTime.of(2026, 10, 22, 14, 15, 16, 0, ZoneOffset.UTC),
                response.content().getFirst().receivedAt());
        assertEquals(OffsetDateTime.of(2026, 10, 22, 14, 16, 16, 0, ZoneOffset.UTC),
                response.content().getFirst().modifiedAt());
    }

    @Test
    void rejectsOutOfRangePaginationAndUnsupportedDirection() {
        assertThrows(IllegalArgumentException.class,
                () -> emailService.searchEmails(1L, null, null, null, -1, 25, "receivedAt", "desc"));
        assertThrows(IllegalArgumentException.class,
                () -> emailService.searchEmails(1L, null, null, null, 0, 101, "receivedAt", "desc"));
        assertThrows(IllegalArgumentException.class,
                () -> emailService.searchEmails(1L, null, null, null, 0, 25, "receivedAt", "sideways"));
        assertThrows(IllegalArgumentException.class,
                () -> emailService.searchEmails(1L, null, null, null, 0, 25, "unknown", "desc"));
        assertThrows(IllegalArgumentException.class,
                () -> emailService.searchEmails(1L, null, null, "UNKNOWN", 0, 25, "receivedAt", "desc"));
    }

    @Test
    void listReturnsOwnedSummaryRowsWithoutGmailConnection() {
        Email email = new Email();
        email.setId(12L);
        email.setSubject("Legacy inbox item");
        email.setFromAddress("sender@example.com");
        email.setEmailReceivedAt(OffsetDateTime.of(2026, 10, 20, 10, 0, 0, 0, ZoneOffset.UTC));
        email.setCategory(EmailCategory.QUOTE_REQUEST);
        email.setSource(EmailSource.GMAIL);
        EmailDraft draft = new EmailDraft();
        draft.setStatus(EmailDraft.DraftStatus.PENDING_REVIEW);
        draft.setQuoteSnapshotJson("{}");
        when(emailRepository.findByUserIdOrderByEmailReceivedAtDescIdDesc(5L))
                .thenReturn(List.of(email));
        when(emailDraftRepository.findTopByEmailIdOrderByCreatedAtDesc(12L))
                .thenReturn(Optional.of(draft));

        var response = emailService.listEmails(5L);

        assertEquals(1, response.size());
        assertEquals(12L, response.getFirst().id());
        assertEquals("Legacy inbox item", response.getFirst().subject());
        assertEquals(EmailCategory.QUOTE_REQUEST, response.getFirst().category());
        assertEquals(EmailDraft.DraftStatus.PENDING_REVIEW, response.getFirst().draftStatus());
        assertFalse(response.getFirst().hasSentQuote());
        assertNull(response.getFirst().quoteResponseStatus());
    }

    @Test
    void quoteResponseCanOnlyBeSetOnAnOwnedSentQuote() {
        Email email = new Email();
        email.setId(42L);
        email.setSource(EmailSource.MANUAL);
        EmailDraft sentDraft = new EmailDraft();
        sentDraft.setId(90L);
        sentDraft.setStatus(EmailDraft.DraftStatus.SENT);
        when(emailRepository.findByIdAndUserId(42L, 5L)).thenReturn(Optional.of(email));
        when(emailDraftRepository.findFirstByEmailIdAndStatusOrderBySentAtDescIdDesc(
                42L, EmailDraft.DraftStatus.SENT)).thenReturn(Optional.of(sentDraft));

        var response = emailService.updateQuoteResponse(
                5L, 42L, EmailDraft.QuoteResponseStatus.ACCEPTED);

        assertEquals(42L, response.emailId());
        assertEquals(EmailDraft.QuoteResponseStatus.ACCEPTED, response.status());
        assertEquals(EmailDraft.QuoteResponseStatus.ACCEPTED, sentDraft.getQuoteResponseStatus());
        verify(emailDraftRepository).save(sentDraft);
    }

    @Test
    void quoteResponseCannotBeSetBeforeAnOfferHasBeenSent() {
        Email email = new Email();
        email.setId(42L);
        when(emailRepository.findByIdAndUserId(42L, 5L)).thenReturn(Optional.of(email));
        when(emailDraftRepository.findFirstByEmailIdAndStatusOrderBySentAtDescIdDesc(
                42L, EmailDraft.DraftStatus.SENT)).thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class, () -> emailService.updateQuoteResponse(
                5L, 42L, EmailDraft.QuoteResponseStatus.REJECTED));
        verify(emailDraftRepository, never()).save(any(EmailDraft.class));
    }

    @Test
    void categoryCannotBeChangedForManualRequests() {
        Email email = new Email();
        email.setId(42L);
        email.setSource(EmailSource.MANUAL);
        when(emailRepository.findByIdAndUserId(42L, 5L)).thenReturn(Optional.of(email));

        assertThrows(IllegalArgumentException.class,
                () -> emailService.updateCategory(5L, 42L, EmailCategory.SPAM));
        verify(emailRepository, never()).save(any(Email.class));
    }

    @Test
    void manualRequestTextCanBeUpdatedAndIsTrimmed() {
        Email email = new Email();
        email.setId(42L);
        email.setSource(EmailSource.MANUAL);
        email.setBodyText("Eredeti kérés");
        when(emailRepository.findByIdAndUserId(42L, 5L)).thenReturn(Optional.of(email));
        when(emailRepository.save(email)).thenReturn(email);

        var response = emailService.updateManualRequestText(5L, 42L, "  Eredeti kérés\nPlusz információ  ");

        assertEquals(42L, response.id());
        assertEquals("Eredeti kérés\nPlusz információ", response.bodyText());
        assertEquals(response.bodyText(), email.getBodyText());
        verify(emailRepository).save(email);
    }

    @Test
    void manualRequestTextCannotBeUpdatedForGmailOrWithInvalidText() {
        Email gmailEmail = new Email();
        gmailEmail.setId(42L);
        gmailEmail.setSource(EmailSource.GMAIL);
        when(emailRepository.findByIdAndUserId(42L, 5L)).thenReturn(Optional.of(gmailEmail));

        assertThrows(IllegalArgumentException.class,
                () -> emailService.updateManualRequestText(5L, 42L, "Módosított szöveg"));
        verify(emailRepository, never()).save(any(Email.class));

        Email manualEmail = new Email();
        manualEmail.setId(43L);
        manualEmail.setSource(EmailSource.MANUAL);
        when(emailRepository.findByIdAndUserId(43L, 5L)).thenReturn(Optional.of(manualEmail));

        assertThrows(IllegalArgumentException.class,
                () -> emailService.updateManualRequestText(5L, 43L, "  "));
        assertThrows(IllegalArgumentException.class,
                () -> emailService.updateManualRequestText(5L, 43L, "a".repeat(50_001)));
        verify(emailRepository, never()).save(manualEmail);
    }

    @Test
    void fullGmailResponseKeepsAiBodyButDoesNotPersistSpamBody() throws Exception {
        com.fasterxml.jackson.databind.JsonNode fullMessage = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree("""
                        {"internalDate":"1792680000000","payload":{
                          "headers":[{"name":"Subject","value":"Test"}],
                          "body":{"data":"cXVvdGUtcmVxdWVzdC1ib2R5"}}}
                        """);
        com.fasterxml.jackson.databind.JsonNode headers = fullMessage.path("payload").path("headers");

        Email spam = emailService.createEmailFromGmailResponse(
                null, "spam-id", headers, fullMessage, EmailCategory.SPAM);
        Email quoteRequest = emailService.createEmailFromGmailResponse(
                null, "quote-id", headers, fullMessage, EmailCategory.QUOTE_REQUEST);

        assertEquals("", spam.getBodyText());
        assertEquals("quote-request-body", quoteRequest.getBodyText());
    }

    @Test
    void nestedMimePartsPreferPlainTextAndIgnoreAttachments() throws Exception {
        String plainText = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
                "Tisztelt Partnerünk!\n\nCsatoltan küldjük a számlát.".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        com.fasterxml.jackson.databind.JsonNode fullMessage = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree("""
                        {"internalDate":"1792680000000","payload":{
                          "mimeType":"multipart/mixed",
                          "parts":[
                            {"mimeType":"text/plain","filename":"attachment.txt",
                             "body":{"data":"YXR0YWNobWVudCB0ZXh0"}},
                            {"mimeType":"multipart/alternative","parts":[
                              {"mimeType":"text/html","body":{"data":"PHA+SFRNTDwvcD4="}},
                              {"mimeType":"text/plain","body":{"data":"%s"}}
                            ]}
                          ]}}
                        """.formatted(plainText));

        Email email = emailService.createEmailFromGmailResponse(
                null,
                "nested-mime-id",
                fullMessage.path("payload").path("headers"),
                fullMessage,
                EmailCategory.OTHER);

        assertEquals("Tisztelt Partnerünk!\n\nCsatoltan küldjük a számlát.", email.getBodyText());
    }

    @Test
    void htmlMimePartIsConvertedToReadableTextWhenPlainTextIsMissing() throws Exception {
        String html = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
                "<p>Hello <strong>partner</strong></p><p>Invoice attached<br>Regards</p>"
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        com.fasterxml.jackson.databind.JsonNode fullMessage = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree("""
                        {"internalDate":"1792680000000","payload":{
                          "mimeType":"multipart/related",
                          "parts":[{"mimeType":"text/html","body":{"data":"%s"}}]}}
                        """.formatted(html));

        Email email = emailService.createEmailFromGmailResponse(
                null,
                "html-mime-id",
                fullMessage.path("payload").path("headers"),
                fullMessage,
                EmailCategory.OTHER);

        assertEquals("Hello partner\nInvoice attached\nRegards", email.getBodyText());
        assertFalse(email.getBodyText().contains("<"));
    }

    @Test
    void gmailHeaderNamesAreCaseInsensitiveAndMalformedHeadersFailOpen() throws Exception {
        com.fasterxml.jackson.databind.JsonNode fullMessage = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree("""
                        {"internalDate":"1792680000000","payload":{
                          "headers":[
                            {"name":"subject","value":"New roof work"},
                            {"name":"from","value":"customer@example.com"},
                            {"name":"auto-submitted","value":"no"},
                            {"name":"list-unsubscribe","value":"<mailto:unsubscribe@example.com>"},
                            {"value":"malformed"},
                            null
                          ],
                          "body":{"data":"cXVvdGUtcmVxdWVzdC1ib2R5"}}}
                        """);

        Email email = emailService.createEmailFromGmailResponse(
                null,
                "lowercase-header-id",
                fullMessage.path("payload").path("headers"),
                fullMessage,
                EmailCategory.OTHER);

        assertEquals("New roof work", email.getSubject());
        assertEquals("customer@example.com", email.getFromAddress());
        com.fasterxml.jackson.databind.JsonNode metadata =
                new com.fasterxml.jackson.databind.ObjectMapper().readTree(email.getClassificationMetadata());
        assertEquals("no", metadata.path("auto-submitted").asText());
        assertEquals("<mailto:unsubscribe@example.com>", metadata.path("list-unsubscribe").asText());
    }
}
