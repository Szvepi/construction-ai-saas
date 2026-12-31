package com.buildassist.service;

import com.buildassist.dto.DraftDtos;
import com.buildassist.dto.EmailDtos;
import com.buildassist.dto.EmailDtos.EmailDetailResponse;
import com.buildassist.dto.EmailDtos.EmailSummaryResponse;
import com.buildassist.dto.EmailDtos.EmailSearchResponse;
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
import com.buildassist.repository.EmailRepository.CategoryCount;
import com.buildassist.repository.EmailRepository.SearchRow;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.beans.factory.annotation.Autowired;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

@Service
public class EmailService {

    private final EmailDraftRepository emailDraftRepository;
    private final EmailRepository emailRepository;
    private final GmailConnectionRepository gmailConnectionRepository;
    private final UserRepository userRepository;
    private final AiDraftService aiDraftService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    public EmailService(
            EmailRepository emailRepository,
            EmailDraftRepository emailDraftRepository,
            GmailConnectionRepository gmailConnectionRepository,
            UserRepository userRepository,
            AiDraftService aiDraftService) {
        this.emailRepository = emailRepository;
        this.emailDraftRepository = emailDraftRepository;
        this.gmailConnectionRepository = gmailConnectionRepository;
        this.userRepository = userRepository;
        this.aiDraftService = aiDraftService;
    }

    public EmailService(
            EmailRepository emailRepository,
            EmailDraftRepository emailDraftRepository,
            GmailConnectionRepository gmailConnectionRepository,
            AiDraftService aiDraftService) {
        this(emailRepository, emailDraftRepository, gmailConnectionRepository, null, aiDraftService);
    }

