package com.buildassist.dto;

import com.buildassist.model.EmailCategory;
import com.buildassist.model.EmailDraft;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

public final class EmailDtos {

    private EmailDtos() {
    }

    public record EmailSummaryResponse(
            Long id,
            String subject,
            String fromAddress,
            OffsetDateTime receivedAt,
            OffsetDateTime modifiedAt,
            boolean replied,
            EmailCategory category,
            EmailDraft.DraftStatus draftStatus,
            boolean hasSentQuote,
            EmailDraft.QuoteResponseStatus quoteResponseStatus,
            String classificationStatus,
            String classificationReason,
            String classificationEvidence,
            String source) {
    }

    public record EmailSearchResponse(
            List<EmailSummaryResponse> content,
            int page,
            int size,
            long totalElements,
            int totalPages,
            Map<EmailCategory, Long> categoryCounts,
            long reviewCount,
            Map<String, Long> quoteLifecycleCounts) {
    }

    public record EmailDetailResponse(
            Long id,
            String subject,
            String fromAddress,
            String bodyText,
            OffsetDateTime receivedAt,
            OffsetDateTime modifiedAt,
            boolean replied,
            EmailCategory category,
            String classificationStatus,
            String classificationReason,
            String classificationEvidence,
            String source,
            String customerEmail,
            String additionalNotes,
            DraftDtos.GenerateDraftResponse draftEmail) {
    }

    public record RefreshEmailsResponse(
            int fetchedCount,
            int processedCount,
            boolean hasMore,
            boolean complete,
            boolean inProgress,
            String phase,
            String message,
            boolean waiting,
            OffsetDateTime retryAt,
            boolean reconnectRequired) {
        public RefreshEmailsResponse(
                int fetchedCount,
                int processedCount,
                boolean hasMore,
                boolean complete,
                boolean inProgress,
                String phase,
                String message) {
            this(fetchedCount, processedCount, hasMore, complete, inProgress, phase, message, false, null, false);
        }

        public RefreshEmailsResponse(int fetchedCount) {
            this(fetchedCount, fetchedCount, false, true, false, "COMPLETE", "Frissítés befejeződött.", false, null, false);
        }
    }

    public record BackfillResponse(
            int importedCount,
            int processedCount,
            boolean hasMore,
            boolean complete,
            boolean inProgress,
            String message) {
    }

    public record UpdateCategoryRequest(EmailCategory category) {
    }

    public record UpdateCategoryResponse(Long id, EmailCategory category) {
    }

    public record UpdateQuoteResponseRequest(EmailDraft.QuoteResponseStatus status) {
    }

    public record UpdateQuoteResponseResponse(
            Long emailId, EmailDraft.QuoteResponseStatus status) {
    }

    public record CreateManualRequest(
            String subject,
            String requestText,
            String customerEmail) {
    }

    public record UpdateRecipientRequest(String customerEmail) {
    }

    public record UpdateRecipientResponse(Long id, String customerEmail) {
    }

    public record UpdateManualRequestTextRequest(String bodyText) {
    }

    public record UpdateManualRequestTextResponse(Long id, String bodyText) {
    }

    public record ReclassificationResponse(int queued) {
    }
}
