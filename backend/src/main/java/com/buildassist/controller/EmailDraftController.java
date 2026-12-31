package com.buildassist.controller;

import com.buildassist.dto.DraftDtos;
import com.buildassist.dto.AiDtos;
import com.buildassist.security.SecurityUtils;
import com.buildassist.service.AiDraftService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.CacheControl;
import org.springframework.web.bind.annotation.*;

@Tag(name = "Email Drafts", description = "Two-phase draft analysis and finalization")
@RestController
@RequestMapping("/api/drafts")
public class EmailDraftController {

    private final AiDraftService aiDraftService;

    public EmailDraftController(AiDraftService aiDraftService) {
        this.aiDraftService = aiDraftService;
    }

    @PostMapping("/analyze/{emailId}")
    public ResponseEntity<DraftDtos.AnalysisResponse> analyze(
            @PathVariable Long emailId,
            @RequestBody(required = false) DraftDtos.AnalyzeRequest request) {
        DraftDtos.AnalysisResponse response = aiDraftService.analyzeEmail(
                emailId,
                SecurityUtils.currentUserId(),
                request != null ? request.additionalNotes() : null,
                request != null ? request.clientName() : null);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/manual/{emailId}")
    public ResponseEntity<DraftDtos.GenerateDraftResponse> createManualDraft(
            @PathVariable Long emailId,
            @RequestBody(required = false) DraftDtos.ManualDraftRequest request) {
        return ResponseEntity.ok(aiDraftService.createManualDraft(
                emailId, request, SecurityUtils.currentUserId()));
    }

    @PostMapping("/notes/{emailId}")
    public ResponseEntity<DraftDtos.AdditionalNotesResponse> saveAdditionalNotes(
            @PathVariable Long emailId,
            @RequestBody DraftDtos.SaveAdditionalNotesRequest request) {
        return ResponseEntity.ok(aiDraftService.saveAdditionalNotes(
                emailId, SecurityUtils.currentUserId(), request.additionalNotes()));
    }

    @PostMapping("/{draftId}/save")
    public ResponseEntity<DraftDtos.GenerateDraftResponse> saveDraft(
            @PathVariable Long draftId,
            @Valid @RequestBody DraftDtos.SaveDraftRequest request) {
        DraftDtos.GenerateDraftResponse response = aiDraftService.saveDraft(draftId, request, SecurityUtils.currentUserId());
        return ResponseEntity.ok(response);
    }

    @PostMapping("/{draftId}/clarifications")
    public ResponseEntity<DraftDtos.GenerateDraftResponse> resolveClarifications(
            @PathVariable Long draftId,
            @Valid @RequestBody DraftDtos.ResolveClarificationsRequest request) {
        return ResponseEntity.ok(aiDraftService.resolveClarifications(
                draftId, request, SecurityUtils.currentUserId()));
    }

    @PostMapping("/{draftId}/lines")
    public ResponseEntity<DraftDtos.GenerateDraftResponse> addCatalogLine(
            @PathVariable Long draftId,
            @Valid @RequestBody DraftDtos.AddCatalogLineRequest request) {
        return ResponseEntity.ok(aiDraftService.addCatalogLine(
                draftId, request, SecurityUtils.currentUserId()));
    }

    @GetMapping("/{draftId}")
    public ResponseEntity<DraftDtos.GenerateDraftResponse> getDraft(@PathVariable Long draftId) {
        return ResponseEntity.ok(aiDraftService.getDraft(draftId, SecurityUtils.currentUserId()));
    }

    @GetMapping("/{draftId}/work-mappings/preview")
    public ResponseEntity<DraftDtos.WorkMappingPreviewResponse> previewWorkMapping(
            @PathVariable Long draftId,
            @RequestParam String workId,
            @RequestParam Long catalogItemId,
            @RequestParam(required = false) String unmappedId) {
        return ResponseEntity.ok(aiDraftService.previewUnmappedWorkMapping(
                draftId, workId, catalogItemId, unmappedId, SecurityUtils.currentUserId()));
    }

    @PostMapping("/{draftId}/work-mappings")
    public ResponseEntity<DraftDtos.GenerateDraftResponse> mapUnmappedWork(
            @PathVariable Long draftId,
            @Valid @RequestBody DraftDtos.AddCatalogLineRequest request) {
        return ResponseEntity.ok(aiDraftService.mapUnmappedWork(
                draftId, request, SecurityUtils.currentUserId()));
    }

    @PostMapping("/{draftId}/manual-lines")
    public ResponseEntity<DraftDtos.GenerateDraftResponse> addManualLine(
            @PathVariable Long draftId,
            @Valid @RequestBody DraftDtos.AddManualLineRequest request) {
        return ResponseEntity.ok(aiDraftService.addManualLine(
                draftId, request, SecurityUtils.currentUserId()));
    }

    @DeleteMapping("/{draftId}/ai-recommendations/{workId}")
    public ResponseEntity<DraftDtos.GenerateDraftResponse> deleteAiRecommendation(
            @PathVariable Long draftId,
            @PathVariable String workId,
            @RequestParam Long expectedVersion) {
        return ResponseEntity.ok(aiDraftService.deleteAiRecommendation(
                draftId, workId, expectedVersion, SecurityUtils.currentUserId()));
    }

    @PutMapping("/{draftId}/manual-lines/{lineItemId}")
    public ResponseEntity<DraftDtos.GenerateDraftResponse> updateManualLine(
            @PathVariable Long draftId,
            @PathVariable String lineItemId,
            @Valid @RequestBody DraftDtos.UpdateManualLineRequest request) {
        return ResponseEntity.ok(aiDraftService.updateManualLine(
                draftId, lineItemId, request, SecurityUtils.currentUserId()));
    }

    @DeleteMapping("/{draftId}/lines/{lineItemId}")
    public ResponseEntity<DraftDtos.GenerateDraftResponse> deleteLine(
            @PathVariable Long draftId, @PathVariable String lineItemId,
            @RequestParam Long expectedVersion) {
        return ResponseEntity.ok(aiDraftService.deleteManualLine(
                draftId, lineItemId, expectedVersion, SecurityUtils.currentUserId()));
    }

    @PutMapping("/{draftId}/coverage/{issueId}")
    public ResponseEntity<DraftDtos.GenerateDraftResponse> updateCoverageDecision(
            @PathVariable Long draftId,
            @PathVariable String issueId,
            @Valid @RequestBody com.buildassist.dto.AiDtos.CoverageDecisionRequest request) {
        DraftDtos.GenerateDraftResponse response = aiDraftService.updateCoverageDecision(
                draftId, issueId, request, SecurityUtils.currentUserId());
        return ResponseEntity.ok(response);
    }

    @GetMapping("/{draftId}/coverage")
    public ResponseEntity<AiDtos.CoverageResponse> getCoverage(@PathVariable Long draftId) {
        return ResponseEntity.ok(aiDraftService.getCoverage(draftId, SecurityUtils.currentUserId()));
    }

    @PostMapping("/{draftId}/preview")
    public ResponseEntity<DraftDtos.GenerateDraftResponse> previewDraft(
            @PathVariable Long draftId,
            @Valid @RequestBody DraftDtos.FinalizeDraftRequest request) {
        DraftDtos.GenerateDraftResponse response = aiDraftService.previewDraft(draftId, request, SecurityUtils.currentUserId());
        return ResponseEntity.ok(response);
    }

    @GetMapping(value = "/{draftId}/pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> previewPdf(@PathVariable Long draftId) {
        byte[] pdf = aiDraftService.generatePdf(draftId, SecurityUtils.currentUserId());
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"MIRA-ajanlat.pdf\"")
            .cacheControl(CacheControl.noStore())
            .contentType(MediaType.APPLICATION_PDF)
            .body(pdf);
    }

    @PostMapping("/{draftId}/finalize")
    public ResponseEntity<DraftDtos.GenerateDraftResponse> finalizeDraft(
            @PathVariable Long draftId,
            @Valid @RequestBody DraftDtos.FinalizeDraftRequest request) {
        DraftDtos.GenerateDraftResponse response = aiDraftService.finalizeDraft(draftId, request, SecurityUtils.currentUserId());
        return ResponseEntity.ok(response);
    }
}
