package com.buildassist.service;

import com.buildassist.calculation.CalculationOperation;
import com.buildassist.calculation.CalculationInput;
import com.buildassist.calculation.CalculationStatus;
import com.buildassist.calculation.CatalogCalculationConfig;
import com.buildassist.calculation.CatalogItemType;
import com.buildassist.calculation.CatalogParameterConstraint;
import com.buildassist.calculation.CatalogParameterDefault;
import com.buildassist.calculation.DraftQuoteSnapshot;
import com.buildassist.calculation.InputSource;
import com.buildassist.calculation.SettlementMode;
import com.buildassist.dto.AiDtos;
import com.buildassist.dto.AiQuoteDtos;
import com.buildassist.dto.DraftDtos;
import com.buildassist.controller.DraftController;
import com.buildassist.controller.EmailDraftController;
import com.buildassist.model.CatalogItem;
import com.buildassist.model.CompanyProfile;
import com.buildassist.model.Email;
import com.buildassist.model.EmailDraft;
import com.buildassist.model.GmailConnection;
import com.buildassist.model.TradeProfile;
import com.buildassist.model.User;
import com.buildassist.repository.CatalogItemRepository;
import com.buildassist.repository.CompanyProfileRepository;
import com.buildassist.repository.EmailDraftRepository;
import com.buildassist.repository.EmailRepository;
import com.buildassist.repository.UserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.ArgumentCaptor;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AiDraftServiceCoverageTest {

    private static final Long DRAFT_ID = 81L;
    private static final Long USER_ID = 17L;
    private static final Long EMAIL_ID = 42L;
    private static final String SETTLEMENT_EVIDENCE = "Az anyag és munkadíj is része az ajánlatnak.";
    private static final String EMAIL_BODY = "20 konnektor szerelése. " + SETTLEMENT_EVIDENCE;

    @Mock private EmailRepository emailRepository;
    @Mock private CatalogItemRepository catalogItemRepository;
    @Mock private UserRepository userRepository;
    @Mock private CompanyProfileRepository companyProfileRepository;
    @Mock private EmailDraftRepository emailDraftRepository;
    @Mock private SpringTemplateEngine templateEngine;
    @Mock private QuotePdfService quotePdfService;
    @Mock private QuoteEmailDeliveryService quoteEmailDeliveryService;
    @Mock private AiQuoteExtractionService aiQuoteExtractionService;
    @Mock private QuoteSetupValidationService quoteSetupValidationService;
    @Mock private ChatModel chatModel;

    private ObjectMapper objectMapper;
    private QuoteCoverageService coverageService;
    private DraftQuoteSnapshotService snapshotService;
    private AiDraftService aiDraftService;
    private Email email;
    private CatalogItem catalogItem;
    private EmailDraft savedDraft;

    @BeforeEach
    void setUp() throws Exception {
        objectMapper = new ObjectMapper().findAndRegisterModules();
        coverageService = new QuoteCoverageService(objectMapper);
        DraftQuoteSnapshotCodec codec = new DraftQuoteSnapshotCodec(objectMapper);
        snapshotService = new DraftQuoteSnapshotService(codec);
        AiQuoteSnapshotBuilder builder = new AiQuoteSnapshotBuilder(objectMapper);
        DraftQuotePricingService pricingService = new DraftQuotePricingService();
        aiDraftService = new AiDraftService(
                emailRepository, catalogItemRepository, userRepository, companyProfileRepository,
                emailDraftRepository, objectMapper, templateEngine, quotePdfService, quoteEmailDeliveryService,
                coverageService, aiQuoteExtractionService, builder, snapshotService, pricingService,
                quoteSetupValidationService);

        User user = new User();
        user.setId(USER_ID);
        org.mockito.Mockito.lenient()
                .when(userRepository.findById(USER_ID))
                .thenReturn(Optional.of(user));
        GmailConnection connection = new GmailConnection();
        connection.setUser(user);
        email = new Email();
        email.setId(EMAIL_ID);
        email.setBodyText(EMAIL_BODY);
        email.setFromAddress("customer@example.test");
        email.setSubject("Konnektorok szerelése");
        email.setGmailConnection(connection);

        CatalogCalculationConfig config = new CatalogCalculationConfig(
                Set.of(CalculationOperation.DIRECT), Map.of(), Map.of(), null, null);
        catalogItem = new CatalogItem();
        catalogItem.setId(900L);
        catalogItem.setName("Konnektor szerelési munkadíj");
        catalogItem.setUnit("db");
        catalogItem.setItemType(CatalogItemType.LABOR);
        catalogItem.setNetSellingUnitPrice(new BigDecimal("3500"));
        catalogItem.setEstimatedOwnLaborUnitCost(new BigDecimal("1700"));
        catalogItem.setCalculationConfigJson(objectMapper.writeValueAsString(config));
        org.mockito.Mockito.lenient()
                .when(quoteSetupValidationService.requireReady(USER_ID))
                .thenReturn(List.of(catalogItem));
        org.mockito.Mockito.lenient()
                .when(quoteSetupValidationService.catalogItemsForAnalysis(USER_ID))
                .thenReturn(List.of(catalogItem));
        org.mockito.Mockito.lenient()
                .when(quoteSetupValidationService.isUsableCatalogItem(
                        eq(USER_ID), any(CatalogItem.class)))
                .thenReturn(true);

        org.mockito.Mockito.lenient()
                .when(emailRepository.findByIdAndGmailConnectionUserId(EMAIL_ID, USER_ID))
                .thenReturn(Optional.of(email));
        org.mockito.Mockito.lenient()
                .when(catalogItemRepository.findAllByUserId(USER_ID)).thenReturn(List.of(catalogItem));
        org.mockito.Mockito.lenient().when(emailDraftRepository.save(any(EmailDraft.class))).thenAnswer(invocation -> {
            EmailDraft draft = invocation.getArgument(0);
            if (draft.getId() == null) {
                draft.setId(DRAFT_ID);
            }
            savedDraft = draft;
            return draft;
        });
        org.mockito.Mockito.lenient()
                .when(companyProfileRepository.findByUserId(USER_ID))
                .thenReturn(Optional.of(completeAamProfile()));
        org.mockito.Mockito.lenient()
                .when(emailDraftRepository.findById(DRAFT_ID))
                .thenAnswer(invocation -> Optional.ofNullable(savedDraft));
        org.mockito.Mockito.lenient()
                .when(emailDraftRepository.findTopByEmailIdOrderByCreatedAtDesc(EMAIL_ID))
                .thenAnswer(invocation -> Optional.ofNullable(savedDraft));
        org.mockito.Mockito.lenient()
                .when(emailDraftRepository.findByIdForUpdate(DRAFT_ID))
                .thenAnswer(invocation -> Optional.ofNullable(savedDraft));
    }

    @Test
    void savesAValidatedSnapshotAsTheOnlyQuoteLineSource() throws Exception {
        when(aiQuoteExtractionService.extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull()))
                .thenReturn(validExtraction());

        DraftDtos.AnalysisResponse response = aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);
        DraftQuoteSnapshot persisted = snapshotService.load(savedDraft);

        assertEquals(DRAFT_ID, response.draftId());
        assertEquals(1, response.lineItems().size());
        assertEquals(new BigDecimal("3500"), response.lineItems().getFirst().unitPrice());
        assertEquals(new BigDecimal("70000"), response.netQuotePrice());
        assertTrue(persisted.lineItems().getFirst().lineItemId().startsWith("line-"));
        assertTrue(persisted.lineItems().getFirst().workId().startsWith("work-"));
        assertEquals(0, new BigDecimal("20").compareTo(
                persisted.lineItems().getFirst().requiredQuantity().value()));
        assertEquals(response.quoteSnapshot(), persisted);
    }

    @Test
    void preservesManuallyEnteredClientNameAcrossReanalysis() throws Exception {
        when(aiQuoteExtractionService.extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull()))
                .thenReturn(validExtraction());

        DraftDtos.AnalysisResponse first = aiDraftService.analyzeEmail(
                EMAIL_ID, USER_ID, null, "Kovács Béla");
        DraftDtos.AnalysisResponse refreshed = aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);

        assertEquals("Kovács Béla", first.clientName());
        assertEquals("Kovács Béla", refreshed.clientName());
        assertEquals("Kovács Béla", savedDraft.getClientName());
    }

    @Test
    void settlementModeSelectionIsPersistedAndRepricesTheRelatedQuoteLine() throws Exception {
        catalogItem.setItemType(CatalogItemType.MATERIAL);
        when(aiQuoteExtractionService.extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull()))
                .thenReturn(validExtraction());

        DraftDtos.AnalysisResponse analysis = aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);
        String workId = analysis.quoteSnapshot().workItems().getFirst().workId();
        DraftDtos.GenerateDraftResponse laborOnly = aiDraftService.saveDraft(DRAFT_ID,
                new DraftDtos.SaveDraftRequest(
                        analysis.clientName(), analysis.lineItems(), analysis.additionalNotes(),
                        analysis.includeAdditionalNotes(), analysis.draftVersion(),
                        Map.of(workId, SettlementMode.LABOR_ONLY)),
                USER_ID);

        DraftQuoteSnapshot.QuoteWorkSnapshot updatedWork =
                laborOnly.quoteSnapshot().workItems().getFirst();
        DraftQuoteSnapshot.QuoteLineSnapshot excludedMaterial =
                laborOnly.quoteSnapshot().lineItems().getFirst();
        assertEquals(SettlementMode.LABOR_ONLY, updatedWork.settlementMode());
        assertEquals(SettlementMode.LABOR_ONLY, excludedMaterial.settlementMode());
        assertFalse(excludedMaterial.chargeable());
        assertEquals(BigDecimal.ZERO, excludedMaterial.netLineTotal());
        assertTrue(laborOnly.lineItems().isEmpty());

        DraftDtos.GenerateDraftResponse restored = aiDraftService.saveDraft(DRAFT_ID,
                new DraftDtos.SaveDraftRequest(
                        laborOnly.clientName(), laborOnly.lineItems(), laborOnly.additionalNotes(),
                        laborOnly.includeAdditionalNotes(), laborOnly.draftVersion(),
                        Map.of(workId, SettlementMode.MATERIAL_AND_LABOR)),
                USER_ID);
        assertEquals(SettlementMode.MATERIAL_AND_LABOR,
                restored.quoteSnapshot().workItems().getFirst().settlementMode());
        assertTrue(restored.quoteSnapshot().lineItems().getFirst().chargeable());
        assertEquals(1, restored.lineItems().size());
    }

    @Test
    void manualQuoteCanBeCreatedAndPreviewedWithoutAiOrCatalog() throws Exception {
        when(templateEngine.process(eq("draft"), any(Context.class))).thenReturn("<html>manual quote</html>");
        when(quotePdfService.render("<html>manual quote</html>"))
                .thenReturn("%PDF-manual".getBytes(java.nio.charset.StandardCharsets.US_ASCII));

        DraftDtos.GenerateDraftResponse empty = aiDraftService.createManualDraft(
                EMAIL_ID, new DraftDtos.ManualDraftRequest("Kézi ügyfél", "Telefonon egyeztetve"), USER_ID);
        assertTrue(empty.quoteSnapshot().lineItems().isEmpty());
        assertTrue(empty.quoteSnapshot().workItems().isEmpty());

        DraftDtos.GenerateDraftResponse withLine = aiDraftService.addManualLine(
                empty.draftId(), new DraftDtos.AddManualLineRequest(
                        "Kézi festési munka", new BigDecimal("45"), "m2",
                        new BigDecimal("3500"), CatalogItemType.LABOR, null, empty.draftVersion()), USER_ID);
        DraftDtos.GenerateDraftResponse preview = aiDraftService.previewDraft(
                empty.draftId(), new DraftDtos.FinalizeDraftRequest(
                        withLine.clientName(), withLine.lineItems(), withLine.additionalNotes(),
                        withLine.includeAdditionalNotes(), false, null, withLine.draftVersion()), USER_ID);
        byte[] pdf = aiDraftService.generatePdf(empty.draftId(), USER_ID);
        AiDtos.CoverageResponse coverage = aiDraftService.getCoverage(empty.draftId(), USER_ID);
        DraftDtos.GenerateDraftResponse sent = aiDraftService.finalizeDraft(
                empty.draftId(), new DraftDtos.FinalizeDraftRequest(
                        withLine.clientName(), withLine.lineItems(), withLine.additionalNotes(),
                        withLine.includeAdditionalNotes(), false, coverage.quoteFingerprint(),
                        withLine.draftVersion()), USER_ID);

        assertEquals("<html>manual quote</html>", preview.draftBody());
        assertTrue(pdf.length > 0);
        assertTrue(sent.quoteEmailSent());
        verify(quoteSetupValidationService, times(3)).requireCompanyProfileReady(USER_ID);
        verify(quoteSetupValidationService, never()).requireReady(USER_ID);
        verify(aiQuoteExtractionService, never()).extract(any(Email.class), any(), any(), any());
        verify(quoteEmailDeliveryService).sendQuote(
                eq(email), any(byte[].class), eq("MIRA-ajanlat.pdf"), eq("Kézi ügyfél"), any());
    }

    @Test
    void passesTheUsersSavedTradeProfileToQuoteExtraction() throws Exception {
        User user = new User();
        user.setId(USER_ID);
        user.setPrimaryTradeProfile(TradeProfile.PAINTING);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        when(aiQuoteExtractionService.extract(
                eq(email), eq(List.of(catalogItem)), isNull(), eq(TradeProfile.PAINTING)))
                .thenReturn(validExtraction());

        aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);

        verify(aiQuoteExtractionService).extract(
                eq(email), eq(List.of(catalogItem)), isNull(), eq(TradeProfile.PAINTING));
    }

    @Test
    void savesSupplementaryNotesWithoutAiAndReusesThatDraftForLaterAnalysis() throws Exception {
        DraftDtos.AdditionalNotesResponse savedNotes =
                aiDraftService.saveAdditionalNotes(EMAIL_ID, USER_ID, "  telefonos egyeztetés  ");

        assertEquals("telefonos egyeztetés", savedNotes.additionalNotes());
        assertEquals(EmailDraft.DraftStatus.DRAFT, savedDraft.getStatus());
        assertEquals("", savedDraft.getDraftBody());
        assertNull(savedDraft.getQuoteSnapshotJson());
        verify(aiQuoteExtractionService, never()).extract(any(), any(), any(), isNull());

        when(aiQuoteExtractionService.extract(
                eq(email), eq(List.of(catalogItem)), eq("telefonos egyeztetés"), isNull()))
                .thenReturn(validExtraction());
        DraftDtos.AnalysisResponse analysis =
                aiDraftService.analyzeEmail(EMAIL_ID, USER_ID, savedNotes.additionalNotes());

        assertEquals(DRAFT_ID, analysis.draftId());
        assertEquals("telefonos egyeztetés", savedDraft.getAdditionalNotes());
        assertTrue(savedDraft.getQuoteSnapshotJson() != null);
    }

    @Test
    void incompleteSetupAllowsAnalysisButBlocksFinalization() throws Exception {
        org.mockito.Mockito.doThrow(new QuoteSetupIncompleteException(
                        List.of("COMPANY_PROFILE", "CATALOG")))
                .when(quoteSetupValidationService).requireReady(USER_ID);
        when(quoteSetupValidationService.catalogItemsForAnalysis(USER_ID)).thenReturn(List.of());
        when(aiQuoteExtractionService.extract(eq(email), eq(List.of()), eq(null), isNull()))
                .thenReturn(validExtraction());

        DraftDtos.AnalysisResponse analysis = aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);

        assertEquals(DRAFT_ID, analysis.draftId());
        verify(aiQuoteExtractionService).extract(eq(email), eq(List.of()), eq(null), isNull());
        assertThrows(QuoteSetupIncompleteException.class,
                () -> aiDraftService.generateAndSaveDraft(EMAIL_ID, USER_ID));

        verify(quoteSetupValidationService).requireReady(USER_ID);
    }

    @Test
    void analysisControllerAllowsIncompleteSetupButGenerationControllerKeepsItsGuard() throws Exception {
        org.mockito.Mockito.doThrow(new QuoteSetupIncompleteException(
                        List.of("COMPANY_PROFILE", "CATALOG")))
                .when(quoteSetupValidationService).requireReady(USER_ID);
        when(aiQuoteExtractionService.extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull()))
                .thenReturn(validExtraction());
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(USER_ID, "test"));

        try {
            EmailDraftController analyzeController = new EmailDraftController(aiDraftService);
            DraftController generateController = new DraftController(new DraftService(), aiDraftService);

            assertEquals(DRAFT_ID,
                    analyzeController.analyze(EMAIL_ID, new DraftDtos.AnalyzeRequest(null)).getBody().draftId());
            assertThrows(QuoteSetupIncompleteException.class,
                    () -> generateController.generate(EMAIL_ID));

            verify(aiQuoteExtractionService).extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull());
            verify(emailDraftRepository).save(any(EmailDraft.class));
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    void preservesCoverageDecisionOnlyWhenTheAnalyzedWorkAndItsLineAreUnchanged() throws Exception {
        when(aiQuoteExtractionService.extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull()))
                .thenReturn(validExtraction());
        DraftDtos.AnalysisResponse first = aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);
        AiDtos.CoverageWorkItem work = aiDraftService.getCoverage(DRAFT_ID, USER_ID)
                .workItems().getFirst();
        DraftDtos.SaveDraftRequest unchanged = new DraftDtos.SaveDraftRequest(
                first.clientName(), first.lineItems(), null, false, first.draftVersion());
        aiDraftService.updateCoverageDecision(DRAFT_ID, work.workId(),
                new AiDtos.CoverageDecisionRequest(
                        AiDtos.CoverageStatus.INCLUDED, first.lineItems().getFirst().lineItemId(), unchanged),
                USER_ID);
        assertTrue(savedDraft.getCoverageDecisionsJson().contains("INCLUDED"));
        DraftQuoteSnapshot beforeReanalysis = snapshotService.load(savedDraft);

        DraftDtos.AnalysisResponse refreshed = aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);

        DraftQuoteSnapshot.QuoteWorkSnapshot priorWork = first.quoteSnapshot().workItems().getFirst();
        DraftQuoteSnapshot.QuoteWorkSnapshot newWork = refreshed.quoteSnapshot().workItems().getFirst();
        assertEquals(priorWork.source(), newWork.source());
        assertEquals(priorWork.originalRequest(), newWork.originalRequest());
        assertEquals(priorWork.sourceEvidence(), newWork.sourceEvidence());
        assertEquals(priorWork.customerRequestedUnit(), newWork.customerRequestedUnit());
        assertEquals(priorWork.customerRequestedQuantity(), newWork.customerRequestedQuantity());
        assertEquals(priorWork.settlementMode(), newWork.settlementMode());
        assertEquals(priorWork.explicitlyRequested(), newWork.explicitlyRequested());
        DraftQuoteSnapshot.QuoteLineSnapshot oldLine = beforeReanalysis.lineItems().getFirst();
        DraftQuoteSnapshot.QuoteLineSnapshot newLine = refreshed.quoteSnapshot().lineItems().getFirst();
        assertEquals(oldLine.catalogItemId(), newLine.catalogItemId());
        assertEquals(oldLine.calculationPlan(), newLine.calculationPlan());
        assertEquals(oldLine.calculationResult(), newLine.calculationResult());
        assertEquals(oldLine.requirements().size(), newLine.requirements().size());
        AiDtos.CoverageWorkItem retained = aiDraftService.getCoverage(DRAFT_ID, USER_ID)
                .workItems().getFirst();
        assertNotEquals(work.workId(), retained.workId());
        assertEquals(AiDtos.CoverageStatus.INCLUDED, retained.status());
        assertTrue(retained.userConfirmed(), savedDraft.getCoverageDecisionsJson());
        assertEquals(refreshed.lineItems().getFirst().lineItemId(), retained.linkedLineItemId());
    }

    @Test
    void clearsCoverageDecisionWhenTheAnalyzedLineChanges() throws Exception {
        when(aiQuoteExtractionService.extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull()))
                .thenReturn(validExtraction())
                .thenReturn(invalidOperationExtraction());
        DraftDtos.AnalysisResponse first = aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);
        AiDtos.CoverageWorkItem work = aiDraftService.getCoverage(DRAFT_ID, USER_ID)
                .workItems().getFirst();
        DraftDtos.SaveDraftRequest unchanged = new DraftDtos.SaveDraftRequest(
                first.clientName(), first.lineItems(), null, false, first.draftVersion());
        aiDraftService.updateCoverageDecision(DRAFT_ID, work.workId(),
                new AiDtos.CoverageDecisionRequest(
                        AiDtos.CoverageStatus.INCLUDED, first.lineItems().getFirst().lineItemId(), unchanged),
                USER_ID);

        aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);

        assertFalse(aiDraftService.getCoverage(DRAFT_ID, USER_ID).workItems().getFirst().userConfirmed());
    }

    @Test
    void persistsUserQuantityOverridesInTheSnapshotAndRepricesFromTheCatalog() throws Exception {
        when(emailDraftRepository.findByIdForUpdate(DRAFT_ID)).thenAnswer(invocation ->
                Optional.ofNullable(savedDraft));
        when(aiQuoteExtractionService.extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull()))
                .thenReturn(validExtraction());
        DraftDtos.AnalysisResponse analysis = aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);
        AiDtos.DraftLineItem original = analysis.lineItems().getFirst();
        DraftDtos.SaveDraftRequest override = new DraftDtos.SaveDraftRequest(
                analysis.clientName(),
                List.of(new AiDtos.DraftLineItem(
                        original.name(), original.unit(), new BigDecimal("15"),
                        new BigDecimal("4000"), new BigDecimal("60000"),
                        original.lineItemId(), original.catalogItemId(), "NET",
                        true, "Külön kiszállási feltétel", original.catalogUnitPrice(),
                        false, original.calculationParameters())),
                null,
                true,
                0L);

        DraftDtos.GenerateDraftResponse saved = aiDraftService.saveDraft(DRAFT_ID, override, USER_ID);

        assertEquals(new BigDecimal("60000"), saved.netQuotePrice());
        assertEquals(0, new BigDecimal("15").compareTo(saved.lineItems().getFirst().quantity()));
        assertEquals(0, new BigDecimal("15").compareTo(
                saved.quoteSnapshot().lineItems().getFirst().userOverrideQuantity().value()));
        assertEquals(new BigDecimal("4000"),
                saved.quoteSnapshot().lineItems().getFirst().manualNetUnitPrice());
        assertEquals(new BigDecimal("3500"),
                saved.quoteSnapshot().lineItems().getFirst().catalogItem().netSellingUnitPrice());
    }

    @Test
    void clearsMissingInputReviewWhenUserConfirmsItsValue() throws Exception {
        when(emailDraftRepository.findByIdForUpdate(DRAFT_ID)).thenAnswer(invocation ->
                Optional.ofNullable(savedDraft));
        when(aiQuoteExtractionService.extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull()))
                .thenReturn(missingCountReviewExtraction());
        DraftDtos.AnalysisResponse analysis = aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);
        AiDtos.DraftLineItem original = analysis.lineItems().getFirst();
        List<AiDtos.CalculationParameter> confirmedParameters = original.calculationParameters().stream()
                .map(parameter -> new AiDtos.CalculationParameter(
                        parameter.id(), parameter.value(), parameter.unit(), "USER_OVERRIDE", true, false))
                .toList();
        AiDtos.DraftLineItem confirmed = new AiDtos.DraftLineItem(
                original.name(), original.unit(), original.quantity(), original.unitPrice(),
                original.subtotal(), original.lineItemId(), original.catalogItemId(),
                original.priceBasis(), original.priceOverridden(), original.priceOverrideReason(),
                original.catalogUnitPrice(), false, confirmedParameters);

        DraftDtos.GenerateDraftResponse saved = aiDraftService.saveDraft(
                DRAFT_ID,
                new DraftDtos.SaveDraftRequest(
                        analysis.clientName(), List.of(confirmed), null, true, analysis.draftVersion()),
                USER_ID);

        var savedLine = saved.quoteSnapshot().lineItems().getFirst();
        assertEquals(CalculationStatus.VALID, savedLine.calculationResult().status());
        assertTrue(savedLine.calculationPlan().reviewReasons().isEmpty());
        assertTrue(savedLine.assumptions().isEmpty());
        assertTrue(saved.quoteSnapshot().workItems().getFirst().missingParameters().isEmpty());
    }

    @Test
    void persistsApprovalForLineAssumptionsWithoutChangedInputs() throws Exception {
        when(emailDraftRepository.findByIdForUpdate(DRAFT_ID)).thenAnswer(invocation ->
                Optional.ofNullable(savedDraft));
        when(aiQuoteExtractionService.extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull()))
                .thenReturn(lineAssumptionReviewExtraction());
        DraftDtos.AnalysisResponse analysis = aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);
        AiDtos.DraftLineItem original = analysis.lineItems().getFirst();
        AiDtos.DraftLineItem approved = new AiDtos.DraftLineItem(
                original.name(), original.unit(), original.quantity(), original.unitPrice(),
                original.subtotal(), original.lineItemId(), original.catalogItemId(),
                original.priceBasis(), original.priceOverridden(), original.priceOverrideReason(),
                original.catalogUnitPrice(), true, original.calculationParameters(),
                original.userOverrideLine(), original.itemType());

        DraftDtos.GenerateDraftResponse saved = aiDraftService.saveDraft(
                DRAFT_ID,
                new DraftDtos.SaveDraftRequest(
                        analysis.clientName(), List.of(approved), null, true, analysis.draftVersion()),
                USER_ID);

        DraftQuoteSnapshot.QuoteLineSnapshot savedLine = snapshotService.load(savedDraft).lineItems().getFirst();
        assertTrue(savedLine.assumptionsApproved());
        assertEquals(CalculationStatus.VALID, savedLine.calculationResult().status());
        assertEquals(saved.quoteSnapshot(), snapshotService.load(savedDraft));
    }

    @Test
    void pdfPreviewRendersOnlyValidatedSnapshotLines() throws Exception {
        when(emailDraftRepository.findById(DRAFT_ID)).thenAnswer(invocation ->
                Optional.ofNullable(savedDraft));
        when(emailDraftRepository.findByIdForUpdate(DRAFT_ID)).thenAnswer(invocation ->
                Optional.ofNullable(savedDraft));
        when(aiQuoteExtractionService.extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull()))
                .thenReturn(validExtraction());
        when(templateEngine.process(anyString(), any(Context.class))).thenReturn("snapshot-backed HTML");
        when(quotePdfService.render("snapshot-backed HTML")).thenReturn(new byte[]{1, 2, 3});
        DraftDtos.AnalysisResponse analysis = aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);
        DraftDtos.FinalizeDraftRequest previewRequest = new DraftDtos.FinalizeDraftRequest(
                analysis.clientName(), analysis.lineItems(), null, true, false, null, 0L);

        DraftDtos.GenerateDraftResponse preview =
                aiDraftService.previewDraft(DRAFT_ID, previewRequest, USER_ID);
        byte[] pdf = aiDraftService.generatePdf(DRAFT_ID, USER_ID);

        assertEquals("snapshot-backed HTML", preview.draftBody());
        assertEquals(List.of((byte) 1, (byte) 2, (byte) 3),
                java.util.stream.IntStream.range(0, pdf.length).mapToObj(index -> pdf[index]).toList());
        verify(quotePdfService).render("snapshot-backed HTML");
    }

    @Test
    void appliesConfiguredVatRateToServerCalculatedNetTotal() throws Exception {
        when(emailDraftRepository.findByIdForUpdate(DRAFT_ID)).thenAnswer(invocation ->
                Optional.ofNullable(savedDraft));
        CompanyProfile profile = new CompanyProfile();
        profile.setVatRegistered(true);
        profile.setTaxRegime("VAT_REGISTERED");
        profile.setVatRate(new BigDecimal("18"));
        when(companyProfileRepository.findByUserId(USER_ID)).thenReturn(Optional.of(profile));
        when(aiQuoteExtractionService.extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull()))
                .thenReturn(validExtraction());
        when(templateEngine.process(anyString(), any(Context.class))).thenReturn("taxed HTML");

        DraftDtos.AnalysisResponse analysis = aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);
        assertEquals(new BigDecimal("70000"), analysis.netQuotePrice());
        assertEquals(new BigDecimal("12600"), analysis.vatAmount());
        assertEquals(new BigDecimal("82600"), analysis.grossQuotePrice());
        assertTrue(analysis.taxConfigurationValid());

        aiDraftService.previewDraft(DRAFT_ID, new DraftDtos.FinalizeDraftRequest(
                analysis.clientName(), analysis.lineItems(), null, true, false, null, 0L), USER_ID);
        ArgumentCaptor<Context> context = ArgumentCaptor.forClass(Context.class);
        verify(templateEngine).process(eq("draft"), context.capture());
        assertEquals("18", context.getValue().getVariable("vatRate"));
        assertEquals("12 600", context.getValue().getVariable("vatTotal"));
        assertEquals("82 600", context.getValue().getVariable("grossTotal"));
    }

    @Test
    void appliesAamTaxRegimeWithoutChargingVat() throws Exception {
        when(aiQuoteExtractionService.extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull()))
                .thenReturn(validExtraction());

        DraftDtos.AnalysisResponse analysis = aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);

        assertEquals("AAM", analysis.taxRegime());
        assertTrue(analysis.taxConfigurationValid());
        assertEquals(new BigDecimal("70000"), analysis.netQuotePrice());
        assertEquals(BigDecimal.ZERO, analysis.vatAmount());
        assertEquals(new BigDecimal("70000"), analysis.grossQuotePrice());
    }

    @Test
    void rejectsStaleDraftVersionBeforeApplyingEdits() throws Exception {
        when(aiQuoteExtractionService.extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull()))
                .thenReturn(validExtraction());
        DraftDtos.AnalysisResponse analysis = aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);

        org.springframework.web.server.ResponseStatusException exception =
                assertThrows(org.springframework.web.server.ResponseStatusException.class,
                        () -> aiDraftService.saveDraft(DRAFT_ID, new DraftDtos.SaveDraftRequest(
                                analysis.clientName(), analysis.lineItems(), null, true, 5L), USER_ID));

        assertEquals(org.springframework.http.HttpStatus.CONFLICT, exception.getStatusCode());
    }

    @Test
    void mapsDistinctSameNamedUnmappedWorksAndRepeatingTheRequestIsIdempotent() throws Exception {
        when(aiQuoteExtractionService.extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull()))
                .thenReturn(twoUnmappedSameNameWorks());
        setCustomerDescription("20 m2 festése. 35 m2 festése.");
        DraftDtos.AnalysisResponse analysis = aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);
        DraftQuoteSnapshot before = analysis.quoteSnapshot();
        DraftQuoteSnapshot.QuoteWorkSnapshot first = before.workItems().get(0);
        DraftQuoteSnapshot.QuoteWorkSnapshot second = before.workItems().get(1);
        assertEquals(first.originalRequest(), second.originalRequest());
        assertTrue(first.customerRequestedQuantity().value()
                .compareTo(second.customerRequestedQuantity().value()) != 0);

        DraftDtos.AddCatalogLineRequest request = new DraftDtos.AddCatalogLineRequest(
                first.workId(), catalogItem.getId(), new BigDecimal("20"), "db",
                analysis.draftVersion(), first.unmappedLines().getFirst().unmappedId());
        DraftDtos.GenerateDraftResponse mapped =
                aiDraftService.mapUnmappedWork(DRAFT_ID, request, USER_ID);
        DraftDtos.GenerateDraftResponse repeated =
                aiDraftService.mapUnmappedWork(DRAFT_ID, request, USER_ID);

        assertEquals(1, mapped.quoteSnapshot().lineItems().size());
        assertEquals(1, repeated.quoteSnapshot().lineItems().size());
        assertEquals(first.workId(), repeated.quoteSnapshot().lineItems().getFirst().workId());
        assertEquals(com.buildassist.calculation.WorkRecognitionStatus.MAPPED,
                repeated.quoteSnapshot().workItems().get(0).recognitionStatus());
        assertEquals(second.customerRequestedQuantity(),
                repeated.quoteSnapshot().workItems().get(1).customerRequestedQuantity());
        assertEquals(com.buildassist.calculation.WorkRecognitionStatus.UNMAPPED,
                repeated.quoteSnapshot().workItems().get(1).recognitionStatus());
    }

    @Test
    void manualLineResolvesOnlyItsLinkedUnmappedSuggestionForContractorReview() throws Exception {
        when(aiQuoteExtractionService.extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull()))
                .thenReturn(twoUnmappedSameNameWorks());
        setCustomerDescription("20 m2 festése. 35 m2 festése.");
        DraftDtos.AnalysisResponse analysis = aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);
        DraftQuoteSnapshot.QuoteWorkSnapshot first = analysis.quoteSnapshot().workItems().getFirst();
        DraftQuoteSnapshot.QuoteWorkSnapshot second = analysis.quoteSnapshot().workItems().get(1);

        DraftDtos.GenerateDraftResponse added = aiDraftService.addManualLine(
                DRAFT_ID, new DraftDtos.AddManualLineRequest(
                        first.unmappedLines().getFirst().explanation(), new BigDecimal("20"), "m2",
                        new BigDecimal("1000"), CatalogItemType.LABOR, first.workId(),
                        first.unmappedLines().getFirst().unmappedId(), analysis.draftVersion()), USER_ID);

        DraftQuoteSnapshot.QuoteWorkSnapshot updatedFirst = added.quoteSnapshot().workItems().getFirst();
        DraftQuoteSnapshot.QuoteLineSnapshot manualLine = added.quoteSnapshot().lineItems().getFirst();
        assertTrue(updatedFirst.unmappedLines().isEmpty());
        assertEquals(com.buildassist.calculation.WorkRecognitionStatus.MAPPED,
                updatedFirst.recognitionStatus());
        assertEquals(first.workId(), manualLine.workId());
        assertTrue(manualLine.userOverrideLine());
        assertEquals(com.buildassist.calculation.WorkRecognitionStatus.UNMAPPED,
                added.quoteSnapshot().workItems().get(1).recognitionStatus());
        assertEquals(AiDtos.CoverageStatus.INCLUDED, added.coverageItems().getFirst().status());
        assertTrue(added.coverageItems().getFirst().userConfirmed());
        assertEquals(second.unmappedLines(), added.quoteSnapshot().workItems().get(1).unmappedLines());
    }

    @Test
    void manuallyAddingEachUnmappedSuggestionAutoApprovesWhenTheWorkIsFullyMapped() throws Exception {
        when(aiQuoteExtractionService.extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull()))
                .thenReturn(twoUnmappedLinesForOneWork());
        DraftDtos.AnalysisResponse analysis = aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);
        DraftQuoteSnapshot.QuoteWorkSnapshot work = analysis.quoteSnapshot().workItems().getFirst();
        assertEquals(2, work.unmappedLines().size());

        DraftDtos.GenerateDraftResponse firstAdded = aiDraftService.addManualLine(
                DRAFT_ID, new DraftDtos.AddManualLineRequest(
                        "Fal festése", new BigDecimal("20"), "m2", new BigDecimal("1000"),
                        CatalogItemType.LABOR, work.workId(), work.unmappedLines().getFirst().unmappedId(),
                        analysis.draftVersion()), USER_ID);
        DraftQuoteSnapshot.QuoteWorkSnapshot partiallyMapped = firstAdded.quoteSnapshot().workItems().getFirst();
        assertEquals(1, partiallyMapped.unmappedLines().size());
        assertEquals(com.buildassist.calculation.WorkRecognitionStatus.PARTIALLY_MAPPED,
                partiallyMapped.recognitionStatus());
        assertFalse(firstAdded.coverageItems().getFirst().userConfirmed());

        DraftDtos.GenerateDraftResponse secondAdded = aiDraftService.addManualLine(
                DRAFT_ID, new DraftDtos.AddManualLineRequest(
                        "Mennyezet festése", new BigDecimal("20"), "m2", new BigDecimal("1000"),
                        CatalogItemType.LABOR, work.workId(), partiallyMapped.unmappedLines().getFirst().unmappedId(),
                        firstAdded.draftVersion()), USER_ID);
        DraftQuoteSnapshot.QuoteWorkSnapshot fullyMapped = secondAdded.quoteSnapshot().workItems().getFirst();
        assertTrue(fullyMapped.unmappedLines().isEmpty());
        assertEquals(com.buildassist.calculation.WorkRecognitionStatus.MAPPED, fullyMapped.recognitionStatus());
        assertEquals(2, secondAdded.quoteSnapshot().lineItems().size());
        assertTrue(secondAdded.quoteSnapshot().lineItems().stream()
                .allMatch(DraftQuoteSnapshot.QuoteLineSnapshot::userOverrideLine));
        assertEquals(AiDtos.CoverageStatus.INCLUDED, secondAdded.coverageItems().getFirst().status());
        assertTrue(secondAdded.coverageItems().getFirst().userConfirmed());
    }

    @Test
    void unmappedCrushedStoneRequiresThicknessInsteadOfTreatingAreaAsVolume() throws Exception {
        configureCrushedStoneCatalog(null);
        setCustomerDescription("Kocsibeálló 45 m2, zúzottkő alapréteg szükséges.");
        when(aiQuoteExtractionService.extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull()))
                .thenReturn(crushedStoneExtraction());

        DraftDtos.AnalysisResponse analysis = aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);
        DraftQuoteSnapshot.QuoteWorkSnapshot work = analysis.quoteSnapshot().workItems().getFirst();
        String unmappedId = work.unmappedLines().getFirst().unmappedId();

        DraftDtos.WorkMappingPreviewResponse preview = aiDraftService.previewUnmappedWorkMapping(
                analysis.draftId(), work.workId(), catalogItem.getId(), unmappedId, USER_ID);
        assertEquals(com.buildassist.calculation.CalculationStatus.NEEDS_INPUT, preview.calculationStatus());
        assertEquals("thickness", preview.parameters().stream()
                .filter(parameter -> parameter.id().equals("thickness"))
                .findFirst().orElseThrow().id());

        DraftDtos.GenerateDraftResponse mapped = aiDraftService.mapUnmappedWork(
                analysis.draftId(), new DraftDtos.AddCatalogLineRequest(
                        work.workId(), catalogItem.getId(), null, null, analysis.draftVersion(),
                        unmappedId, List.of()), USER_ID);

        DraftQuoteSnapshot.QuoteLineSnapshot line = mapped.quoteSnapshot().lineItems().getFirst();
        assertEquals(com.buildassist.calculation.CalculationStatus.NEEDS_INPUT,
                line.calculationResult().status());
        assertNull(line.requiredQuantity());
        assertNull(line.netLineTotal());
    }

    @Test
    void contractorClarificationAnswersRepriceWithoutAnotherAiCallAndBlockUntilResolved() throws Exception {
        configureCrushedStoneCatalog(null);
        setCustomerDescription("Kocsibeálló 45 m2, zúzottkő alapréteg szükséges.");
        when(emailDraftRepository.findByIdForUpdate(DRAFT_ID))
                .thenAnswer(invocation -> Optional.ofNullable(savedDraft));
        when(aiQuoteExtractionService.extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull()))
                .thenReturn(mappedCrushedStoneClarificationExtraction());

        DraftDtos.AnalysisResponse analysis = aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);
        DraftQuoteSnapshot.QuoteWorkSnapshot work = analysis.quoteSnapshot().workItems().getFirst();
        DraftQuoteSnapshot.ClarificationSnapshot question = work.clarificationQuestions().getFirst();
        assertEquals("thickness", question.parameterId());
        assertEquals(DraftQuoteSnapshot.ClarificationStatus.OPEN, question.status());
        assertTrue(question.question().contains("rétegvastagságot"));
        assertFalse(question.question().contains("thickness"));

        DraftDtos.GenerateDraftResponse siteVisit = aiDraftService.resolveClarifications(
                DRAFT_ID, new DraftDtos.ResolveClarificationsRequest(
                        List.of(new DraftDtos.ClarificationAnswer(
                                question.clarificationId(),
                                DraftDtos.ClarificationAction.SITE_VISIT_REQUIRED,
                                null)),
                        analysis.draftVersion()), USER_ID);
        assertEquals(DraftQuoteSnapshot.ClarificationStatus.SITE_VISIT_REQUIRED,
                siteVisit.quoteSnapshot().workItems().getFirst().clarificationQuestions().getFirst().status());
        assertThrows(IllegalArgumentException.class, () -> aiDraftService.previewDraft(
                DRAFT_ID, new DraftDtos.FinalizeDraftRequest(
                        siteVisit.clientName(), siteVisit.lineItems(), siteVisit.additionalNotes(),
                        siteVisit.includeAdditionalNotes(), false, null, siteVisit.draftVersion()), USER_ID));

        DraftDtos.GenerateDraftResponse resolved = aiDraftService.resolveClarifications(
                DRAFT_ID, new DraftDtos.ResolveClarificationsRequest(
                        List.of(new DraftDtos.ClarificationAnswer(
                                question.clarificationId(),
                                DraftDtos.ClarificationAction.PROVIDE_VALUE,
                                new BigDecimal("0.20"))),
                        siteVisit.draftVersion()), USER_ID);

        DraftQuoteSnapshot.QuoteLineSnapshot line = resolved.quoteSnapshot().lineItems().getFirst();
        assertEquals(DraftQuoteSnapshot.ClarificationStatus.ANSWERED,
                resolved.quoteSnapshot().workItems().getFirst().clarificationQuestions().getFirst().status());
        assertTrue(resolved.quoteSnapshot().workItems().getFirst().missingParameters().isEmpty());
        assertTrue(line.assumptions().isEmpty());
        assertEquals(com.buildassist.calculation.CalculationStatus.VALID,
                line.calculationResult().status());
        assertEquals(0, new BigDecimal("9").compareTo(line.requiredQuantity().value()));
        assertEquals(0, new BigDecimal("45000").compareTo(resolved.netQuotePrice()));

        DraftDtos.GenerateDraftResponse updated = aiDraftService.resolveClarifications(
                DRAFT_ID, new DraftDtos.ResolveClarificationsRequest(
                        List.of(new DraftDtos.ClarificationAnswer(
                                question.clarificationId(),
                                DraftDtos.ClarificationAction.PROVIDE_VALUE,
                                new BigDecimal("0.30"))),
                        resolved.draftVersion()), USER_ID);
        assertEquals(0, new BigDecimal("13.5").compareTo(
                updated.quoteSnapshot().lineItems().getFirst().requiredQuantity().value()));
        assertEquals(0, new BigDecimal("67500").compareTo(updated.netQuotePrice()));
        verify(aiQuoteExtractionService, times(1)).extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull());
    }

    @Test
    void doesNotSaveOrBuildADraftWhenAiRejectsAnOffTopicRequest() throws Exception {
        configureCrushedStoneCatalog(null);
        email.setBodyText("Nyaralásról szeretnék kérdezni.");
        String message = "Ez a szöveg nem építőipari ajánlatkérés.";
        when(aiQuoteExtractionService.extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull()))
                .thenReturn(new AiQuoteDtos.StructuredExtraction(
                        null, List.of(), List.of(), List.of(), false, message));

        IllegalArgumentException exception = org.junit.jupiter.api.Assertions.assertThrows(
                IllegalArgumentException.class,
                () -> aiDraftService.analyzeEmail(EMAIL_ID, USER_ID));

        assertEquals(message, exception.getMessage());
        verify(emailDraftRepository, org.mockito.Mockito.never())
                .save(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void doesNotAskForASeparateClarificationForAnAiEstimate() throws Exception {
        configureCrushedStoneCatalog(null);
        setCustomerDescription("Kocsibeálló 45 m2, zúzottkő alapréteg szükséges.");
        when(aiQuoteExtractionService.extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull()))
                .thenReturn(mappedCrushedStoneEstimateExtraction());

        DraftDtos.AnalysisResponse analysis = aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);
        DraftQuoteSnapshot.QuoteWorkSnapshot work = analysis.quoteSnapshot().workItems().getFirst();
        DraftQuoteSnapshot.QuoteLineSnapshot line = analysis.quoteSnapshot().lineItems().getFirst();
        CalculationInput thickness = line.calculationPlan().inputs().stream()
                .filter(input -> input.id().equals("thickness")).findFirst().orElseThrow();
        assertEquals(InputSource.AI_ASSUMPTION, thickness.source());
        assertFalse(thickness.approved());
        assertEquals(com.buildassist.calculation.CalculationStatus.ESTIMATE,
                line.calculationResult().status());
        assertTrue(work.clarificationQuestions().isEmpty());
    }

    @Test
    void asksOnlyForAnInputThatCannotBeEstimated() throws Exception {
        configureCrushedStoneCatalog(null);
        setCustomerDescription("Kocsibeálló 45 m2, zúzottkő alapréteg szükséges.");
        when(aiQuoteExtractionService.extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull()))
                .thenReturn(mappedCrushedStoneEstimateWithMissingCustomerInputExtraction());

        DraftDtos.AnalysisResponse analysis = aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);
        DraftQuoteSnapshot.QuoteWorkSnapshot work = analysis.quoteSnapshot().workItems().getFirst();
        DraftQuoteSnapshot.ClarificationSnapshot missingInputQuestion = work.clarificationQuestions().stream()
                .filter(question -> question.parameterId().equals("access_width"))
                .findFirst().orElseThrow();
        DraftQuoteSnapshot.QuoteLineSnapshot line = analysis.quoteSnapshot().lineItems().getFirst();
        CalculationInput thickness = line.calculationPlan().inputs().stream()
                .filter(input -> input.id().equals("thickness")).findFirst().orElseThrow();
        assertEquals(InputSource.AI_ASSUMPTION, thickness.source());
        assertFalse(thickness.approved());
        assertEquals(com.buildassist.calculation.CalculationStatus.NEEDS_INPUT,
                line.calculationResult().status());
        assertEquals(DraftQuoteSnapshot.ClarificationStatus.OPEN,
                analysis.quoteSnapshot().workItems().getFirst().clarificationQuestions().stream()
                        .filter(question -> question.clarificationId().equals(missingInputQuestion.clarificationId()))
                        .findFirst().orElseThrow().status());
        assertEquals(1, work.clarificationQuestions().size());
    }

    @Test
    void unmappedCrushedStoneUsesUserThicknessAndPersistsCalculatedQuantityAndPrice() throws Exception {
        configureCrushedStoneCatalog(null);
        setCustomerDescription("Kocsibeálló 45 m2, zúzottkő alapréteg szükséges.");
        when(aiQuoteExtractionService.extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull()))
                .thenReturn(crushedStoneExtraction());
        DraftDtos.AnalysisResponse analysis = aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);
        DraftQuoteSnapshot.QuoteWorkSnapshot work = analysis.quoteSnapshot().workItems().getFirst();

        DraftDtos.GenerateDraftResponse mapped = aiDraftService.mapUnmappedWork(
                analysis.draftId(), new DraftDtos.AddCatalogLineRequest(
                        work.workId(), catalogItem.getId(), null, null, analysis.draftVersion(),
                        work.unmappedLines().getFirst().unmappedId(),
                        List.of(new DraftDtos.MappingParameterValue(
                                "thickness", new BigDecimal("15"), "cm"))), USER_ID);

        DraftQuoteSnapshot.QuoteLineSnapshot line = mapped.quoteSnapshot().lineItems().getFirst();
        assertEquals(com.buildassist.calculation.CalculationStatus.VALID,
                line.calculationResult().status());
        assertEquals(0, new BigDecimal("6.75").compareTo(line.requiredQuantity().value()));
        assertEquals(0, new BigDecimal("33750").compareTo(line.netLineTotal()));
        assertEquals(InputSource.USER_OVERRIDE, line.calculationPlan().inputs().stream()
                .filter(input -> input.id().equals("thickness")).findFirst().orElseThrow().source());
        assertEquals(0, new BigDecimal("0.15").compareTo(line.calculationPlan().inputs().stream()
                .filter(input -> input.id().equals("thickness")).findFirst().orElseThrow().value()));
        assertEquals(mapped.quoteSnapshot(), snapshotService.load(savedDraft));
    }

    @Test
    void changingMappedThicknessRecalculatesPriceAndInvalidatesLineFingerprint() throws Exception {
        configureCrushedStoneCatalog(null);
        setCustomerDescription("Kocsibeálló 45 m2, zúzottkő alapréteg szükséges.");
        when(aiQuoteExtractionService.extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull()))
                .thenReturn(crushedStoneExtraction());
        DraftDtos.AnalysisResponse analysis = aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);
        DraftQuoteSnapshot.QuoteWorkSnapshot work = analysis.quoteSnapshot().workItems().getFirst();
        DraftDtos.GenerateDraftResponse mapped = aiDraftService.mapUnmappedWork(
                analysis.draftId(), new DraftDtos.AddCatalogLineRequest(
                        work.workId(), catalogItem.getId(), null, null, analysis.draftVersion(),
                        work.unmappedLines().getFirst().unmappedId(),
                        List.of(new DraftDtos.MappingParameterValue(
                                "thickness", new BigDecimal("15"), "cm"))), USER_ID);
        DraftQuoteSnapshot.QuoteLineSnapshot originalLine = mapped.quoteSnapshot().lineItems().getFirst();
        String originalFingerprint = coverageService.lineItemFingerprint(mapped.quoteSnapshot(), originalLine);
        AiDtos.DraftLineItem originalDto = mapped.lineItems().getFirst();
        List<AiDtos.CalculationParameter> updatedParameters = originalDto.calculationParameters().stream()
                .map(parameter -> parameter.id().equals("thickness")
                        ? new AiDtos.CalculationParameter(
                                parameter.id(), new BigDecimal("0.20"), "m", "USER_OVERRIDE", true, false)
                        : parameter)
                .toList();
        AiDtos.DraftLineItem updatedDto = new AiDtos.DraftLineItem(
                originalDto.name(), originalDto.unit(), originalDto.quantity(), originalDto.unitPrice(),
                originalDto.subtotal(), originalDto.lineItemId(), originalDto.catalogItemId(),
                originalDto.priceBasis(), originalDto.priceOverridden(), originalDto.priceOverrideReason(),
                originalDto.catalogUnitPrice(), originalDto.assumptionsApproved(), updatedParameters,
                originalDto.userOverrideLine(), originalDto.itemType());

        DraftDtos.GenerateDraftResponse updated = aiDraftService.saveDraft(
                DRAFT_ID, new DraftDtos.SaveDraftRequest(
                        mapped.clientName(), List.of(updatedDto), null, true, mapped.draftVersion()), USER_ID);

        DraftQuoteSnapshot.QuoteLineSnapshot updatedLine = updated.quoteSnapshot().lineItems().getFirst();
        assertEquals(0, new BigDecimal("9").compareTo(updatedLine.requiredQuantity().value()));
        assertEquals(0, new BigDecimal("45000").compareTo(updatedLine.netLineTotal()));
        assertNotEquals(originalFingerprint,
                coverageService.lineItemFingerprint(updated.quoteSnapshot(), updatedLine));
    }

    @Test
    void unmappedCrushedStoneUsesOnlyConfiguredCatalogDefaultAndShowsItForReview() throws Exception {
        configureCrushedStoneCatalog(new CatalogParameterDefault(
                new BigDecimal("0.15"), "m", InputSource.CATALOG_DEFAULT));
        setCustomerDescription("Kocsibeálló 45 m2, zúzottkő alapréteg szükséges.");
        when(aiQuoteExtractionService.extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull()))
                .thenReturn(crushedStoneExtraction());
        DraftDtos.AnalysisResponse analysis = aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);
        DraftQuoteSnapshot.QuoteWorkSnapshot work = analysis.quoteSnapshot().workItems().getFirst();

        DraftDtos.WorkMappingPreviewResponse preview = aiDraftService.previewUnmappedWorkMapping(
                analysis.draftId(), work.workId(), catalogItem.getId(),
                work.unmappedLines().getFirst().unmappedId(), USER_ID);
        DraftDtos.MappingParameterDescriptor thickness = preview.parameters().stream()
                .filter(parameter -> parameter.id().equals("thickness")).findFirst().orElseThrow();
        assertEquals("CATALOG_DEFAULT", thickness.source());
        assertEquals("cm", thickness.displayUnit());
        assertEquals(0, new BigDecimal("15").compareTo(thickness.displayValue()));

        DraftDtos.GenerateDraftResponse mapped = aiDraftService.mapUnmappedWork(
                analysis.draftId(), new DraftDtos.AddCatalogLineRequest(
                        work.workId(), catalogItem.getId(), null, null, analysis.draftVersion(),
                        work.unmappedLines().getFirst().unmappedId(), List.of()), USER_ID);
        DraftQuoteSnapshot.QuoteLineSnapshot line = mapped.quoteSnapshot().lineItems().getFirst();
        assertEquals(0, new BigDecimal("6.75").compareTo(line.requiredQuantity().value()));
        assertEquals(InputSource.CATALOG_DEFAULT, line.calculationPlan().inputs().stream()
                .filter(input -> input.id().equals("thickness")).findFirst().orElseThrow().source());
    }

    @Test
    void verifiedCustomerThicknessTakesPrecedenceOverCatalogDefault() throws Exception {
        configureCrushedStoneCatalog(new CatalogParameterDefault(
                new BigDecimal("0.15"), "m", InputSource.CATALOG_DEFAULT));
        setCustomerDescription("Kocsibeálló 45 m2, a zúzottkő alapréteg vastagsága 20 cm.");
        when(aiQuoteExtractionService.extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull()))
                .thenReturn(crushedStoneExtractionWithCustomerThickness());
        DraftDtos.AnalysisResponse analysis = aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);
        DraftQuoteSnapshot.QuoteWorkSnapshot work = analysis.quoteSnapshot().workItems().getFirst();

        DraftDtos.GenerateDraftResponse mapped = aiDraftService.mapUnmappedWork(
                analysis.draftId(), new DraftDtos.AddCatalogLineRequest(
                        work.workId(), catalogItem.getId(), null, null, analysis.draftVersion(),
                        work.unmappedLines().getFirst().unmappedId(), List.of()), USER_ID);

        DraftQuoteSnapshot.QuoteLineSnapshot line = mapped.quoteSnapshot().lineItems().getFirst();
        assertEquals(0, new BigDecimal("9").compareTo(line.requiredQuantity().value()));
        assertEquals(InputSource.CUSTOMER_EMAIL, line.calculationPlan().inputs().stream()
                .filter(input -> input.id().equals("thickness")).findFirst().orElseThrow().source());
    }

    @Test
    void manualQuoteLineCanBeAddedEditedAndDeletedWithoutChangingCatalog() throws Exception {
        when(emailDraftRepository.findByIdForUpdate(DRAFT_ID))
                .thenAnswer(invocation -> Optional.ofNullable(savedDraft));
        when(aiQuoteExtractionService.extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull()))
                .thenReturn(validExtraction());
        DraftDtos.AnalysisResponse analysis = aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);
        String workId = analysis.quoteSnapshot().workItems().getFirst().workId();

        DraftDtos.GenerateDraftResponse added = aiDraftService.addManualLine(
                DRAFT_ID, new DraftDtos.AddManualLineRequest(
                        "Egyszeri kiszállási díj", new BigDecimal("2"), "db",
                        new BigDecimal("1250"), CatalogItemType.OTHER, workId, 0L), USER_ID);
        DraftQuoteSnapshot.QuoteLineSnapshot manual = added.quoteSnapshot().lineItems().stream()
                .filter(DraftQuoteSnapshot.QuoteLineSnapshot::userOverrideLine)
                .findFirst().orElseThrow();
        assertNull(manual.catalogItemId());
        assertEquals(new BigDecimal("2500"), manual.netLineTotal());
        assertEquals(new BigDecimal("3500"), catalogItem.getNetSellingUnitPrice());

        DraftDtos.GenerateDraftResponse edited = aiDraftService.updateManualLine(
                DRAFT_ID, manual.lineItemId(), new DraftDtos.UpdateManualLineRequest(
                        "Módosított kiszállási díj", new BigDecimal("3"), "db",
                        new BigDecimal("1000"), CatalogItemType.OTHER, 0L), USER_ID);
        DraftQuoteSnapshot.QuoteLineSnapshot updated = edited.quoteSnapshot().lineItems().stream()
                .filter(line -> line.lineItemId().equals(manual.lineItemId())).findFirst().orElseThrow();
        assertEquals("Módosított kiszállási díj", updated.catalogItem().name());
        assertEquals(new BigDecimal("3000"), updated.netLineTotal());

        DraftDtos.GenerateDraftResponse deleted = aiDraftService.deleteManualLine(
                DRAFT_ID, manual.lineItemId(), 0L, USER_ID);
        assertTrue(deleted.quoteSnapshot().lineItems().stream()
                .noneMatch(line -> line.lineItemId().equals(manual.lineItemId())));
        assertEquals(1, deleted.quoteSnapshot().lineItems().size());
    }

    @Test
    void unresolvedAiRecommendationDoesNotBlockAValidQuotePreview() throws Exception {
        when(emailDraftRepository.findByIdForUpdate(DRAFT_ID))
                .thenAnswer(invocation -> Optional.ofNullable(savedDraft));
        when(aiQuoteExtractionService.extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull()))
                .thenReturn(recommendationExtraction());
        DraftDtos.AnalysisResponse analysis = aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);
        DraftQuoteSnapshot.QuoteWorkSnapshot recommendation = analysis.quoteSnapshot().workItems().stream()
                .filter(work -> !work.explicitlyRequested())
                .findFirst().orElseThrow();

        assertEquals(1, analysis.lineItems().size());
        assertEquals(1, analysis.coverageItems().size());
        when(templateEngine.process(eq("draft"), any(Context.class))).thenReturn("<html>quote</html>");
        DraftDtos.GenerateDraftResponse preview = aiDraftService.previewDraft(
                DRAFT_ID, new DraftDtos.FinalizeDraftRequest(
                        analysis.clientName(), analysis.lineItems(), null, true,
                        false, null, analysis.draftVersion()), USER_ID);
        assertEquals("<html>quote</html>", preview.draftBody());

        DraftDtos.GenerateDraftResponse deleted = aiDraftService.deleteAiRecommendation(
                DRAFT_ID, recommendation.workId(), analysis.draftVersion(), USER_ID);
        assertTrue(deleted.quoteSnapshot().workItems().stream()
                .noneMatch(work -> work.workId().equals(recommendation.workId())));
        assertEquals(1, deleted.lineItems().size());

        DraftDtos.AnalysisResponse addAnalysis = aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);
        DraftQuoteSnapshot.QuoteWorkSnapshot toAdd = addAnalysis.quoteSnapshot().workItems().stream()
                .filter(work -> !work.explicitlyRequested())
                .findFirst().orElseThrow();
        DraftDtos.GenerateDraftResponse added = aiDraftService.addManualLine(
                DRAFT_ID, new DraftDtos.AddManualLineRequest(
                        "Kábelezés ellenőrzése", BigDecimal.ONE, "db",
                        new BigDecimal("2000"), CatalogItemType.LABOR,
                        toAdd.workId(), addAnalysis.draftVersion()), USER_ID);
        DraftQuoteSnapshot.QuoteWorkSnapshot quotedRecommendation = added.quoteSnapshot().workItems().stream()
                .filter(work -> work.workId().equals(toAdd.workId()))
                .findFirst().orElseThrow();
        assertTrue(quotedRecommendation.explicitlyRequested());
        assertEquals(InputSource.USER_OVERRIDE, quotedRecommendation.source());
        assertEquals(2, added.lineItems().size());
        assertEquals(1, added.coverageItems().size());
    }

    @Test
    void unresolvedAiRecommendationDoesNotBlockConfirmedQuoteEmail() throws Exception {
        when(emailDraftRepository.findByIdForUpdate(DRAFT_ID))
                .thenAnswer(invocation -> Optional.ofNullable(savedDraft));
        when(aiQuoteExtractionService.extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull()))
                .thenReturn(recommendationExtraction());
        when(templateEngine.process(eq("draft"), any(Context.class))).thenReturn("<html>quote</html>");
        when(quotePdfService.render("<html>quote</html>"))
                .thenReturn("%PDF-quote".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        DraftDtos.AnalysisResponse analysis = aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);
        AiDtos.CoverageResponse coverage = aiDraftService.getCoverage(DRAFT_ID, USER_ID);

        DraftDtos.GenerateDraftResponse sent = aiDraftService.finalizeDraft(
                DRAFT_ID, new DraftDtos.FinalizeDraftRequest(
                        analysis.clientName(), analysis.lineItems(), analysis.additionalNotes(),
                        analysis.includeAdditionalNotes(), true, coverage.quoteFingerprint(),
                        analysis.draftVersion()), USER_ID);

        assertTrue(sent.quoteEmailSent());
        verify(quoteEmailDeliveryService).sendQuote(
                eq(email), any(byte[].class), eq("MIRA-ajanlat.pdf"),
                eq(analysis.clientName()), any());
    }

    @Test
    void reanalysisPreservesStandaloneManualLines() throws Exception {
        when(aiQuoteExtractionService.extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull()))
                .thenReturn(validExtraction());
        DraftDtos.AnalysisResponse initial = aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);
        DraftDtos.GenerateDraftResponse added = aiDraftService.addManualLine(
                DRAFT_ID, new DraftDtos.AddManualLineRequest(
                        "Egyszeri kiszállási díj", new BigDecimal("2"), "db",
                        new BigDecimal("1250"), CatalogItemType.OTHER, null, 0L), USER_ID);
        String manualLineId = added.quoteSnapshot().lineItems().stream()
                .filter(DraftQuoteSnapshot.QuoteLineSnapshot::userOverrideLine)
                .findFirst().orElseThrow().lineItemId();

        String additionalNotes = "Telefonos egyeztetés alapján";
        when(aiQuoteExtractionService.extract(
                eq(email), eq(List.of(catalogItem)), eq(additionalNotes), isNull()))
                .thenReturn(validExtraction());

        DraftDtos.AnalysisResponse reanalyzed =
                aiDraftService.analyzeEmail(EMAIL_ID, USER_ID, additionalNotes);
        DraftQuoteSnapshot.QuoteLineSnapshot preservedLine = reanalyzed.quoteSnapshot().lineItems().stream()
                .filter(line -> line.lineItemId().equals(manualLineId))
                .findFirst().orElseThrow();
        DraftQuoteSnapshot.QuoteWorkSnapshot preservedWork = reanalyzed.quoteSnapshot().workItems().stream()
                .filter(work -> work.workId().equals(preservedLine.workId()))
                .findFirst().orElseThrow();

        assertEquals(2, reanalyzed.lineItems().size());
        assertEquals(new BigDecimal("72500"), reanalyzed.netQuotePrice());
        assertEquals(InputSource.USER_OVERRIDE, preservedWork.source());
        assertEquals(1, reanalyzed.coverageItems().size());
        assertEquals(additionalNotes, reanalyzed.additionalNotes());
        assertEquals(initial.clientName(), reanalyzed.clientName());
    }

    @Test
    void reanalysisReattachesManualLinesToAUniqueMatchingAnalyzedWork() throws Exception {
        when(aiQuoteExtractionService.extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull()))
                .thenReturn(validExtraction());
        DraftDtos.AnalysisResponse initial = aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);
        String oldWorkId = initial.quoteSnapshot().workItems().getFirst().workId();
        DraftDtos.GenerateDraftResponse added = aiDraftService.addManualLine(
                DRAFT_ID, new DraftDtos.AddManualLineRequest(
                        "Egyszeri kiszállási díj", new BigDecimal("2"), "db",
                        new BigDecimal("1250"), CatalogItemType.OTHER, oldWorkId, 0L), USER_ID);
        String manualLineId = added.quoteSnapshot().lineItems().stream()
                .filter(DraftQuoteSnapshot.QuoteLineSnapshot::userOverrideLine)
                .findFirst().orElseThrow().lineItemId();
        String additionalNotes = "Telefonos egyeztetés alapján";
        when(aiQuoteExtractionService.extract(
                eq(email), eq(List.of(catalogItem)), eq(additionalNotes), isNull()))
                .thenReturn(validExtraction());

        DraftDtos.AnalysisResponse reanalyzed =
                aiDraftService.analyzeEmail(EMAIL_ID, USER_ID, additionalNotes);
        DraftQuoteSnapshot.QuoteLineSnapshot preservedLine = reanalyzed.quoteSnapshot().lineItems().stream()
                .filter(line -> line.lineItemId().equals(manualLineId))
                .findFirst().orElseThrow();
        DraftQuoteSnapshot.QuoteWorkSnapshot analyzedWork = reanalyzed.quoteSnapshot().workItems().stream()
                .filter(work -> work.source() == InputSource.CUSTOMER_EMAIL)
                .findFirst().orElseThrow();

        assertEquals(2, reanalyzed.lineItems().size());
        assertNotEquals(oldWorkId, analyzedWork.workId());
        assertEquals(analyzedWork.workId(), preservedLine.workId());
        assertEquals(1, reanalyzed.coverageItems().size());
    }

    @Test
    void rejectsManualLineEditsForAnotherTenantsDraft() throws Exception {
        when(emailDraftRepository.findByIdForUpdate(DRAFT_ID))
                .thenAnswer(invocation -> Optional.ofNullable(savedDraft));
        when(aiQuoteExtractionService.extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull()))
                .thenReturn(validExtraction());
        aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);

        assertThrows(IllegalArgumentException.class, () -> aiDraftService.addManualLine(
                DRAFT_ID, new DraftDtos.AddManualLineRequest(
                        "Kiszállás", BigDecimal.ONE, "db", new BigDecimal("1000"),
                        CatalogItemType.OTHER, null, 0L), USER_ID + 1));
    }

    @Test
    void warningAcknowledgementCannotFinalizeAnInvalidCalculation() throws Exception {
        AiQuoteDtos.StructuredExtraction extraction = invalidOperationExtraction();
        when(emailDraftRepository.findById(DRAFT_ID)).thenAnswer(invocation ->
                Optional.ofNullable(savedDraft));
        when(emailDraftRepository.findByIdForUpdate(DRAFT_ID)).thenAnswer(invocation ->
                Optional.ofNullable(savedDraft));
        when(aiQuoteExtractionService.extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull()))
                .thenReturn(extraction);

        DraftDtos.AnalysisResponse analysis = aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);
        assertEquals(com.buildassist.calculation.CalculationStatus.INVALID, analysis.calculationStatus());
        assertNull(analysis.netQuotePrice());
        assertEquals(1, analysis.lineItems().size());
        assertNull(analysis.lineItems().getFirst().quantity());
        assertNull(analysis.lineItems().getFirst().subtotal());

        savedDraft.setReviewWarningsJson(objectMapper.writeValueAsString(List.of("manual warning")));
        AiDtos.CoverageResponse coverage = aiDraftService.getCoverage(DRAFT_ID, USER_ID);
        assertEquals(AiDtos.CoverageStatus.NEEDS_REVIEW, coverage.workItems().getFirst().status());
        DraftDtos.SaveDraftRequest unchanged = new DraftDtos.SaveDraftRequest(
                analysis.clientName(), analysis.lineItems(), null, true, 0L);
        AiDtos.CoverageWarning warning = coverage.warnings().stream()
                .filter(item -> item.text().equals("manual warning"))
                .findFirst().orElseThrow();
        aiDraftService.updateCoverageDecision(DRAFT_ID, warning.warningId(),
                new AiDtos.CoverageDecisionRequest(
                        AiDtos.CoverageStatus.INCLUDED, null, unchanged), USER_ID);
        AiDtos.CoverageResponse acknowledged = aiDraftService.getCoverage(DRAFT_ID, USER_ID);
        assertTrue(acknowledged.warnings().stream()
                .filter(item -> item.warningId().equals(warning.warningId()))
                .findFirst().orElseThrow().acknowledged());

        DraftDtos.FinalizeDraftRequest bypassAttempt = new DraftDtos.FinalizeDraftRequest(
                analysis.clientName(), analysis.lineItems(), null, true,
                true, acknowledged.quoteFingerprint(), 0L);
        assertThrows(IllegalArgumentException.class,
                () -> aiDraftService.finalizeDraft(DRAFT_ID, bypassAttempt, USER_ID));
        verify(quotePdfService, never()).render(any(String.class));
        verify(quoteEmailDeliveryService, never()).sendQuote(
                any(Email.class), any(byte[].class), anyString(), anyString(), any());
    }

    @Test
    void acceptsManualQuoteQuantityWhenTheCalculationPlanHasNoUnambiguousOutput() throws Exception {
        when(emailDraftRepository.findByIdForUpdate(DRAFT_ID)).thenAnswer(invocation ->
                Optional.ofNullable(savedDraft));
        when(aiQuoteExtractionService.extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull()))
                .thenReturn(ambiguousOutputExtraction());

        DraftDtos.AnalysisResponse analysis = aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);
        AiDtos.DraftLineItem original = analysis.lineItems().getFirst();
        assertNull(original.quantity());
        assertEquals(com.buildassist.calculation.CalculationStatus.INVALID, analysis.calculationStatus());

        DraftDtos.GenerateDraftResponse saved = aiDraftService.saveDraft(DRAFT_ID,
                new DraftDtos.SaveDraftRequest(
                        analysis.clientName(),
                        List.of(new AiDtos.DraftLineItem(
                                original.name(), original.unit(), new BigDecimal("12"),
                                original.unitPrice(), null, original.lineItemId(), original.catalogItemId(),
                                original.priceBasis(), original.priceOverridden(), original.priceOverrideReason(),
                                original.catalogUnitPrice(), original.assumptionsApproved(),
                                original.calculationParameters(), original.userOverrideLine(), original.itemType())),
                        null, true, analysis.draftVersion()),
                USER_ID);

        assertEquals(new BigDecimal("42000"), saved.netQuotePrice());
        assertEquals(new BigDecimal("12"), saved.lineItems().getFirst().quantity());
        assertEquals(com.buildassist.calculation.CalculationStatus.VALID,
                saved.quoteSnapshot().lineItems().getFirst().calculationResult().status());
        assertEquals("manualDirect",
                saved.quoteSnapshot().lineItems().getFirst().calculationPlan().outputReference());
    }

    @Test
    void finalizeSendsCentralQuoteEmailAndMarksDraftSentOnlyOnce() throws Exception {
        DraftDtos.AnalysisResponse analysis = prepareValidDraftForFinalization();
        DraftDtos.FinalizeDraftRequest request = new DraftDtos.FinalizeDraftRequest(
                analysis.clientName(), analysis.lineItems(), null, true, false,
                null, analysis.draftVersion());

        DraftDtos.GenerateDraftResponse sent =
                aiDraftService.finalizeDraft(DRAFT_ID, request, USER_ID);
        DraftDtos.GenerateDraftResponse repeated =
                aiDraftService.finalizeDraft(DRAFT_ID, request, USER_ID);

        assertTrue(sent.quoteEmailSent());
        assertTrue(repeated.quoteEmailSent());
        assertEquals(EmailDraft.DraftStatus.SENT, savedDraft.getStatus());
        assertTrue(savedDraft.getSentAt() != null);
        verify(quoteEmailDeliveryService, times(1)).sendQuote(
                eq(email), any(byte[].class), eq("MIRA-ajanlat.pdf"),
                eq(analysis.clientName()), any());
    }

    @Test
    void failedQuoteEmailDeliveryDoesNotMarkDraftSent() throws Exception {
        DraftDtos.AnalysisResponse analysis = prepareValidDraftForFinalization();
        DraftDtos.FinalizeDraftRequest request = new DraftDtos.FinalizeDraftRequest(
                analysis.clientName(), analysis.lineItems(), null, true, false,
                null, analysis.draftVersion());
        org.mockito.Mockito.doThrow(new jakarta.mail.MessagingException("SMTP unavailable"))
                .when(quoteEmailDeliveryService).sendQuote(
                        any(Email.class), any(byte[].class), anyString(), anyString(), any());

        assertThrows(IllegalStateException.class,
                () -> aiDraftService.finalizeDraft(DRAFT_ID, request, USER_ID));

        assertFalse(savedDraft.getStatus() == EmailDraft.DraftStatus.SENT);
        assertNull(savedDraft.getSentAt());
    }

    private DraftDtos.AnalysisResponse prepareValidDraftForFinalization() throws Exception {
        when(aiQuoteExtractionService.extract(eq(email), eq(List.of(catalogItem)), eq(null), isNull()))
                .thenReturn(validExtraction());
        DraftDtos.AnalysisResponse analysis = aiDraftService.analyzeEmail(EMAIL_ID, USER_ID);
        when(emailDraftRepository.findByIdForUpdate(DRAFT_ID))
                .thenAnswer(invocation -> Optional.ofNullable(savedDraft));
        when(templateEngine.process(eq("draft"), any(Context.class))).thenReturn("<html>quote</html>");
        when(quotePdfService.render(anyString())).thenReturn("%PDF-test".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        return analysis;
    }

    private AiQuoteDtos.StructuredExtraction validExtraction() {
        return new AiQuoteDtos.StructuredExtraction(
                "Teszt Ügyfél",
                List.of(new AiQuoteDtos.WorkProposal(
                        "socket-work", "20 konnektor szerelése", true,
                        "CUSTOMER_EMAIL", "20 konnektor", new BigDecimal("20"), "db",
                        "MATERIAL_AND_LABOR", SETTLEMENT_EVIDENCE, "Az ügyfél 20 konnektort kér.",
                        List.of(new AiQuoteDtos.LineProposal(
                                "socket-labor", catalogItem.getId(),
                                new AiQuoteDtos.PlanProposal(
                                        List.of(new AiQuoteDtos.InputProposal(
                                                "count", new BigDecimal("20"), "db",
                                                "CUSTOMER_EMAIL", "20 konnektor")),
                                        List.of(new AiQuoteDtos.StepProposal(
                                                "quantity", "DIRECT", List.of("count"),
                                                "db", null, null)),
                                        "quantity", List.of()),
                                null, null, "Darabszám alapján.", List.of())),
                        List.of(), List.of())),
                List.of(), List.of());
    }

    private AiQuoteDtos.StructuredExtraction missingCountReviewExtraction() {
        AiQuoteDtos.StructuredExtraction base = validExtraction();
        AiQuoteDtos.WorkProposal originalWork = base.workItems().getFirst();
        AiQuoteDtos.LineProposal originalLine = originalWork.proposedLines().getFirst();
        String missingReason = "A darabszám nem ismert.";
        AiQuoteDtos.PlanProposal originalPlan = originalLine.calculationPlan();
        AiQuoteDtos.LineProposal line = new AiQuoteDtos.LineProposal(
                originalLine.lineRef(), originalLine.catalogItemId(),
                new AiQuoteDtos.PlanProposal(
                        List.of(new AiQuoteDtos.InputProposal(
                                "count", new BigDecimal("20"), "db", "AI_ASSUMPTION", null)),
                        originalPlan.steps(), originalPlan.outputReference(), List.of(missingReason)),
                originalLine.procurementOutputReference(), originalLine.procurementPackageCountReference(),
                originalLine.explanation(), List.of(missingReason));
        AiQuoteDtos.WorkProposal work = new AiQuoteDtos.WorkProposal(
                originalWork.workRef(), originalWork.description(), originalWork.explicitlyRequested(),
                originalWork.source(), originalWork.sourceEvidence(), originalWork.requestedQuantity(),
                originalWork.requestedUnit(), originalWork.settlementMode(), originalWork.settlementEvidence(),
                originalWork.explanation(), List.of(line),
                List.of(new AiQuoteDtos.MissingParameter("count", "db", missingReason)),
                originalWork.assumptions());
        return new AiQuoteDtos.StructuredExtraction(
                base.clientName(), List.of(work), base.unmappedRequests(), base.reviewWarnings());
    }

    private AiQuoteDtos.StructuredExtraction lineAssumptionReviewExtraction() {
        AiQuoteDtos.StructuredExtraction base = validExtraction();
        AiQuoteDtos.WorkProposal originalWork = base.workItems().getFirst();
        AiQuoteDtos.LineProposal originalLine = originalWork.proposedLines().getFirst();
        String assumption = "A kiegészítő munka szükségességét ellenőrizni kell.";
        AiQuoteDtos.PlanProposal originalPlan = originalLine.calculationPlan();
        AiQuoteDtos.LineProposal line = new AiQuoteDtos.LineProposal(
                originalLine.lineRef(), originalLine.catalogItemId(),
                new AiQuoteDtos.PlanProposal(
                        originalPlan.inputs(), originalPlan.steps(), originalPlan.outputReference(),
                        List.of("AI-javaslat, " + assumption)),
                originalLine.procurementOutputReference(), originalLine.procurementPackageCountReference(),
                originalLine.explanation(), List.of(assumption));
        AiQuoteDtos.WorkProposal work = new AiQuoteDtos.WorkProposal(
                originalWork.workRef(), originalWork.description(), originalWork.explicitlyRequested(),
                originalWork.source(), originalWork.sourceEvidence(), originalWork.requestedQuantity(),
                originalWork.requestedUnit(), originalWork.settlementMode(), originalWork.settlementEvidence(),
                originalWork.explanation(), List.of(line), originalWork.missingParameters(),
                originalWork.assumptions());
        return new AiQuoteDtos.StructuredExtraction(
                base.clientName(), List.of(work), base.unmappedRequests(), base.reviewWarnings());
    }

    private AiQuoteDtos.StructuredExtraction recommendationExtraction() {
        AiQuoteDtos.WorkProposal requestedWork = validExtraction().workItems().getFirst();
        AiQuoteDtos.LineProposal requestedLine = requestedWork.proposedLines().getFirst();
        AiQuoteDtos.WorkProposal recommendation = new AiQuoteDtos.WorkProposal(
                "extra-work", "Kábelezés ellenőrzése", false,
                "CUSTOMER_EMAIL", "20 konnektort", BigDecimal.ONE, "db",
                "MATERIAL_AND_LABOR", SETTLEMENT_EVIDENCE, "Az AI kiegészítő munkaként javasolta.",
                List.of(new AiQuoteDtos.LineProposal(
                        "extra-line", requestedLine.catalogItemId(), requestedLine.calculationPlan(),
                        null, null, "A kapcsolódó kábelezés ellenőrzése.", List.of())),
                List.of(new AiQuoteDtos.MissingParameter("length", "m", "A kábel hossza nincs megadva.")),
                List.of("A kábel hossza becsült."), List.of());
        return new AiQuoteDtos.StructuredExtraction(
                "Teszt Ügyfél", List.of(requestedWork, recommendation), List.of(), List.of());
    }

    private CompanyProfile completeAamProfile() {
        CompanyProfile profile = new CompanyProfile();
        profile.setCompanyName("Minta Kft.");
        profile.setLegalForm("Kft.");
        profile.setTaxNumber("12345676-1-12");
        profile.setCountry("Magyarország");
        profile.setPostalCode("1011");
        profile.setCity("Budapest");
        profile.setStreetName("Fő");
        profile.setStreetType("utca");
        profile.setHouseNumber("1");
        profile.setTaxRegime("AAM");
        profile.setVatRegistered(false);
        profile.setVatRate(null);
        return profile;
    }

    private void configureCrushedStoneCatalog(CatalogParameterDefault thicknessDefault) throws Exception {
        Map<String, CatalogParameterDefault> defaults = thicknessDefault == null
                ? Map.of() : Map.of("thickness", thicknessDefault);
        CatalogCalculationConfig config = new CatalogCalculationConfig(
                Set.of(CalculationOperation.VOLUME), defaults,
                Map.of("thickness", new CatalogParameterConstraint(
                        "m", true, new BigDecimal("0.05"), new BigDecimal("0.50"))),
                null, null);
        catalogItem.setName("Zúzottkő alapréteg");
        catalogItem.setUnit("m3");
        catalogItem.setItemType(CatalogItemType.MATERIAL);
        catalogItem.setNetSellingUnitPrice(new BigDecimal("5000"));
        catalogItem.setNetProcurementUnitCost(new BigDecimal("3000"));
        catalogItem.setEstimatedOwnLaborUnitCost(null);
        catalogItem.setCalculationConfigJson(objectMapper.writeValueAsString(config));
    }

    private void setCustomerDescription(String description) {
        email.setBodyText(description + " " + SETTLEMENT_EVIDENCE);
    }

    private AiQuoteDtos.StructuredExtraction crushedStoneExtraction() {
        return new AiQuoteDtos.StructuredExtraction(
                "Teszt Ügyfél",
                List.of(new AiQuoteDtos.WorkProposal(
                        "driveway", "Kocsibeálló zúzottkő alaprétege", true,
                        "CUSTOMER_EMAIL", "45 m2", new BigDecimal("45"), "m2",
                        "MATERIAL_AND_LABOR", SETTLEMENT_EVIDENCE, "A kocsibeálló területére alapréteg készül.",
                        List.of(new AiQuoteDtos.LineProposal(
                                "crushed-stone", null,
                                new AiQuoteDtos.PlanProposal(
                                        List.of(
                                                new AiQuoteDtos.InputProposal(
                                                        "area", new BigDecimal("45"), "m2",
                                                        "CUSTOMER_EMAIL", "45 m2"),
                                                new AiQuoteDtos.InputProposal(
                                                        "thickness", null, "m", "AI_ASSUMPTION", null)),
                                        List.of(new AiQuoteDtos.StepProposal(
                                                "volume", "VOLUME", List.of("area", "thickness"),
                                                "m3", null, null)),
                                        "volume", List.of()),
                                null, null, "Terület és rétegvastagság alapján.", List.of())),
                        List.of(new AiQuoteDtos.MissingParameter(
                                "thickness", "m", "A rétegvastagság hiányzik.")), List.of())),
                List.of(), List.of());
    }

    private AiQuoteDtos.StructuredExtraction crushedStoneExtractionWithCustomerThickness() {
        AiQuoteDtos.StructuredExtraction base = crushedStoneExtraction();
        AiQuoteDtos.WorkProposal originalWork = base.workItems().getFirst();
        AiQuoteDtos.LineProposal originalLine = originalWork.proposedLines().getFirst();
        AiQuoteDtos.PlanProposal originalPlan = originalLine.calculationPlan();
        List<AiQuoteDtos.InputProposal> inputs = originalPlan.inputs().stream()
                .map(input -> input.id().equals("thickness")
                        ? new AiQuoteDtos.InputProposal(
                                "thickness", new BigDecimal("20"), "cm", "CUSTOMER_EMAIL", "20 cm")
                        : input)
                .toList();
        AiQuoteDtos.LineProposal line = new AiQuoteDtos.LineProposal(
                originalLine.lineRef(), originalLine.catalogItemId(),
                new AiQuoteDtos.PlanProposal(inputs, originalPlan.steps(),
                        originalPlan.outputReference(), originalPlan.reviewReasons()),
                originalLine.procurementOutputReference(), originalLine.procurementPackageCountReference(),
                originalLine.explanation(), originalLine.assumptions());
        AiQuoteDtos.WorkProposal work = new AiQuoteDtos.WorkProposal(
                originalWork.workRef(), originalWork.description(), originalWork.explicitlyRequested(),
                originalWork.source(), originalWork.sourceEvidence(), originalWork.requestedQuantity(),
                originalWork.requestedUnit(), originalWork.settlementMode(), originalWork.settlementEvidence(),
                originalWork.explanation(), List.of(line), List.of(), originalWork.assumptions());
        return new AiQuoteDtos.StructuredExtraction(base.clientName(), List.of(work),
                base.unmappedRequests(), base.reviewWarnings());
    }

    private AiQuoteDtos.StructuredExtraction mappedCrushedStoneClarificationExtraction() {
        AiQuoteDtos.StructuredExtraction base = crushedStoneExtraction();
        AiQuoteDtos.WorkProposal originalWork = base.workItems().getFirst();
        AiQuoteDtos.LineProposal originalLine = originalWork.proposedLines().getFirst();
        AiQuoteDtos.WorkProposal work = new AiQuoteDtos.WorkProposal(
                originalWork.workRef(), originalWork.description(), originalWork.explicitlyRequested(),
                originalWork.source(), originalWork.sourceEvidence(), originalWork.requestedQuantity(),
                originalWork.requestedUnit(), originalWork.settlementMode(), originalWork.settlementEvidence(),
                originalWork.explanation(),
                List.of(new AiQuoteDtos.LineProposal(
                        originalLine.lineRef(), catalogItem.getId(), originalLine.calculationPlan(),
                        null, null, originalLine.explanation(), List.of("A rétegvastagság hiányzik."))),
                originalWork.missingParameters(), originalWork.assumptions(),
                List.of(new AiQuoteDtos.ClarificationQuestionProposal(
                        originalLine.lineRef(), "thickness",
                        "Milyen értékkel számoljunk a(z) thickness paraméternél (m)?")));
        return new AiQuoteDtos.StructuredExtraction(base.clientName(), List.of(work),
                base.unmappedRequests(), base.reviewWarnings());
    }

    private AiQuoteDtos.StructuredExtraction mappedCrushedStoneEstimateExtraction() {
        AiQuoteDtos.StructuredExtraction base = crushedStoneExtraction();
        AiQuoteDtos.WorkProposal originalWork = base.workItems().getFirst();
        AiQuoteDtos.LineProposal originalLine = originalWork.proposedLines().getFirst();
        AiQuoteDtos.PlanProposal originalPlan = originalLine.calculationPlan();
        List<AiQuoteDtos.InputProposal> inputs = originalPlan.inputs().stream()
                .map(input -> input.id().equals("thickness")
                        ? new AiQuoteDtos.InputProposal(
                                "thickness", new BigDecimal("0.15"), "m", "AI_ASSUMPTION", null)
                        : input)
                .toList();
        AiQuoteDtos.WorkProposal work = new AiQuoteDtos.WorkProposal(
                originalWork.workRef(), originalWork.description(), originalWork.explicitlyRequested(),
                originalWork.source(), originalWork.sourceEvidence(), originalWork.requestedQuantity(),
                originalWork.requestedUnit(), originalWork.settlementMode(), originalWork.settlementEvidence(),
                originalWork.explanation(),
                List.of(new AiQuoteDtos.LineProposal(
                        originalLine.lineRef(), catalogItem.getId(),
                        new AiQuoteDtos.PlanProposal(inputs, originalPlan.steps(),
                                originalPlan.outputReference(), originalPlan.reviewReasons()),
                        null, null, originalLine.explanation(), originalLine.assumptions())),
                originalWork.missingParameters(), originalWork.assumptions(),
                List.of(new AiQuoteDtos.ClarificationQuestionProposal(
                        originalLine.lineRef(), "thickness",
                        "A rétegvastagság AI-becslésének elfogadása szükséges.")));
        return new AiQuoteDtos.StructuredExtraction(base.clientName(), List.of(work),
                base.unmappedRequests(), base.reviewWarnings());
    }

    private AiQuoteDtos.StructuredExtraction mappedCrushedStoneEstimateWithMissingCustomerInputExtraction() {
        AiQuoteDtos.StructuredExtraction base = mappedCrushedStoneEstimateExtraction();
        AiQuoteDtos.WorkProposal originalWork = base.workItems().getFirst();
        AiQuoteDtos.LineProposal originalLine = originalWork.proposedLines().getFirst();
        AiQuoteDtos.PlanProposal originalPlan = originalLine.calculationPlan();
        List<AiQuoteDtos.InputProposal> inputs = new ArrayList<>(originalPlan.inputs());
        inputs.add(new AiQuoteDtos.InputProposal(
                "access_width", null, "m", "CUSTOMER_EMAIL", null));
        AiQuoteDtos.LineProposal line = new AiQuoteDtos.LineProposal(
                originalLine.lineRef(), originalLine.catalogItemId(),
                new AiQuoteDtos.PlanProposal(inputs, originalPlan.steps(),
                        originalPlan.outputReference(), originalPlan.reviewReasons()),
                originalLine.procurementOutputReference(), originalLine.procurementPackageCountReference(),
                originalLine.explanation(), originalLine.assumptions());
        List<AiQuoteDtos.MissingParameter> missingParameters =
                new ArrayList<>(originalWork.missingParameters());
        missingParameters.add(new AiQuoteDtos.MissingParameter(
                "access_width", "m", "A munkaterület szélessége hiányzik."));
        AiQuoteDtos.WorkProposal work = new AiQuoteDtos.WorkProposal(
                originalWork.workRef(), originalWork.description(), originalWork.explicitlyRequested(),
                originalWork.source(), originalWork.sourceEvidence(), originalWork.requestedQuantity(),
                originalWork.requestedUnit(), originalWork.settlementMode(), originalWork.settlementEvidence(),
                originalWork.explanation(), List.of(line), missingParameters, originalWork.assumptions(),
                originalWork.clarificationQuestions());
        return new AiQuoteDtos.StructuredExtraction(base.clientName(), List.of(work),
                base.unmappedRequests(), base.reviewWarnings());
    }

    private AiQuoteDtos.StructuredExtraction invalidOperationExtraction() {
        AiQuoteDtos.StructuredExtraction extraction = validExtraction();
        AiQuoteDtos.WorkProposal work = extraction.workItems().getFirst();
        AiQuoteDtos.LineProposal original = work.proposedLines().getFirst();
        AiQuoteDtos.LineProposal invalid = new AiQuoteDtos.LineProposal(
                original.lineRef(), original.catalogItemId(),
                new AiQuoteDtos.PlanProposal(
                        original.calculationPlan().inputs(),
                        List.of(new AiQuoteDtos.StepProposal(
                                "invalid", "EVALUATE", List.of("count"), "db", null, null)),
                        "invalid", List.of()),
                null, null, "Nem engedélyezett művelet.", List.of());
        AiQuoteDtos.WorkProposal invalidWork = new AiQuoteDtos.WorkProposal(
                work.workRef(), work.description(), work.explicitlyRequested(), work.source(),
                work.sourceEvidence(), work.requestedQuantity(), work.requestedUnit(),
                work.settlementMode(), work.settlementEvidence(), work.explanation(),
                List.of(invalid), work.missingParameters(), work.assumptions());
        return new AiQuoteDtos.StructuredExtraction(
                extraction.clientName(), List.of(invalidWork), List.of(),
                List.of("A képletet ellenőrizd."));
    }

    private AiQuoteDtos.StructuredExtraction ambiguousOutputExtraction() {
        AiQuoteDtos.StructuredExtraction extraction = validExtraction();
        AiQuoteDtos.WorkProposal work = extraction.workItems().getFirst();
        AiQuoteDtos.LineProposal original = work.proposedLines().getFirst();
        AiQuoteDtos.LineProposal invalid = new AiQuoteDtos.LineProposal(
                original.lineRef(), original.catalogItemId(),
                new AiQuoteDtos.PlanProposal(
                        List.of(
                                new AiQuoteDtos.InputProposal(
                                        "count", new BigDecimal("20"), "db",
                                        "CUSTOMER_EMAIL", "20 konnektor"),
                                new AiQuoteDtos.InputProposal(
                                        "additionalCount", null, "db", "AI_ASSUMPTION", null)),
                        List.of(),
                        "missing-output",
                        List.of()),
                null, null, "Darabszám alapján.", List.of());
        AiQuoteDtos.WorkProposal invalidWork = new AiQuoteDtos.WorkProposal(
                work.workRef(), work.description(), work.explicitlyRequested(), work.source(),
                work.sourceEvidence(), work.requestedQuantity(), work.requestedUnit(),
                work.settlementMode(), work.settlementEvidence(), work.explanation(),
                List.of(invalid), work.missingParameters(), work.assumptions());
        return new AiQuoteDtos.StructuredExtraction(
                extraction.clientName(), List.of(invalidWork), List.of(), List.of());
    }

    private AiQuoteDtos.StructuredExtraction twoUnmappedSameNameWorks() {
        return new AiQuoteDtos.StructuredExtraction(
                "Teszt Ügyfél",
                List.of(
                        unmappedWork("same-name-a", new BigDecimal("20")),
                        unmappedWork("same-name-b", new BigDecimal("35"))),
                List.of(), List.of());
    }

    private AiQuoteDtos.StructuredExtraction twoUnmappedLinesForOneWork() {
        AiQuoteDtos.WorkProposal base = unmappedWork("multi-line", new BigDecimal("20"));
        return new AiQuoteDtos.StructuredExtraction(
                "Teszt Ügyfél",
                List.of(new AiQuoteDtos.WorkProposal(
                        base.workRef(), base.description(), base.explicitlyRequested(), base.source(),
                        base.sourceEvidence(), base.requestedQuantity(), base.requestedUnit(),
                        base.settlementMode(), base.settlementEvidence(), base.explanation(),
                        List.of(
                                new AiQuoteDtos.LineProposal(
                                        "multi-line-wall", null, null, null, null,
                                        "Fal festése", List.of()),
                                new AiQuoteDtos.LineProposal(
                                        "multi-line-ceiling", null, null, null, null,
                                        "Mennyezet festése", List.of())),
                        base.missingParameters(), base.assumptions())),
                List.of(), List.of());
    }

    private AiQuoteDtos.WorkProposal unmappedWork(String ref, BigDecimal quantity) {
        return new AiQuoteDtos.WorkProposal(
                ref, "Festés", true, "CUSTOMER_EMAIL", quantity + " m2 festése.",
                quantity, "m2", "MATERIAL_AND_LABOR", SETTLEMENT_EVIDENCE, "Festési munkafázis.",
                List.of(new AiQuoteDtos.LineProposal(
                        ref + "-line", null, null, null, null,
                        "Nincs még katalógushoz rendelve.", List.of())),
                List.of(), List.of());
    }
}