    public List<EmailSummaryResponse> listEmails(Long userId) {
        return emailRepository.findByUserIdOrderByEmailReceivedAtDescIdDesc(userId).stream()
                .map(this::toSummaryResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public EmailSearchResponse searchEmails(
            Long userId,
            String query,
            EmailCategory category,
            String draftStatus,
            int pageNumber,
            int pageSize,
            String sortBy,
            String direction) {
        if (pageNumber < 0) {
            throw new IllegalArgumentException("Az oldalszám nem lehet negatív.");
        }
        if (pageSize < 1 || pageSize > 100) {
            throw new IllegalArgumentException("Az oldalméret 1 és 100 közé essen.");
        }
        if (direction == null || !(direction.equalsIgnoreCase("asc") || direction.equalsIgnoreCase("desc"))) {
            throw new IllegalArgumentException("A rendezés iránya érvénytelen.");
        }
        String normalizedSortBy = sortBy == null || sortBy.isBlank() ? "modifiedAt" : sortBy;
        if (!List.of("modifiedAt", "receivedAt").contains(normalizedSortBy)) {
            throw new IllegalArgumentException("A rendezés mezője érvénytelen.");
        }
        validateDraftStatus(draftStatus);

        String searchPattern = toSearchPattern(query);
        Map<EmailCategory, Long> categoryCounts = emptyCategoryCounts();
        String categoryName = category == null ? null : category.name();
        Pageable pageable = PageRequest.of(pageNumber, pageSize);
        Page<SearchRow> results;
        if (normalizedSortBy.equals("modifiedAt")) {
            results = direction.equalsIgnoreCase("asc")
                    ? emailRepository.searchEmailsByModifiedAtAscending(
                            userId, searchPattern, categoryName, draftStatus, pageable)
                    : emailRepository.searchEmailsByModifiedAtDescending(
                            userId, searchPattern, categoryName, draftStatus, pageable);
        } else {
            results = direction.equalsIgnoreCase("asc")
                    ? emailRepository.searchEmailsAscending(
                            userId, searchPattern, categoryName, draftStatus, pageable)
                    : emailRepository.searchEmailsDescending(
                            userId, searchPattern, categoryName, draftStatus, pageable);
        }

        List<CategoryCount> counts = emailRepository.countSearchEmailsByCategory(
                userId, searchPattern);
        for (CategoryCount count : counts) {
            categoryCounts.put(EmailCategory.valueOf(count.getCategory()), count.getCount());
        }
        long reviewCount = emailRepository.countReviewEmails(userId, searchPattern);
        Map<String, Long> quoteLifecycleCounts = new LinkedHashMap<>();
        quoteLifecycleCounts.put("QUOTE_IN_PROGRESS", 0L);
        quoteLifecycleCounts.put("QUOTE_SENT", 0L);
        quoteLifecycleCounts.put("QUOTE_ACCEPTED", 0L);
        quoteLifecycleCounts.put("QUOTE_REJECTED", 0L);
        for (EmailRepository.QuoteLifecycleCount count :
                emailRepository.countQuoteLifecycleStatuses(userId, searchPattern)) {
            quoteLifecycleCounts.put(count.getStatus(), count.getCount());
        }

        List<EmailSummaryResponse> content = results.getContent().stream()
                .map(this::toSummaryResponse)
                .toList();

        return new EmailSearchResponse(
                content,
                results.getNumber(),
                results.getSize(),
                results.getTotalElements(),
                results.getTotalPages(),
                categoryCounts,
                reviewCount,
                quoteLifecycleCounts);
    }

    private void validateDraftStatus(String draftStatus) {
        if (draftStatus == null || draftStatus.equals("REVIEW")) {
            return;
        }
        if (List.of("QUOTE_IN_PROGRESS", "QUOTE_SENT", "QUOTE_ACCEPTED", "QUOTE_REJECTED")
                .contains(draftStatus)) {
            return;
        }
        try {
            EmailDraft.DraftStatus.valueOf(draftStatus);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Nem támogatott ajánlatstátusz.");
        }
    }

    private EmailSummaryResponse toSummaryResponse(SearchRow row) {
        String responseStatus = row.getQuoteResponseStatus();
        return new EmailSummaryResponse(
                row.getId(),
                row.getSubject(),
                row.getFromAddress(),
                row.getReceivedAt().atOffset(ZoneOffset.UTC),
                row.getModifiedAt().atOffset(ZoneOffset.UTC),
                Boolean.TRUE.equals(row.getReplied()),
                EmailCategory.valueOf(row.getCategory()),
                row.getDraftStatus() == null ? null : EmailDraft.DraftStatus.valueOf(row.getDraftStatus()),
                row.getSentQuoteStatus() != null,
                responseStatus == null ? null : EmailDraft.QuoteResponseStatus.valueOf(responseStatus),
                row.getClassificationStatus(),
                row.getClassificationReason(),
                row.getClassificationEvidence(),
                row.getSource());
    }

    private String toSearchPattern(String query) {
        if (query == null || query.isBlank()) {
            return null;
        }
        if (query.length() > 200) {
            throw new IllegalArgumentException("A keresőkifejezés legfeljebb 200 karakter lehet.");
        }
        String escapedQuery = query.trim()
                .toLowerCase(Locale.ROOT)
                .replace("!", "!!")
                .replace("%", "!%")
                .replace("_", "!_");
        return "%" + escapedQuery + "%";
    }

    private Map<EmailCategory, Long> emptyCategoryCounts() {
        Map<EmailCategory, Long> counts = new EnumMap<>(EmailCategory.class);
        for (EmailCategory emailCategory : EmailCategory.values()) {
            counts.put(emailCategory, 0L);
        }
        return counts;
    }

    @Transactional(readOnly = true)
    public EmailDetailResponse getEmail(Long userId, Long emailId) {
        Email email = requireOwnedEmail(userId, emailId);

        EmailDraft latestDraft = emailDraftRepository.findTopByEmailIdOrderByCreatedAtDesc(emailId)
                .orElse(null);
        DraftDtos.GenerateDraftResponse draftEmail = latestDraft != null && hasQuoteSnapshot(latestDraft)
                ? aiDraftService.responseForEmail(latestDraft, userId)
                : null;

        return new EmailDetailResponse(
                email.getId(),
                email.getSubject(),
                email.getFromAddress(),
                email.getBodyText(),
                email.getEmailReceivedAt(),
                modifiedAt(email),
                email.isReplied(),
                email.getCategory(),
                email.getClassificationStatus(),
                email.getClassificationReason(),
                email.getClassificationEvidence(),
                email.getSource().name(),
                recipientAddress(email),
                latestDraft == null ? null : latestDraft.getAdditionalNotes(),
                draftEmail);
    }

    private boolean hasQuoteSnapshot(EmailDraft draft) {
        return draft.getQuoteSnapshotJson() != null && !draft.getQuoteSnapshotJson().isBlank();
    }

    @Transactional
    public EmailDtos.UpdateCategoryResponse updateCategory(Long userId, Long emailId, EmailCategory newCategory) {
        Email email = requireOwnedEmail(userId, emailId);

        if (email.getSource() != EmailSource.GMAIL) {
            throw new IllegalArgumentException("Kategóriát csak Gmailből érkezett levélnél módosíthatsz.");
        }
        if (newCategory == null
                || newCategory == EmailCategory.CLASSIFICATION_REVIEW
                || newCategory == EmailCategory.UNCLASSIFIED) {
            throw new IllegalArgumentException("Válassz végleges e-mail-kategóriát.");
        }

        email = emailRepository.findByIdForClassificationUpdate(emailId)
                .orElseThrow(() -> new IllegalArgumentException("Az e-mail nem található."));
        email.setCategory(newCategory);
        email.setClassificationSource("MANUAL");
        email.setClassificationStatus("CLASSIFIED");
        email.setClassificationVersion(null);
        email.setClassificationReason("Kézi besorolás");
        email.setClassificationEvidence(null);
        email.setClassificationRetryAt(null);
        email.setClassificationRuleId(null);
        email.setClassificationActiveAttemptId(null);
        email.setClassificationCompletedAt(Instant.now());
        email.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
        emailRepository.save(email);

        return new EmailDtos.UpdateCategoryResponse(email.getId(), email.getCategory());
    }

    @Transactional
    public EmailDtos.UpdateQuoteResponseResponse updateQuoteResponse(
            Long userId, Long emailId, EmailDraft.QuoteResponseStatus status) {
        requireOwnedEmail(userId, emailId);
        if (status == null) {
            throw new IllegalArgumentException("Válaszd ki, hogy az ajánlatot elfogadták vagy elutasították.");
        }
        EmailDraft sentDraft = emailDraftRepository
                .findFirstByEmailIdAndStatusOrderBySentAtDescIdDesc(emailId, EmailDraft.DraftStatus.SENT)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Válaszstátusz csak elküldött ajánlatnál állítható be."));
        sentDraft.setQuoteResponseStatus(status);
        emailDraftRepository.save(sentDraft);
        return new EmailDtos.UpdateQuoteResponseResponse(emailId, status);
    }

    @Transactional
    public EmailDtos.EmailSummaryResponse createManualRequest(
            Long userId, EmailDtos.CreateManualRequest request) {
        if (request == null || request.requestText() == null || request.requestText().isBlank()) {
            throw new IllegalArgumentException("Az ajánlatkérés szövege kötelező.");
        }
        if (request.requestText().length() > 50_000) {
            throw new IllegalArgumentException("Az ajánlatkérés szövege legfeljebb 50000 karakter lehet.");
        }
        if (request.subject() != null && request.subject().length() > 500) {
            throw new IllegalArgumentException("A tárgy legfeljebb 500 karakter lehet.");
        }
        String recipient = normalizeEmail(request.customerEmail(), false);
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("A felhasználó nem található."));
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        Email email = new Email();
        email.setUser(user);
        email.setSource(EmailSource.MANUAL);
        email.setSubject(normalizeOptional(request.subject()));
        email.setFromAddress(recipient);
        email.setCustomerEmail(recipient);
        email.setBodyText(request.requestText().trim());
        email.setSyncedAt(now);
        email.setEmailReceivedAt(now);
        email.setCategory(EmailCategory.QUOTE_REQUEST);
        email.setClassificationStatus("CLASSIFIED");
        email.setClassificationSource("MANUAL");
        email.setClassificationReason("Kézi ajánlatkérés");
        email.setClassificationQueueType("MANUAL");
        email.setClassificationOrigin("MANUAL");
        email.setClassificationCompletedAt(now.toInstant());
        return toSummaryResponse(emailRepository.save(email));
    }

    @Transactional
    public EmailDtos.UpdateRecipientResponse updateRecipient(
            Long userId, Long emailId, String customerEmail) {
        Email email = requireOwnedEmail(userId, emailId);
        String recipient = normalizeEmail(customerEmail, true);
        email.setCustomerEmail(recipient);
        if (email.getSource() == EmailSource.MANUAL) {
            email.setFromAddress(recipient);
        }
        email.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
        emailRepository.save(email);
        return new EmailDtos.UpdateRecipientResponse(email.getId(), recipient);
    }

    @Transactional
    public EmailDtos.UpdateManualRequestTextResponse updateManualRequestText(
            Long userId, Long emailId, String bodyText) {
        Email email = requireOwnedEmail(userId, emailId);
        if (email.getSource() != EmailSource.MANUAL) {
            throw new IllegalArgumentException("Gmailből érkezett levél szövege nem módosítható.");
        }
        if (bodyText == null || bodyText.isBlank()) {
            throw new IllegalArgumentException("Az ajánlatkészítés szövege nem lehet üres.");
        }
        if (bodyText.length() > 50_000) {
            throw new IllegalArgumentException("Az ajánlatkészítés szövege legfeljebb 50000 karakter lehet.");
        }

        email.setBodyText(bodyText.trim());
        email.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
        Email savedEmail = emailRepository.save(email);
        return new EmailDtos.UpdateManualRequestTextResponse(savedEmail.getId(), savedEmail.getBodyText());
    }

    private Email requireOwnedEmail(Long userId, Long emailId) {
        return emailRepository.findByIdAndUserId(emailId, userId)
                .or(() -> emailRepository.findByIdAndGmailConnectionUserId(emailId, userId))
                .orElseThrow(() -> new IllegalArgumentException("Az e-mail nem található, vagy nincs hozzáférésed."));
    }

    private String normalizeEmail(String value, boolean required) {
        String normalized = normalizeOptional(value);
        if (normalized == null) {
            if (required) throw new IllegalArgumentException("Az ügyfél e-mail-címe kötelező.");
            return null;
        }
        if (normalized.length() > 255 || !Pattern.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$", normalized)) {
            throw new IllegalArgumentException("Érvényes ügyfél e-mail-címet adj meg.");
        }
        return normalized;
    }

    private String normalizeOptional(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private EmailSummaryResponse toSummaryResponse(Email email) {
        EmailDraft sentDraft = emailDraftRepository
                .findFirstByEmailIdAndStatusOrderBySentAtDescIdDesc(
                        email.getId(), EmailDraft.DraftStatus.SENT)
                .orElse(null);
        return new EmailSummaryResponse(
                email.getId(),
                email.getSubject(),
                email.getFromAddress(),
                email.getEmailReceivedAt(),
                modifiedAt(email),
                email.isReplied(),
                email.getCategory(),
                emailDraftRepository.findTopByEmailIdOrderByCreatedAtDesc(email.getId())
                        .filter(this::hasQuoteSnapshot)
                        .map(EmailDraft::getStatus)
                        .orElse(null),
                sentDraft != null,
                sentDraft == null ? null : sentDraft.getQuoteResponseStatus(),
                email.getClassificationStatus(),
                email.getClassificationReason(),
                email.getClassificationEvidence(),
                email.getSource() == null ? EmailSource.GMAIL.name() : email.getSource().name());
    }

    private OffsetDateTime modifiedAt(Email email) {
        Instant emailUpdatedAt = email.getUpdatedAt() == null
                ? email.getEmailReceivedAt().toInstant()
                : email.getUpdatedAt().toInstant();
        Instant latestDraftUpdate = emailDraftRepository
                .findTopByEmailIdOrderByUpdatedAtDescIdDesc(email.getId())
                .map(EmailDraft::getUpdatedAt)
                .orElse(null);
        Instant latestUpdate = latestDraftUpdate != null && latestDraftUpdate.isAfter(emailUpdatedAt)
                ? latestDraftUpdate
                : emailUpdatedAt;
        return latestUpdate.atOffset(ZoneOffset.UTC);
    }

    private String recipientAddress(Email email) {
        if (email.getCustomerEmail() != null && !email.getCustomerEmail().isBlank()) {
            return email.getCustomerEmail();
        }
        String from = email.getFromAddress();
        if (from == null || from.isBlank()) return null;
        try {
            jakarta.mail.internet.InternetAddress[] addresses =
                    jakarta.mail.internet.InternetAddress.parse(from, true);
            return addresses.length == 1 ? addresses[0].getAddress() : from;
        } catch (jakarta.mail.internet.AddressException ignored) {
            return from;
        }
    }

    Email createEmailFromGmailResponse(
            GmailConnection gmailConn,
            String messageId,
            JsonNode fullHeaders,
            JsonNode fullJson,
            EmailCategory category) {
        String subject = extractHeader(fullHeaders, "Subject");
        String fromAddress = extractHeader(fullHeaders, "From");
        String bodyText = category == EmailCategory.SPAM ? "" : extractBody(fullJson.path("payload"));

        Email email = new Email();
        email.setGmailConnection(gmailConn);
        if (gmailConn != null) {
            email.setUser(gmailConn.getUser());
        }
        email.setSource(EmailSource.GMAIL);
        email.setGmailMessageId(messageId);
        email.setSubject(subject);
        email.setFromAddress(fromAddress);
        email.setBodyText(bodyText);
        email.setSyncedAt(OffsetDateTime.now());
        email.setEmailReceivedAt(extractEmailReceivedDate(fullJson));
        email.setReplied(false);
        email.setCategory(category);
        email.setClassificationMetadata(extractClassificationMetadata(fullHeaders));
        return email;
    }

    private String extractClassificationMetadata(JsonNode headers) {
        if (headers == null || !headers.isArray()) {
            return "{}";
        }
        Map<String, String> relevantHeaders = new java.util.LinkedHashMap<>();
        for (JsonNode header : headers) {
            String name = header.path("name").asText("");
            if (List.of(
                    "Reply-To", "Auto-Submitted", "Precedence", "List-Id", "List-Unsubscribe",
                    "List-Post", "List-Help", "List-Owner", "List-Archive", "In-Reply-To",
                    "References", "Content-Type", "Return-Path", "X-Autoreply", "X-Autorespond",
                    "X-Auto-Response-Suppress", "X-Failed-Recipients", "Original-Recipient",
                    "Final-Recipient", "Action", "Status", "Diagnostic-Code").stream()
                    .anyMatch(allowed -> allowed.equalsIgnoreCase(name))) {
                relevantHeaders.put(name, header.path("value").asText(""));
            }
        }
        try {
            return objectMapper.writeValueAsString(relevantHeaders);
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new IllegalStateException("Unable to serialize email classification metadata", ex);
        }
    }

    private OffsetDateTime extractEmailReceivedDate(JsonNode fullJson) {
        // Olvassuk ki a Gmail belső milliós időbélyegét
        if (fullJson.hasNonNull("internalDate")) {
            long internalDateMillis = fullJson.get("internalDate").asLong();

            // Átalakítás Java Instant-tá (UTC alapú pontos időpillanat)
            return Instant.ofEpochMilli(internalDateMillis)
                    .atZone(ZoneId.of("Europe/Budapest"))
                    .toOffsetDateTime();
        } else {
            // Biztonsági tartalék, ha valamiért hiányozna (elvileg sosem hiányzik)
            return OffsetDateTime.now();
        }
    }

    private String extractHeader(JsonNode headers, String headerName) {
        if (headers == null || !headers.isArray()) {
            return null;
        }

        for (JsonNode header : headers) {
            if (headerName.equalsIgnoreCase(header.path("name").asText())) {
                String value = header.path("value").asText(null);
                return value == null || value.isBlank() ? null : value;
            }
        }
        return null;
    }

    private String extractBody(JsonNode payload) {
        if (payload == null) {
            return "";
        }

        String plainText = findMimeBody(payload, "text/plain");
        if (!plainText.isBlank()) {
            return plainText;
        }

        String html = findMimeBody(payload, "text/html");
        if (html.isBlank()) {
            return "";
        }

        Document document = Jsoup.parse(html);
        document.select("script, style").remove();
        document.select("br").before("\n");
        document.select("p, div, li, blockquote, h1, h2, h3, h4, h5, h6, tr").before("\n");
        return document.body().wholeText()
                .replace('\u00a0', ' ')
                .replaceAll("[\\t\\x0B\\f\\r ]+", " ")
                .replaceAll(" *\\n *", "\n")
                .replaceAll("\\n{2,}", "\n")
                .trim();
    }

    private String findMimeBody(JsonNode part, String mimeType) {
        if (part == null || !part.isObject()
                || !part.path("filename").asText("").isBlank()
                || !part.path("body").path("attachmentId").asText("").isBlank()) {
            return "";
        }

        String partMimeType = part.path("mimeType").asText("");
        int mimeTypeParameters = partMimeType.indexOf(';');
        if (mimeTypeParameters >= 0) {
            partMimeType = partMimeType.substring(0, mimeTypeParameters).trim();
        }
        if (mimeType.equalsIgnoreCase(partMimeType)
                || (partMimeType.isBlank() && "text/plain".equals(mimeType))) {
            String data = part.path("body").path("data").asText("");
            if (!data.isBlank()) {
                try {
                    return new String(java.util.Base64.getUrlDecoder().decode(data), StandardCharsets.UTF_8);
                } catch (IllegalArgumentException e) {
                    return data;
                }
            }
        }

        JsonNode parts = part.path("parts");
        if (parts.isArray()) {
            for (JsonNode child : parts) {
                String body = findMimeBody(child, mimeType);
                if (!body.isBlank()) {
                    return body;
                }
            }
        }
        return "";
    }
}
