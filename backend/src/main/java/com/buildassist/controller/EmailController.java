package com.buildassist.controller;

import com.buildassist.dto.EmailDtos;
import com.buildassist.dto.EmailDtos.BackfillResponse;
import com.buildassist.dto.EmailDtos.EmailDetailResponse;
import com.buildassist.dto.EmailDtos.EmailSearchResponse;
import com.buildassist.dto.EmailDtos.EmailSummaryResponse;
import com.buildassist.dto.EmailDtos.RefreshEmailsResponse;
import com.buildassist.dto.EmailDtos.ReclassificationResponse;
import com.buildassist.model.EmailCategory;
import com.buildassist.security.SecurityUtils;
import com.buildassist.service.EmailClassificationService;
import com.buildassist.service.EmailService;
import com.buildassist.service.GmailInboxSyncService;
import com.buildassist.service.GmailFeatureGate;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Emails", description = "Inbox list, detail, and manual refresh")
@RestController
@RequestMapping("/api/emails")
public class EmailController {

    private final EmailService emailService;
    private final GmailInboxSyncService gmailInboxSyncService;
    private final EmailClassificationService emailClassificationService;
    private final GmailFeatureGate gmailFeatureGate;

    public EmailController(
            EmailService emailService,
            GmailInboxSyncService gmailInboxSyncService,
            EmailClassificationService emailClassificationService,
            GmailFeatureGate gmailFeatureGate) {
        this.emailService = emailService;
        this.gmailInboxSyncService = gmailInboxSyncService;
        this.emailClassificationService = emailClassificationService;
        this.gmailFeatureGate = gmailFeatureGate;
    }

    @GetMapping
    public List<EmailSummaryResponse> list() {
        return emailService.listEmails(SecurityUtils.currentUserId());
    }

    @GetMapping("/search")
    public EmailSearchResponse search(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) EmailCategory category,
            @RequestParam(required = false) String draftStatus,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size,
            @RequestParam(defaultValue = "modifiedAt") String sortBy,
            @RequestParam(defaultValue = "desc") String direction) {
        return emailService.searchEmails(
                SecurityUtils.currentUserId(), q, category, draftStatus, page, size, sortBy, direction);
    }

    @GetMapping("/{id}")
    public EmailDetailResponse get(@PathVariable Long id) {
        return emailService.getEmail(SecurityUtils.currentUserId(), id);
    }

    @PostMapping("/manual")
    public EmailSummaryResponse createManual(@RequestBody EmailDtos.CreateManualRequest request) {
        return emailService.createManualRequest(SecurityUtils.currentUserId(), request);
    }

    @PatchMapping("/{id}/recipient")
    public EmailDtos.UpdateRecipientResponse updateRecipient(
            @PathVariable Long id, @RequestBody EmailDtos.UpdateRecipientRequest request) {
        return emailService.updateRecipient(SecurityUtils.currentUserId(), id, request.customerEmail());
    }

    @PatchMapping("/{id}/request-text")
    public EmailDtos.UpdateManualRequestTextResponse updateManualRequestText(
            @PathVariable Long id,
            @RequestBody EmailDtos.UpdateManualRequestTextRequest request) {
        return emailService.updateManualRequestText(
                SecurityUtils.currentUserId(), id, request == null ? null : request.bodyText());
    }

    @PostMapping("/{id}/refresh-body")
    public EmailDetailResponse refreshBody(@PathVariable Long id) {
        gmailFeatureGate.requireEnabled();
        Long userId = SecurityUtils.currentUserId();
        gmailInboxSyncService.refreshEmailBody(userId, id);
        return emailService.getEmail(userId, id);
    }

    @PostMapping("/refresh")
    public RefreshEmailsResponse refresh() {
        gmailFeatureGate.requireEnabled();
        return gmailInboxSyncService.refresh(SecurityUtils.currentUserId());
    }

    @PostMapping("/backfill")
    public BackfillResponse backfill() {
        gmailFeatureGate.requireEnabled();
        return gmailInboxSyncService.backfill(SecurityUtils.currentUserId());
    }

    @PatchMapping("/{id}/category")
    public EmailDtos.UpdateCategoryResponse updateCategory(
            @PathVariable Long id,
            @RequestBody EmailDtos.UpdateCategoryRequest request) {
        gmailFeatureGate.requireEnabled();
        return emailService.updateCategory(SecurityUtils.currentUserId(), id, request.category());
    }

    @PatchMapping("/{id}/quote-response")
    public EmailDtos.UpdateQuoteResponseResponse updateQuoteResponse(
            @PathVariable Long id,
            @RequestBody EmailDtos.UpdateQuoteResponseRequest request) {
        return emailService.updateQuoteResponse(
                SecurityUtils.currentUserId(), id, request == null ? null : request.status());
    }

    @PostMapping("/reclassify")
    public ReclassificationResponse reclassify(
            @RequestParam(defaultValue = "100") int limit) {
        gmailFeatureGate.requireEnabled();
        return new ReclassificationResponse(
                emailClassificationService.enqueueReclassification(SecurityUtils.currentUserId(), limit));
    }
}
