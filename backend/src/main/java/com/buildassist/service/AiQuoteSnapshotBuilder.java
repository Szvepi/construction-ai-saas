package com.buildassist.service;

import com.buildassist.calculation.*;
import com.buildassist.dto.AiQuoteDtos;
import com.buildassist.model.CatalogItem;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

@Component
public final class AiQuoteSnapshotBuilder {

    private static final Logger log = LoggerFactory.getLogger(AiQuoteSnapshotBuilder.class);
    private static final int MAX_WORK_ITEMS = 100;
    private static final int MAX_LINES_PER_WORK = 32;
    private static final int MAX_WARNINGS = 50;
    private static final int MAX_TEXT_LENGTH = 2_000;
    private static final String UNSUPPORTED_CLARIFICATION_UNIT_WARNING =
            "Egy pontosító kérdés nem hozható létre, mert a számítási bemenet "
                    + "mértékegysége nem támogatott. Ellenőrizd a katalógus kalkulációs beállításait.";
    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z][A-Za-z0-9._:-]{0,79}");
    private static final Map<Integer, List<String>> HUNGARIAN_NUMBER_WORDS = Map.ofEntries(
            Map.entry(0, List.of("nulla")),
            Map.entry(1, List.of("egy")),
            Map.entry(2, List.of("két", "kettő", "ketto")),
            Map.entry(3, List.of("három", "harom")),
            Map.entry(4, List.of("négy", "negy")),
            Map.entry(5, List.of("öt", "ot")),
            Map.entry(6, List.of("hat")),
            Map.entry(7, List.of("hét", "het")),
            Map.entry(8, List.of("nyolc")),
            Map.entry(9, List.of("kilenc")),
            Map.entry(10, List.of("tíz", "tiz")),
            Map.entry(11, List.of("tizenegy")),
            Map.entry(12, List.of("tizenkettő", "tizenkét", "tizenkettő")),
            Map.entry(20, List.of("húsz", "husz")));

    private final DeterministicQuantityCalculator quantityCalculator;
    private final CalculationPlanValidator planValidator = new CalculationPlanValidator();
    private final CostCalculationService costCalculationService;
    private final CatalogCalculationConfigValidator configValidator;
    private final ObjectMapper objectMapper;
    private final QuoteIdGenerator idGenerator;

    @Autowired
    public AiQuoteSnapshotBuilder(ObjectMapper objectMapper) {
        this(new DeterministicQuantityCalculator(), new CostCalculationService(),
                new CatalogCalculationConfigValidator(), objectMapper, new QuoteIdGenerator());
    }

    AiQuoteSnapshotBuilder(
            DeterministicQuantityCalculator quantityCalculator,
            CostCalculationService costCalculationService,
            CatalogCalculationConfigValidator configValidator,
            ObjectMapper objectMapper,
            QuoteIdGenerator idGenerator) {
        this.quantityCalculator = Objects.requireNonNull(quantityCalculator, "quantityCalculator");
        this.costCalculationService = Objects.requireNonNull(costCalculationService, "costCalculationService");
        this.configValidator = Objects.requireNonNull(configValidator, "configValidator");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator");
    }

    public BuildResult build(
            AiQuoteDtos.StructuredExtraction extraction,
            List<CatalogItem> tenantCatalog,
            String emailBody,
            String additionalNotes) {
        Objects.requireNonNull(extraction, "extraction");
        List<CatalogItem> safeCatalog = tenantCatalog == null ? List.of() : List.copyOf(tenantCatalog);
        Map<Long, CatalogItem> catalogById = new HashMap<>();
        Map<Long, CatalogCalculationConfig> configById = new HashMap<>();
        for (CatalogItem item : safeCatalog) {
            if (item == null || item.getId() == null) {
                throw new IllegalStateException("A saját katalógus egyik tétele nem rendelkezik mentett azonosítóval.");
            }
            catalogById.put(item.getId(), item);
            configById.put(item.getId(), readConfig(item));
        }

        if (extraction.workItems().size() + extraction.unmappedRequests().size() > MAX_WORK_ITEMS) {
            throw new IllegalArgumentException("Az AI-elemzés túllépte a feldolgozható munkatételek számát.");
        }

        List<String> warnings = new ArrayList<>(
                boundedStrings(extraction.reviewWarnings(), MAX_WARNINGS));
        List<WorkBuild> workBuilds = new ArrayList<>();
        Set<String> workRefs = new HashSet<>();
        Set<String> lineRefs = new HashSet<>();

        for (AiQuoteDtos.WorkProposal proposal : extraction.workItems()) {
            requireSafeId(proposal.workRef(), "work_ref");
            if (!workRefs.add(proposal.workRef())) {
                throw new IllegalArgumentException("Az AI-elemzés ismétlődő munkaazonosítót tartalmaz.");
            }
            if (proposal.proposedLines().size() > MAX_LINES_PER_WORK) {
                throw new IllegalArgumentException("Egy munkához túl sok ajánlati sort javasolt az AI-elemzés.");
            }
            WorkBuild work = createWork(proposal, emailBody, additionalNotes, warnings);
            workBuilds.add(work);
            boolean aiRecommendation = work.aiRecommendation;
            Map<String, LineBuild> mappedLineBuilds = new LinkedHashMap<>();
            for (AiQuoteDtos.LineProposal lineProposal : proposal.proposedLines()) {
                requireSafeId(lineProposal.lineRef(), "line_ref");
                if (!lineRefs.add(lineProposal.lineRef())) {
                    throw new IllegalArgumentException("Az AI-elemzés ismétlődő ajánlatisor-azonosítót tartalmaz.");
                }
                work.proposedLineCount++;
                if (aiRecommendation) {
                    continue;
                }
                if (lineProposal.catalogItemId() == null
                        || !catalogById.containsKey(lineProposal.catalogItemId())) {
                    work.unmappedLineCount++;
                    work.unmappedLines.add(new DraftQuoteSnapshot.UnmappedLineSnapshot(
                            new com.buildassist.calculation.QuoteIdGenerator().newLineItemId(),
                            safeText(lineProposal.explanation()),
                            lineProposal.catalogItemId() == null
                                    ? "Az AI nem javasolt katalógustételt."
                                    : "A javasolt katalógustétel nem érhető el ehhez a vállalkozáshoz.",
                            boundedStrings(lineProposal.assumptions(), 16),
                            retainUnmappedPlan(lineProposal.calculationPlan(), emailBody, additionalNotes)));
                    if (lineProposal.catalogItemId() != null) {
                        warnings.add("Egy javasolt katalógustétel nem érhető el ehhez a vállalkozáshoz; "
                                + "az ügyféligény nem lett beárazva.");
                    }
                    continue;
                }
                CatalogItem catalogItem = catalogById.get(lineProposal.catalogItemId());
                if (!hasSupportedUnit(catalogItem.getUnit())) {
                    work.unmappedLineCount++;
                    work.unmappedLines.add(new DraftQuoteSnapshot.UnmappedLineSnapshot(
                            new com.buildassist.calculation.QuoteIdGenerator().newLineItemId(),
                            safeText(lineProposal.explanation()),
                            "A javasolt katalógustétel mértékegysége jelenleg nem használható a mennyiségi "
                                    + "számításhoz. Ellenőrizd vagy módosítsd a katalógustétel mértékegységét.",
                            boundedStrings(lineProposal.assumptions(), 16),
                            retainUnmappedPlan(lineProposal.calculationPlan(), emailBody, additionalNotes)));
                    warnings.add("Egy katalógustétel nem kapott árat, mert a mértékegysége nem támogatott.");
                    continue;
                }
                work.mappedLineCount++;
                if (!work.multipleCatalogItems) {
                    if (work.suggestedCatalogItemId == null) {
                        work.suggestedCatalogItemId = lineProposal.catalogItemId();
                    } else if (!work.suggestedCatalogItemId.equals(lineProposal.catalogItemId())) {
                        work.suggestedCatalogItemId = null;
                        work.multipleCatalogItems = true;
                    }
                }
                CatalogCalculationConfig config = configById.get(lineProposal.catalogItemId());
                LineBuild line = buildLine(
                        work, lineProposal, catalogItem, config, proposal.missingParameters(),
                        emailBody, additionalNotes);
                mappedLineBuilds.put(lineProposal.lineRef(), line);
            }
            if (!aiRecommendation) {
                addClarificationQuestions(proposal, work, mappedLineBuilds, warnings);
            }
        }

        for (AiQuoteDtos.UnmappedRequest proposal : extraction.unmappedRequests()) {
            requireSafeId(proposal.workRef(), "unmapped work_ref");
            if (!workRefs.add(proposal.workRef())) {
                throw new IllegalArgumentException("Az AI-elemzés nem hozzárendelhető kéréshez használta fel egy munka azonosítóját.");
            }
            SourceResolution source = resolveSource(
                    proposal.source(), proposal.sourceEvidence(), emailBody, additionalNotes);
            String request = requireDescription(proposal.request());
            workBuilds.add(new WorkBuild(
                    idGenerator.newWorkId(),
                    request,
                    source.source(),
                    null,
                    null,
                    SettlementMode.UNSPECIFIED,
                    null,
                    source.evidence(),
                    safeText(proposal.reason()),
                    false,
                    false,
                    List.of(),
                    List.of(),
                    List.of()));
        }

        return calculateAndBuild(workBuilds, warnings);
    }

    private void addClarificationQuestions(
            AiQuoteDtos.WorkProposal proposal,
            WorkBuild work,
            Map<String, LineBuild> mappedLines,
            List<String> warnings) {
        Map<String, AiQuoteDtos.ClarificationQuestionProposal> proposedByTarget = new LinkedHashMap<>();
        Set<String> addedTargets = new HashSet<>();
        for (AiQuoteDtos.ClarificationQuestionProposal question : proposal.clarificationQuestions()) {
            if (question == null || question.lineRef() == null || question.parameterId() == null
                    || !SAFE_ID.matcher(question.parameterId()).matches()) {
                log.warn("Ignored AI clarification proposal with invalid identifiers.");
                continue;
            }
            LineBuild line = mappedLines.get(question.lineRef());
            if (line == null || line.snapshot().calculationPlan() == null) {
                log.warn("Ignored AI clarification proposal that does not reference a mapped quote line.");
                continue;
            }
            CalculationInput input = line.snapshot().calculationPlan().inputs().stream()
                    .filter(candidate -> question.parameterId().equals(candidate.id()))
                    .findFirst().orElse(null);
            if (input == null || input.value() != null) {
                log.warn("Ignored AI clarification proposal that does not reference a missing calculation input.");
                continue;
            }
            String target = clarificationTarget(input.id(), input.unit());
            if (!hasSupportedUnit(input.unit())) {
                warnings.add(UNSUPPORTED_CLARIFICATION_UNIT_WARNING);
                addedTargets.add(target);
                continue;
            }
            String text = safeText(question.question());
            if (text == null) {
                log.warn("Ignored AI clarification proposal without question text.");
                continue;
            }
            if (containsTechnicalParameterId(text, input.id())) {
                text = CalculationParameterLabels.clarificationQuestion(input.id(), input.unit());
            }
            proposedByTarget.putIfAbsent(target, new AiQuoteDtos.ClarificationQuestionProposal(
                    question.lineRef(), question.parameterId(), text));
        }

        for (Map.Entry<String, AiQuoteDtos.ClarificationQuestionProposal> entry : proposedByTarget.entrySet()) {
            AiQuoteDtos.ClarificationQuestionProposal question = entry.getValue();
            LineBuild line = mappedLines.get(question.lineRef());
            CalculationInput input = inputFor(line, question.parameterId());
            addClarification(work, line, input, question.question());
            addedTargets.add(entry.getKey());
        }

        for (Map.Entry<String, LineBuild> entry : mappedLines.entrySet()) {
            LineBuild line = entry.getValue();
            if (line.snapshot().calculationPlan() == null) {
                continue;
            }
            for (CalculationInput input : line.snapshot().calculationPlan().inputs()) {
                boolean configuredRequired = line.snapshot().catalogItem().calculationConfig() != null
                        && line.snapshot().catalogItem().calculationConfig().parameterConstraints()
                        .containsKey(input.id())
                        && line.snapshot().catalogItem().calculationConfig().parameterConstraints()
                        .get(input.id()).required();
                boolean missingRequired = input.value() == null
                        && (configuredRequired || input.source() == InputSource.AI_ASSUMPTION
                        || proposal.missingParameters().stream().filter(Objects::nonNull)
                        .anyMatch(missing -> Objects.equals(input.id(), missing.id())));
                if (!missingRequired) {
                    continue;
                }
                String target = clarificationTarget(input.id(), input.unit());
                if (addedTargets.contains(target)) {
                    continue;
                }
                if (!hasSupportedUnit(input.unit())) {
                    warnings.add(UNSUPPORTED_CLARIFICATION_UNIT_WARNING);
                    addedTargets.add(target);
                    continue;
                }
                String reason = proposal.missingParameters().stream()
                        .filter(Objects::nonNull)
                        .filter(missing -> input.id().equals(missing.id()))
                        .map(AiQuoteDtos.MissingParameter::reason)
                        .filter(Objects::nonNull)
                        .map(this::safeText)
                        .filter(Objects::nonNull)
                        .findFirst().orElse(null);
                String fallbackQuestion = reason == null
                        ? CalculationParameterLabels.clarificationQuestion(input.id(), input.unit())
                        : "Kérlek pontosítsd: " + reason;
                addClarification(work, line, input, fallbackQuestion);
                addedTargets.add(target);
            }
        }
    }

    private CalculationInput inputFor(LineBuild line, String parameterId) {
        return line.snapshot().calculationPlan().inputs().stream()
                .filter(input -> parameterId.equals(input.id()))
                .findFirst().orElseThrow();
    }

    private void addClarification(
            WorkBuild work, LineBuild line, CalculationInput input, String question) {
        work.clarificationQuestions.add(new DraftQuoteSnapshot.ClarificationSnapshot(
                "clarification-" + UUID.randomUUID(),
                line.snapshot().lineItemId(),
                input.id(),
                input.unit(),
                safeText(question),
                DraftQuoteSnapshot.ClarificationStatus.OPEN));
    }

    private String clarificationTarget(String parameterId, String unit) {
        String normalizedUnit;
        try {
            normalizedUnit = QuantityUnit.fromCode(unit).name();
        } catch (IllegalArgumentException exception) {
            normalizedUnit = unit == null ? "" : unit.trim().toLowerCase(Locale.ROOT);
        }
        return parameterId + "|" + normalizedUnit;
    }

    private boolean containsTechnicalParameterId(String text, String parameterId) {
        String normalizedText = text.replaceAll("[^A-Za-z0-9]", "").toLowerCase(Locale.ROOT);
        String normalizedId = parameterId.replaceAll("[^A-Za-z0-9]", "").toLowerCase(Locale.ROOT);
        return !normalizedId.isEmpty() && normalizedText.contains(normalizedId);
    }

    private BuildResult calculateAndBuild(List<WorkBuild> workBuilds, List<String> warnings) {
        List<WorkItem> domainWorks = new ArrayList<>();
        List<MaterialRequirement> materialRequirements = new ArrayList<>();
        List<LaborRequirement> laborRequirements = new ArrayList<>();
        List<OtherCost> otherCosts = new ArrayList<>();
        List<QuoteLineItem> quoteLines = new ArrayList<>();
        List<DraftQuoteSnapshot.QuoteWorkSnapshot> workSnapshots = new ArrayList<>();
        List<DraftQuoteSnapshot.QuoteLineSnapshot> lineSnapshots = new ArrayList<>();

        for (WorkBuild work : workBuilds) {
            WorkRecognitionStatus status = recognitionStatus(work);
            workSnapshots.add(new DraftQuoteSnapshot.QuoteWorkSnapshot(
                    work.workId,
                    work.description,
                    work.source,
                    work.requestedQuantity,
                    work.requestedUnit,
                    work.settlementMode,
                    status,
                    work.suggestedCatalogItemId,
                    work.sourceEvidence,
                    work.explanation,
                    work.explicitlyRequested,
                    work.assumptions,
                    work.missingParameters,
                    work.unmappedLines,
                    work.clarificationQuestions));
            if (work.aiRecommendation) {
                continue;
            }
            if (work.settlementMode != SettlementMode.UNSPECIFIED) {
                domainWorks.add(new WorkItem(
                        work.workId, work.description, work.requestedQuantity, work.settlementMode));
            }
            for (LineBuild line : work.lineBuilds) {
                lineSnapshots.add(line.snapshot());
                if (!hasCalculatedQuantity(line.calculation().status())) {
                    continue;
                }
                materialRequirements.addAll(line.materialRequirements());
                laborRequirements.addAll(line.laborRequirements());
                otherCosts.addAll(line.otherCosts());
                if (line.customerQuoteLine() != null) {
                    quoteLines.add(line.customerQuoteLine());
                }
            }
        }

        CostCalculationResult pricing = costCalculationService.calculate(new CostCalculationRequest(
                domainWorks, materialRequirements, laborRequirements, otherCosts, quoteLines));
        Map<String, NetMoney> lineTotals = pricing.netLineTotals();
        List<DraftQuoteSnapshot.QuoteLineSnapshot> pricedLineSnapshots = lineSnapshots.stream()
                .map(line -> {
                    if (!hasCalculatedQuantity(line.calculationResult().status())) {
                        return line;
                    }
                    if (!line.chargeable()) {
                        return copyWithTotal(line, BigDecimal.ZERO);
                    }
                    NetMoney total = lineTotals.get(line.lineItemId());
                    return copyWithTotal(line, total == null ? null : total.huf());
                })
                .toList();

        DraftQuoteSnapshot snapshot = new DraftQuoteSnapshot(
                DraftQuoteSnapshot.CURRENT_SCHEMA_VERSION, null, workSnapshots, pricedLineSnapshots);
        CalculationStatus status = overallStatus(snapshot, pricing);
        List<String> unmapped = workSnapshots.stream()
                .filter(work -> !isAiRecommendation(work))
                .filter(work -> work.recognitionStatus() == WorkRecognitionStatus.UNMAPPED
                        || work.recognitionStatus() == WorkRecognitionStatus.PARTIALLY_MAPPED)
                .map(DraftQuoteSnapshot.QuoteWorkSnapshot::originalRequest)
                .toList();
        boolean completeEstimate = !snapshot.lineItems().isEmpty()
                && snapshot.lineItems().stream().anyMatch(DraftQuoteSnapshot.QuoteLineSnapshot::chargeable)
                && snapshot.workItems().stream()
                .filter(work -> !isAiRecommendation(work))
                .allMatch(work -> work.recognitionStatus() == WorkRecognitionStatus.MAPPED)
                && snapshot.lineItems().stream()
                .allMatch(line -> hasCalculatedQuantity(line.calculationResult().status()))
                && snapshot.lineItems().stream().filter(DraftQuoteSnapshot.QuoteLineSnapshot::chargeable)
                .allMatch(line -> line.netLineTotal() != null
                        && hasCalculatedQuantity(line.calculationResult().status()));
        BigDecimal netQuotePrice = (status == CalculationStatus.VALID || completeEstimate)
                && pricing.netQuotePrice() != null
                ? pricing.netQuotePrice().huf() : null;
        return new BuildResult(snapshot, boundedStrings(warnings, MAX_WARNINGS), unmapped,
                status, netQuotePrice, pricing);
    }

    private LineBuild buildLine(
            WorkBuild work,
            AiQuoteDtos.LineProposal proposal,
            CatalogItem catalogItem,
            CatalogCalculationConfig config,
            List<AiQuoteDtos.MissingParameter> workMissingParameters,
            String emailBody,
            String additionalNotes) {
        String lineItemId = idGenerator.newLineItemId();
        List<ChargeComponent> components = components(catalogItem.getItemType());
        List<String> assumptions = boundedStrings(proposal.assumptions(), 32);
        List<String> reviewReasons = new ArrayList<>();
        reviewReasons.addAll(work.reviewReasons);
        if (catalogItem.getItemType() == CatalogItemType.LABOR
                && dependsOnMultipleCoats(proposal.calculationPlan())) {
            reviewReasons.add("A munkadíj rétegszámmal szorzott mennyiségét ellenőrizd a sorban.");
        }
        boolean chargeable = work.settlementMode != SettlementMode.UNSPECIFIED
                && components.stream().noneMatch(component ->
                component == ChargeComponent.MATERIAL
                        && work.settlementMode != SettlementMode.MATERIAL_AND_LABOR);
        if (catalogItem.getItemType() == CatalogItemType.COMBINED
                && work.settlementMode != SettlementMode.MATERIAL_AND_LABOR) {
            chargeable = false;
            reviewReasons.add("A kombinált katalógustétel anyag- és munkadíja nem választható szét.");
        }
        if (catalogItem.getItemType() == CatalogItemType.COMBINED
                && config.materialAllowancePercent() != null
                && config.materialAllowancePercent().signum() > 0) {
            reviewReasons.add("A kombinált tétel anyagráhagyása nem számlázható külön a munkadíjtól.");
        }

        PlanPreparation prepared = preparePlan(
                proposal.calculationPlan(), config,
                referencedWorkMissingParameters(proposal,
                        workMissingParameters, catalogItem.getItemType() == CatalogItemType.MATERIAL),
                emailBody, additionalNotes, reviewReasons);
        CalculationPlan plan = prepared.plan();
        CalculationResult calculation = prepared.result();
        if (calculation == null) {
            try {
                plan = requestedAreaMaterialFallback(work, catalogItem, config, plan);
                if (catalogItem.getItemType() == CatalogItemType.MATERIAL
                        && work.settlementMode == SettlementMode.MATERIAL_AND_LABOR
                        && config.materialAllowancePercent() != null
                        && config.materialAllowancePercent().signum() > 0) {
                    plan = appendMaterialAllowance(plan, config, catalogItem.getUnit());
                }
                calculation = quantityCalculator.calculate(plan);
            } catch (IllegalArgumentException exception) {
                calculation = invalidResult(
                        "INVALID_ALLOWANCE_PLAN",
                        "A katalógusban konfigurált anyagráhagyás nem építhető be a kalkulációba.",
                        proposal.lineRef());
            }
        }

        if (work.settlementMode == SettlementMode.UNSPECIFIED) {
            calculation = new CalculationResult(CalculationStatus.NEEDS_REVIEW, null,
                    List.of(new CalculationIssue(
                            "SETTLEMENT_MODE_REQUIRED",
                            "Az elszámolási mód kiválasztása szükséges a mennyiség és az ár meghatározásához.",
                            proposal.lineRef())), List.of());
        }

        if (hasCalculatedQuantity(calculation.status())) {
            try {
                QuantityUnit catalogUnit = QuantityUnit.fromCode(catalogItem.getUnit());
                Quantity required = calculation.quantity().convertTo(catalogUnit);
                calculation = new CalculationResult(
                        calculation.status(), required, calculation.issues(), calculation.trace());
            } catch (IllegalArgumentException exception) {
                calculation = invalidResult("CATALOG_UNIT_MISMATCH",
                        "A számított mennyiség mértékegysége nem kompatibilis a katalógustétellel.",
                        proposal.lineRef());
            }
        }

        Quantity requiredQuantity = hasCalculatedQuantity(calculation.status())
                ? calculation.quantity() : null;
        Quantity allowanceQuantity = requiredQuantity;
        Quantity procurementQuantity = null;
        Quantity packageCount = null;
        List<DraftQuoteSnapshot.RequirementSnapshot> requirementSnapshots = new ArrayList<>();
        List<MaterialRequirement> materials = new ArrayList<>();
        List<LaborRequirement> labor = new ArrayList<>();
        List<OtherCost> other = new ArrayList<>();
        QuoteLineItem customerQuoteLine = null;
        Quantity customerChargeQuantity = null;
        BigDecimal lineTotal = null;

        if (hasCalculatedQuantity(calculation.status())) {
            try {
                if (components.contains(ChargeComponent.MATERIAL)
                        && work.settlementMode == SettlementMode.MATERIAL_AND_LABOR) {
                    allowanceQuantity = materialAllowanceFromTrace(requiredQuantity, calculation, config);
                }
                if (components.contains(ChargeComponent.MATERIAL)) {
                    if (work.settlementMode == SettlementMode.CUSTOMER_SUPPLIED_MATERIAL) {
                        procurementQuantity = zero(requiredQuantity.unit());
                    } else if (proposal.procurementOutputReference() != null) {
                        CalculationResult procurementResult = calculateOutput(plan, proposal.procurementOutputReference());
                        if (!hasCalculatedQuantity(procurementResult.status())) {
                            calculation = procurementResult;
                            throw new CalculationFailure("A beszerzési mennyiség nem számítható ki.");
                        }
                        procurementQuantity = procurementResult.quantity().convertTo(requiredQuantity.unit());
                    } else {
                        procurementQuantity = allowanceQuantity;
                    }
                    if (work.settlementMode != SettlementMode.CUSTOMER_SUPPLIED_MATERIAL
                            && procurementQuantity.value().compareTo(allowanceQuantity.value()) < 0) {
                        calculation = invalidResult("PROCUREMENT_BELOW_REQUIRED",
                                "A beszerzési mennyiség kisebb a ráhagyással növelt anyagszükségletnél.",
                                proposal.procurementOutputReference());
                        throw new CalculationFailure("A beszerzési mennyiség kisebb a szükségesnél.");
                    }
                    if (proposal.procurementPackageCountReference() != null) {
                        CalculationResult packageResult =
                                calculateOutput(plan, proposal.procurementPackageCountReference());
                        if (!hasCalculatedQuantity(packageResult.status())
                                || packageResult.quantity().unit() != QuantityUnit.EACH
                                || packageResult.quantity().value().stripTrailingZeros().scale() > 0) {
                            calculation = invalidResult("INVALID_PACKAGE_COUNT",
                                    "A beszerzési kiszerelések darabszáma érvénytelen.",
                                    proposal.procurementPackageCountReference());
                            throw new CalculationFailure("A beszerzési kiszerelések darabszáma érvénytelen.");
                        }
                        packageCount = packageResult.quantity();
                    }
                }

                if (hasCalculatedQuantity(calculation.status())) {
                    for (ChargeComponent component : components) {
                        String requirementId = requirementId(lineItemId, component);
                        Quantity chargedQuantity = chargeable
                                ? (component == ChargeComponent.MATERIAL ? allowanceQuantity : requiredQuantity)
                                : zero(requiredQuantity.unit());
                        switch (component) {
                            case MATERIAL -> {
                                Quantity procurement = Objects.requireNonNull(procurementQuantity);
                                requirementSnapshots.add(new DraftQuoteSnapshot.RequirementSnapshot(
                                        requirementId, component, requiredQuantity, allowanceQuantity,
                                        procurement, chargedQuantity,
                                        catalogItem.getNetProcurementUnitCost(), null));
                                materials.add(new MaterialRequirement(
                                        requirementId, work.workId, requiredQuantity, allowanceQuantity,
                                        procurement, chargedQuantity,
                                        catalogItem.getNetProcurementUnitCost() == null ? null
                                                : NetMoney.of(catalogItem.getNetProcurementUnitCost())));
                                customerChargeQuantity = chargedQuantity;
                            }
                            case LABOR -> {
                                requirementSnapshots.add(new DraftQuoteSnapshot.RequirementSnapshot(
                                        requirementId, component, requiredQuantity, null, chargedQuantity,
                                        catalogItem.getEstimatedOwnLaborUnitCost(), null));
                                labor.add(new LaborRequirement(
                                        requirementId, work.workId, chargedQuantity,
                                        catalogItem.getEstimatedOwnLaborUnitCost() == null ? null
                                                : NetMoney.of(catalogItem.getEstimatedOwnLaborUnitCost())));
                                customerChargeQuantity = requiredQuantity;
                            }
                            case OTHER -> {
                                requirementSnapshots.add(new DraftQuoteSnapshot.RequirementSnapshot(
                                        requirementId, component, requiredQuantity, null, requiredQuantity,
                                        null, null));
                                other.add(new OtherCost(requirementId, work.workId, null));
                                customerChargeQuantity = requiredQuantity;
                            }
                        }
                    }
                    if (chargeable) {
                        customerQuoteLine = new QuoteLineItem(
                                lineItemId,
                                work.workId,
                                work.settlementMode,
                                requirementSnapshots.stream()
                                        .map(DraftQuoteSnapshot.RequirementSnapshot::requirementId)
                                        .toList(),
                                Objects.requireNonNull(customerChargeQuantity),
                                NetMoney.of(catalogItem.getNetSellingUnitPrice()));
                    } else {
                        lineTotal = BigDecimal.ZERO;
                    }
                }
            } catch (CalculationFailure | IllegalArgumentException exception) {
                if (hasCalculatedQuantity(calculation.status())) {
                    calculation = invalidResult("INVALID_REQUIREMENT",
                            "Az ajánlati követelmény vagy mennyiségi kapcsolat érvénytelen: "
                                    + safeMessage(exception),
                            proposal.lineRef());
                }
                requirementSnapshots.clear();
                materials.clear();
                labor.clear();
                other.clear();
                customerQuoteLine = null;
                requiredQuantity = null;
                allowanceQuantity = null;
                procurementQuantity = null;
                packageCount = null;
                customerChargeQuantity = null;
                lineTotal = null;
            }
        }

        if (!hasCalculatedQuantity(calculation.status())) {
            requirementSnapshots.clear();
            for (ChargeComponent component : components) {
                requirementSnapshots.add(new DraftQuoteSnapshot.RequirementSnapshot(
                        requirementId(lineItemId, component), component,
                        null, null, null, null,
                        component == ChargeComponent.MATERIAL ? catalogItem.getNetProcurementUnitCost()
                                : component == ChargeComponent.LABOR
                                ? catalogItem.getEstimatedOwnLaborUnitCost() : null,
                        null));
            }
            requiredQuantity = null;
            allowanceQuantity = null;
            procurementQuantity = null;
            packageCount = null;
            customerChargeQuantity = null;
            lineTotal = null;
        }

        DraftQuoteSnapshot.CatalogItemSnapshot catalogSnapshot = new DraftQuoteSnapshot.CatalogItemSnapshot(
                catalogItem.getName(), catalogItem.getUnit(), catalogItem.getItemType(),
                catalogItem.getNetSellingUnitPrice(), catalogItem.getNetProcurementUnitCost(),
                catalogItem.getEstimatedOwnLaborUnitCost(), config);
        DraftQuoteSnapshot.QuoteLineSnapshot snapshot = new DraftQuoteSnapshot.QuoteLineSnapshot(
                lineItemId,
                work.workId,
                catalogItem.getId(),
                catalogSnapshot,
                work.settlementMode,
                requirementSnapshots,
                plan,
                calculation,
                requiredQuantity,
                procurementQuantity,
                customerChargeQuantity,
                null,
                false,
                null,
                lineExplanation(proposal, plan),
                lineTotal,
                chargeable,
                packageCount,
                assumptions,
                proposal.procurementOutputReference(),
                proposal.procurementPackageCountReference());
        LineBuild lineBuild = new LineBuild(snapshot, calculation, materials, labor, other, customerQuoteLine);
        work.lineBuilds.add(lineBuild);
        return lineBuild;
    }

    private List<AiQuoteDtos.MissingParameter> referencedWorkMissingParameters(
            AiQuoteDtos.LineProposal proposal,
            List<AiQuoteDtos.MissingParameter> workMissingParameters,
            boolean materialLine) {
        if (proposal == null || proposal.calculationPlan() == null) {
            return List.of();
        }
        Set<String> referencedInputs = new HashSet<>();
        AiQuoteDtos.PlanProposal plan = proposal.calculationPlan();
        if (plan.outputReference() != null) {
            referencedInputs.add(plan.outputReference());
        }
        for (AiQuoteDtos.StepProposal step : plan.steps()) {
            if (step != null && step.operands() != null) {
                referencedInputs.addAll(step.operands());
            }
        }
        if (proposal.procurementOutputReference() != null) {
            referencedInputs.add(proposal.procurementOutputReference());
        }
        if (proposal.procurementPackageCountReference() != null) {
            referencedInputs.add(proposal.procurementPackageCountReference());
        }
        return workMissingParameters.stream()
                .filter(Objects::nonNull)
                .filter(missing -> missing.id() != null
                        && (referencedInputs.contains(missing.id())
                        || materialLine && isLayerParameter(missing.id())))
                .toList();
    }

    private CalculationPlan requestedAreaMaterialFallback(
            WorkBuild work,
            CatalogItem catalogItem,
            CatalogCalculationConfig config,
            CalculationPlan plan) {
        if (plan == null || !plan.steps().isEmpty()
                || plan.outputReference() == null || !plan.outputReference().isBlank()
                || catalogItem.getItemType() != CatalogItemType.MATERIAL
                || work.requestedQuantity == null
                || work.requestedQuantity.unit() != QuantityUnit.SQUARE_METER
                || !work.source.isProvidedText()
                || !calculationAllowed(config, CalculationOperation.DIVIDE)) {
            return plan;
        }
        try {
            if (QuantityUnit.fromCode(catalogItem.getUnit()) != QuantityUnit.LITER) {
                return plan;
            }
        } catch (IllegalArgumentException exception) {
            return plan;
        }

        CatalogParameterDefault configuredCoverage = config.defaultParameters().get("coverage");
        CalculationInput coverage = plan.inputs().stream()
                .filter(input -> "coverage".equals(input.id()))
                .findFirst().orElse(null);
        if (configuredCoverage == null || configuredCoverage.value() == null
                || configuredCoverage.value().signum() <= 0
                || !QuantityUnit.SQUARE_METER_PER_LITER.code().equals(configuredCoverage.unit())
                || coverage == null || coverage.value() == null || !coverage.approved()
                || coverage.source() != configuredCoverage.source()
                || coverage.value().compareTo(configuredCoverage.value()) != 0
                || !Objects.equals(coverage.unit(), configuredCoverage.unit())) {
            return plan;
        }

        List<CalculationInput> layerInputs = plan.inputs().stream()
                .filter(input -> isLayerParameter(input.id()))
                .toList();
        if (layerInputs.size() > 1) {
            return plan;
        }
        CalculationInput layers = layerInputs.isEmpty() ? null : layerInputs.getFirst();
        if (layers != null) {
            if (layers.value() == null || layers.value().signum() <= 0
                    || !calculationAllowed(config, CalculationOperation.MULTIPLY)) {
                return plan;
            }
            try {
                if (QuantityUnit.fromCode(layers.unit()) != QuantityUnit.EACH) {
                    return plan;
                }
            } catch (IllegalArgumentException exception) {
                return plan;
            }
        }

        String areaInputId = "miraCustomerArea";
        String coatedAreaStepId = "miraCoatedArea";
        String materialStepId = "miraRequiredMaterial";
        Set<String> existingIds = new HashSet<>();
        plan.inputs().forEach(input -> existingIds.add(input.id()));
        plan.steps().forEach(step -> existingIds.add(step.id()));
        if (existingIds.contains(areaInputId) || existingIds.contains(coatedAreaStepId)
                || existingIds.contains(materialStepId)) {
            return plan;
        }

        List<CalculationInput> inputs = new ArrayList<>(plan.inputs());
        inputs.add(new CalculationInput(
                areaInputId, work.requestedQuantity.value(), "m2", work.source, true,
                safeText(work.sourceEvidence)));
        List<CalculationStep> steps = new ArrayList<>();
        String areaReference = areaInputId;
        if (layers != null) {
            steps.add(new CalculationStep(
                    coatedAreaStepId, CalculationOperation.MULTIPLY,
                    List.of(areaInputId, layers.id()), "m2", null, null));
            areaReference = coatedAreaStepId;
        }
        steps.add(new CalculationStep(
                materialStepId, CalculationOperation.DIVIDE,
                List.of(areaReference, coverage.id()), "l", null, null));
        return new CalculationPlan(inputs, steps, materialStepId, plan.reviewReasons());
    }

    private boolean calculationAllowed(CatalogCalculationConfig config, CalculationOperation operation) {
        return config.allowedCalculations().isEmpty() || config.allowedCalculations().contains(operation);
    }

    private boolean isLayerParameter(String id) {
        if (id == null) {
            return false;
        }
        String normalized = normalizeHungarian(id);
        return (normalized.contains("layer") || normalized.contains("coat") || normalized.contains("reteg"))
                && !normalized.contains("thickness") && !normalized.contains("vastagsag");
    }

    private PlanPreparation preparePlan(
            AiQuoteDtos.PlanProposal proposal,
            CatalogCalculationConfig config,
            List<AiQuoteDtos.MissingParameter> workMissingParameters,
            String emailBody,
            String additionalNotes,
            List<String> externalReviewReasons) {
        if (proposal == null) {
            return new PlanPreparation(null,
                    invalidResult("PLAN_REQUIRED", "A katalógustételhez nem érkezett számítási terv.", null));
        }

        List<CalculationInput> inputs = new ArrayList<>();
        Set<String> inputIds = new HashSet<>();
        List<String> reviewReasons = new ArrayList<>(boundedStrings(proposal.reviewReasons(), 32));
        reviewReasons.addAll(externalReviewReasons);
        boolean invalidClaim = false;

        for (AiQuoteDtos.InputProposal input : proposal.inputs()) {
            if (input == null) {
                invalidClaim = true;
                continue;
            }
            String inputUnit = canonicalizeSupportedUnit(input.unit());
            if (input.id() != null) {
                inputIds.add(input.id());
            }
            InputSource claimedSource = parseSource(input.source());
            if (claimedSource == null) {
                invalidClaim = true;
                inputs.add(new CalculationInput(input.id(), null, inputUnit,
                        InputSource.AI_ASSUMPTION, false, null));
                reviewReasons.add("A bemenet eredetét az AI nem adta meg érvényesen.");
                continue;
            }
            CatalogParameterDefault configuredDefault = config.defaultParameters().get(input.id());
            if (claimedSource == InputSource.CATALOG_DEFAULT
                    || claimedSource == InputSource.CONTRACTOR_PROFILE
                    || (claimedSource == InputSource.AI_ASSUMPTION && configuredDefault != null)
                    || (input.value() == null && configuredDefault != null)) {
                if (configuredDefault == null) {
                    inputs.add(new CalculationInput(
                            input.id(), null, configuredUnit(config, input.id(), inputUnit),
                            InputSource.AI_ASSUMPTION, false, null));
                    reviewReasons.add("A kért kivitelezői alapérték nincs konfigurálva: " + input.id() + ".");
                } else {
                    if (input.value() != null && input.value().compareTo(configuredDefault.value()) != 0) {
                        reviewReasons.add("Az AI által javasolt értéktől eltérő, ténylegesen konfigurált alapérték "
                                + "került alkalmazásra: " + input.id() + ".");
                    }
                    inputs.add(new CalculationInput(input.id(), configuredDefault.value(),
                            configuredDefault.unit(), configuredDefault.source(), true, null));
                }
                continue;
            }
            if (claimedSource == InputSource.USER_OVERRIDE) {
                invalidClaim = true;
                inputs.add(new CalculationInput(input.id(), null, inputUnit,
                        InputSource.AI_ASSUMPTION, false, null));
                reviewReasons.add("Az AI nem jogosult felhasználói felülírást állítani.");
                continue;
            }
            if (claimedSource != null && claimedSource.isProvidedText()) {
                if (input.value() != null && !verifiedNumericEvidence(
                        claimedSource, input.evidence(), input.value(), inputUnit,
                        emailBody, additionalNotes)) {
                    inputs.add(new CalculationInput(input.id(), null, inputUnit,
                            InputSource.AI_ASSUMPTION, false, null));
                    continue;
                }
                inputs.add(new CalculationInput(input.id(), input.value(), inputUnit,
                        claimedSource, true, safeText(input.evidence())));
                continue;
            }
            if (claimedSource == InputSource.AI_ASSUMPTION) {
                inputs.add(new CalculationInput(input.id(), input.value(), inputUnit,
                        InputSource.AI_ASSUMPTION, false, null));
                continue;
            }
            if (claimedSource == InputSource.AI_INFERENCE) {
                if (supportsStandardInference(input, proposal.inputs(), emailBody, additionalNotes)) {
                    inputs.add(new CalculationInput(
                            input.id(), input.value(), inputUnit, InputSource.AI_INFERENCE,
                            true, StandardCalculationInference.CUSTOMER_VALUE_MATCH));
                } else {
                    inputs.add(new CalculationInput(
                            input.id(), input.value(), inputUnit, InputSource.AI_ASSUMPTION, false, null));
                }
                continue;
            }
            invalidClaim = true;
            inputs.add(new CalculationInput(input.id(), null, inputUnit,
                    InputSource.AI_ASSUMPTION, false, null));
        }

        for (Map.Entry<String, CatalogParameterDefault> entry : config.defaultParameters().entrySet()) {
            if (inputIds.add(entry.getKey())) {
                CatalogParameterDefault value = entry.getValue();
                inputs.add(new CalculationInput(
                        entry.getKey(), value.value(), value.unit(), value.source(), true, null));
            }
        }
        for (Map.Entry<String, CatalogParameterConstraint> entry : config.parameterConstraints().entrySet()) {
            CatalogParameterConstraint constraint = entry.getValue();
            if (constraint.required() && !config.defaultParameters().containsKey(entry.getKey())
                    && inputIds.add(entry.getKey())) {
                inputs.add(new CalculationInput(entry.getKey(), null, constraint.unit(),
                        InputSource.AI_ASSUMPTION, false, null));
            }
        }
        for (AiQuoteDtos.MissingParameter missing : workMissingParameters) {
            if (missing == null || missing.id() == null || !SAFE_ID.matcher(missing.id()).matches()) {
                reviewReasons.add("A munkához tartozó hiányzó paraméter azonosítója érvénytelen.");
                continue;
            }
            if (config.defaultParameters().containsKey(missing.id())) {
                continue;
            }
            CalculationInput suppliedInput = inputs.stream()
                    .filter(input -> missing.id().equals(input.id()))
                    .findFirst().orElse(null);
            if (suppliedInput != null && suppliedInput.value() != null) {
                continue;
            }
            if (inputIds.add(missing.id())) {
                inputs.add(new CalculationInput(missing.id(), null,
                        configuredUnit(config, missing.id(),
                                canonicalizeSupportedUnit(missing.unit())),
                        InputSource.AI_ASSUMPTION, false, null));
            }
            if (missing.reason() != null && !missing.reason().isBlank()) {
                reviewReasons.add("Hiányzó paraméter: " + safeText(missing.reason()));
            }
        }

        List<CalculationStep> steps = new ArrayList<>();
        Set<CalculationOperation> allowed = config.allowedCalculations().isEmpty()
                ? Set.of(CalculationOperation.values()) : config.allowedCalculations();
        boolean invalidOperation = false;
        for (AiQuoteDtos.StepProposal step : proposal.steps()) {
            if (step == null) {
                invalidOperation = true;
                continue;
            }
            CalculationOperation operation = parseOperation(step.operation());
            if (operation == null || !allowed.contains(operation)) {
                invalidOperation = true;
                reviewReasons.add("Nem engedélyezett vagy ismeretlen AI-művelet: "
                        + Objects.toString(step.operation(), "(hiányzó)") + ".");
            }
            RoundingMode roundingMode = parseRoundingMode(step.roundingMode());
            if (step.roundingMode() != null && roundingMode == null) {
                invalidOperation = true;
                reviewReasons.add("A kerekítési mód nem támogatott.");
            }
            if (operation == CalculationOperation.ROUND) {
                QuantityRoundingPolicy policy = config.roundingPolicy();
                if (policy == null || !Objects.equals(step.scale(), policy.scale())
                        || roundingMode != policy.mode()) {
                    invalidOperation = true;
                    reviewReasons.add("A ROUND művelet nem egyezik a katalógus kerekítési beállításával.");
                }
            }
            steps.add(new CalculationStep(
                    step.id(), operation, step.operands(),
                    canonicalizeSupportedUnit(step.outputUnit()), step.scale(), roundingMode));
        }

        List<String> incompatibleParameterUnits = validateParameterValues(inputs, config, reviewReasons);
        CalculationPlan plan = planValidator.normalizeUnambiguousOutputReference(
                new CalculationPlan(inputs, steps, proposal.outputReference(),
                        boundedStrings(reviewReasons, 32)));
        if (!incompatibleParameterUnits.isEmpty()) {
            return new PlanPreparation(plan, invalidResult(
                    "INCOMPATIBLE_PARAMETER_UNIT",
                    String.join(" ", incompatibleParameterUnits), proposal.outputReference()));
        }
        if (invalidClaim || invalidOperation) {
            return new PlanPreparation(plan, invalidResult(
                    invalidClaim ? "UNVERIFIED_PROVENANCE" : "OPERATION_NOT_ALLOWED",
                    String.join(" ", reviewReasons), proposal.outputReference()));
        }
        return new PlanPreparation(plan, null);
    }

    private boolean supportsStandardInference(
            AiQuoteDtos.InputProposal inferred,
            List<AiQuoteDtos.InputProposal> proposedInputs,
            String emailBody,
            String additionalNotes) {
        if (inferred == null || inferred.value() == null) {
            return false;
        }
        String context = normalizeHungarian(Objects.toString(emailBody, "") + " "
                + Objects.toString(additionalNotes, ""));
        if (List.of("ferde", "boltiv", "galeria", "dupla belmagassag",
                        "tetoter", "nyitott ter", "kupola", "lepcsohaz", "szinteltolas")
                .stream().anyMatch(context::contains)) {
            return false;
        }
        Quantity inferredValue;
        try {
            inferredValue = new Quantity(inferred.value(), QuantityUnit.fromCode(inferred.unit()));
        } catch (IllegalArgumentException exception) {
            return false;
        }
        return proposedInputs.stream()
                .filter(Objects::nonNull)
                .filter(input -> {
                    InputSource source = parseSource(input.source());
                    return source != null && source.isProvidedText();
                })
                .filter(input -> input.value() != null && verifiedNumericEvidence(
                        parseSource(input.source()), input.evidence(), input.value(), input.unit(),
                        emailBody, additionalNotes))
                .anyMatch(input -> {
                    try {
                        Quantity customerValue = new Quantity(
                                input.value(), QuantityUnit.fromCode(input.unit()))
                                .convertTo(inferredValue.unit());
                        return customerValue.value().compareTo(inferredValue.value()) == 0;
                    } catch (IllegalArgumentException exception) {
                        return false;
                    }
                });
    }

    private String lineExplanation(AiQuoteDtos.LineProposal proposal, CalculationPlan plan) {
        return safeText(proposal.explanation());
    }

    private boolean dependsOnMultipleCoats(AiQuoteDtos.PlanProposal plan) {
        if (plan == null) {
            return false;
        }
        Map<String, Set<String>> sourceInputs = new HashMap<>();
        Set<String> layerInputIds = new HashSet<>();
        for (AiQuoteDtos.InputProposal input : plan.inputs()) {
            if (input == null || input.id() == null) {
                continue;
            }
            sourceInputs.put(input.id(), Set.of(input.id()));
            String name = normalizeHungarian(input.id());
            if ((name.contains("layer") || name.contains("coat") || name.contains("reteg"))
                    && input.value() != null && input.value().compareTo(BigDecimal.ONE) > 0) {
                layerInputIds.add(input.id());
            }
        }
        for (AiQuoteDtos.StepProposal step : plan.steps()) {
            if (step == null || step.id() == null || step.operands() == null) {
                continue;
            }
            Set<String> dependencies = new HashSet<>();
            for (String operand : step.operands()) {
                dependencies.addAll(sourceInputs.getOrDefault(operand, Set.of()));
            }
            sourceInputs.put(step.id(), Set.copyOf(dependencies));
        }
        Set<String> outputInputs = sourceInputs.getOrDefault(plan.outputReference(), Set.of());
        return layerInputIds.stream().anyMatch(outputInputs::contains);
    }

    private List<String> validateParameterValues(
            List<CalculationInput> inputs,
            CatalogCalculationConfig config,
            List<String> reviewReasons) {
        List<String> incompatibleUnits = new ArrayList<>();
        for (CalculationInput input : inputs) {
            CatalogParameterConstraint constraint = config.parameterConstraints().get(input.id());
            if (constraint == null || input.value() == null || input.unit() == null) {
                continue;
            }
            try {
                Quantity value = new Quantity(input.value(), QuantityUnit.fromCode(input.unit()))
                        .convertTo(QuantityUnit.fromCode(constraint.unit()));
                if (constraint.minimum() != null && value.value().compareTo(constraint.minimum()) < 0
                        || constraint.maximum() != null && value.value().compareTo(constraint.maximum()) > 0) {
                    reviewReasons.add("A bemenet kívül esik a katalógusban megadott tartományon: "
                            + input.id() + ".");
                }
            } catch (IllegalArgumentException exception) {
                String reason = CalculationParameterLabels.incompatibleUnitMessage(
                        input.id(), input.unit(), constraint.unit());
                reviewReasons.add(reason);
                incompatibleUnits.add(reason);
            }
        }
        return List.copyOf(incompatibleUnits);
    }

    private CalculationPlan appendMaterialAllowance(
            CalculationPlan plan, CatalogCalculationConfig config, String outputUnit) {
        String inputId = "miraMaterialAllowancePercent";
        String stepId = "miraMaterialAllowance";
        boolean collision = plan.inputs().stream().anyMatch(input -> inputId.equals(input.id()))
                || plan.steps().stream().anyMatch(step -> inputId.equals(step.id()) || stepId.equals(step.id()));
        if (collision) {
            throw new IllegalArgumentException("Az AI számítási terve fenntartott azonosítót használ.");
        }
        List<CalculationInput> inputs = new ArrayList<>(plan.inputs());
        inputs.add(new CalculationInput(
                inputId, config.materialAllowancePercent(), "%", InputSource.CATALOG_DEFAULT, true));
        List<CalculationStep> steps = new ArrayList<>(plan.steps());
        steps.add(new CalculationStep(
                stepId, CalculationOperation.PERCENT_ADJUSTMENT,
                List.of(plan.outputReference(), inputId), outputUnit, null, null));
        return new CalculationPlan(inputs, steps, plan.outputReference(), plan.reviewReasons());
    }

    private Quantity materialAllowanceFromTrace(
            Quantity required, CalculationResult calculation, CatalogCalculationConfig config) {
        BigDecimal allowance = config.materialAllowancePercent();
        if (allowance == null || allowance.signum() == 0) {
            return required;
        }
        return calculation.trace().stream()
                .filter(entry -> entry.stepId().equals("miraMaterialAllowance"))
                .map(CalculationTraceEntry::result)
                .findFirst()
                .orElseThrow(() -> new CalculationFailure(
                        "A beállított anyagráhagyás hiányzik a számítási adatokból."))
                .convertTo(required.unit());
    }

    private CalculationResult calculateOutput(CalculationPlan plan, String outputReference) {
        return quantityCalculator.calculate(new CalculationPlan(
                plan.inputs(), plan.steps(), outputReference, plan.reviewReasons()));
    }

    private CatalogCalculationConfig readConfig(CatalogItem item) {
        String json = item.getCalculationConfigJson();
        if (json == null || json.isBlank()) {
            return CatalogCalculationConfig.empty();
        }
        try {
            CatalogCalculationConfig config = objectMapper.readValue(json, CatalogCalculationConfig.class);
            List<String> errors = configValidator.validate(config);
            if (!errors.isEmpty()) {
                throw new IllegalStateException("Stored catalog calculation configuration is invalid: "
                        + String.join(" ", errors));
            }
            return config;
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Stored catalog calculation configuration is invalid.", exception);
        }
    }

    private WorkBuild createWork(
            AiQuoteDtos.WorkProposal proposal,
            String emailBody,
            String additionalNotes,
            List<String> warnings) {
        String description = requireDescription(proposal.description());
        SourceResolution source = resolveSource(
                proposal.source(), proposal.sourceEvidence(), emailBody, additionalNotes);
        List<String> workReviewReasons = new ArrayList<>();

        boolean explicitlyRequested = Boolean.TRUE.equals(proposal.explicitlyRequested());
        if (!explicitlyRequested) {
            workReviewReasons.add("Az AI ezt a munkát következtetésként javasolta, nem közvetlen ügyfélkérésként.");
        }
        if (source.source() == InputSource.AI_ASSUMPTION) {
            workReviewReasons.add("A munka ügyfélszövegbeli eredete nem hitelesített.");
        }

        Quantity requestedQuantity = null;
        String requestedUnit = explicitlyRequested
                ? canonicalizeSupportedUnit(safeText(proposal.requestedUnit())) : null;
        if (explicitlyRequested && proposal.requestedQuantity() != null) {
            try {
                if (requestedUnit == null) {
                    throw new IllegalArgumentException("A kért mennyiség egysége hiányzik.");
                }
                Quantity candidate = new Quantity(
                        proposal.requestedQuantity(), QuantityUnit.fromCode(requestedUnit));
                if (candidate.value().signum() < 0) {
                    throw new IllegalArgumentException("A kért mennyiség nem lehet negatív.");
                }
                if (source.source().isProvidedText()
                        && verifiedNumericEvidence(source.source(), source.evidence(), candidate.value(),
                        requestedUnit, emailBody, additionalNotes)) {
                    requestedQuantity = candidate;
                } else if (source.source() != InputSource.AI_ASSUMPTION) {
                    requestedQuantity = null;
                } else {
                    requestedQuantity = null;
                }
            } catch (IllegalArgumentException exception) {
                requestedQuantity = null;
            }
        }

        SettlementResolution settlement = resolveSettlement(
                proposal.settlementMode(), proposal.settlementEvidence(), emailBody, additionalNotes);
        if (settlement.issue() != null) {
            workReviewReasons.add(settlement.issue());
            warnings.add(settlement.issue());
        }
        List<String> assumptions = explicitlyRequested ? boundedStrings(proposal.assumptions(), 32) : List.of();
        List<String> missing = explicitlyRequested ? proposal.missingParameters().stream()
                .filter(Objects::nonNull)
                .map(this::formatMissingParameter)
                .filter(Objects::nonNull)
                .toList() : List.of();
        return new WorkBuild(idGenerator.newWorkId(), description, source.source(), requestedQuantity,
                requestedUnit, settlement.mode(), null,
                source.evidence(), safeText(proposal.explanation()), explicitlyRequested,
                !explicitlyRequested,
                assumptions, missing, workReviewReasons);
    }

    private CalculationPlan retainUnmappedPlan(
            AiQuoteDtos.PlanProposal proposal, String emailBody, String additionalNotes) {
        if (proposal == null) {
            return null;
        }
        List<CalculationInput> inputs = new ArrayList<>();
        List<String> reviewReasons = new ArrayList<>(boundedStrings(proposal.reviewReasons(), 32));
        for (AiQuoteDtos.InputProposal input : proposal.inputs()) {
            if (input == null || input.id() == null || !SAFE_ID.matcher(input.id()).matches()
                    || input.unit() == null || input.unit().isBlank()) {
                return null;
            }
            String inputUnit = canonicalizeSupportedUnit(input.unit());
            InputSource source = parseSource(input.source());
            if (source != null && source.isProvidedText()) {
                String evidenceSource = source.isCustomerDescription() ? emailBody : additionalNotes;
                if (input.value() == null || safeText(input.evidence()) == null
                        || !containsEvidence(evidenceSource, input.evidence())
                        || !verifiedNumericEvidence(source, input.evidence(), input.value(), inputUnit,
                        emailBody, additionalNotes)) {
                    inputs.add(new CalculationInput(
                            input.id(), null, inputUnit, InputSource.AI_ASSUMPTION, false, null));
                    reviewReasons.add("A hozzárendeléshez szükséges ügyféladat nem igazolható.");
                } else {
                    inputs.add(new CalculationInput(
                            input.id(), input.value(), inputUnit, source, true, safeText(input.evidence())));
                }
            } else if (source == InputSource.AI_ASSUMPTION) {
                inputs.add(new CalculationInput(input.id(), input.value(), inputUnit,
                        InputSource.AI_ASSUMPTION, false, null));
            } else {
                inputs.add(new CalculationInput(input.id(), null, inputUnit,
                        InputSource.AI_ASSUMPTION, false, null));
                reviewReasons.add("A katalógus- vagy kivitelezői értéket a szerver konfigurációja határozza meg.");
            }
        }
        List<CalculationStep> steps = new ArrayList<>();
        for (AiQuoteDtos.StepProposal step : proposal.steps()) {
            if (step == null || step.id() == null || !SAFE_ID.matcher(step.id()).matches()
                    || step.operands() == null || step.operands().isEmpty()) {
                return null;
            }
            CalculationOperation operation = parseOperation(step.operation());
            RoundingMode roundingMode = parseRoundingMode(step.roundingMode());
            if (operation == null || (step.roundingMode() != null && roundingMode == null)) {
                return null;
            }
            steps.add(new CalculationStep(
                    step.id(), operation, step.operands(),
                    canonicalizeSupportedUnit(step.outputUnit()), step.scale(), roundingMode));
        }
        CalculationPlan plan = planValidator.normalizeUnambiguousOutputReference(
                new CalculationPlan(inputs, steps, proposal.outputReference(), reviewReasons));
        return planValidator.validate(plan).isEmpty() ? plan : null;
    }

    private SourceResolution resolveSource(
            String claimedSource, String evidence, String emailBody, String additionalNotes) {
        InputSource source = parseSource(claimedSource);
        if (source != null && source.isProvidedText()) {
            String quoted = safeText(evidence);
            String sourceText = source.isCustomerDescription() ? emailBody : additionalNotes;
            if (containsEvidence(sourceText, quoted)) {
                return new SourceResolution(source, quoted, null);
            }
            return new SourceResolution(InputSource.AI_ASSUMPTION, null,
                    "Nem találtam meg a hivatkozott részt a munkaleírásban vagy a kivitelezői megjegyzésben. "
                            + "Ellenőrizd, hogy ez a munka valóban része-e az ajánlatnak.");
        }
        if (source == InputSource.AI_ASSUMPTION) {
            return new SourceResolution(source, null, null);
        }
        return new SourceResolution(InputSource.AI_ASSUMPTION, null,
                "Az AI nem állíthat katalógus, kivitelezői vagy felhasználói forrásból származó adatot.");
    }

    private SettlementResolution resolveSettlement(
            String modeValue, String evidence, String emailBody, String additionalNotes) {
        if (modeValue == null || modeValue.isBlank()) {
            return new SettlementResolution(SettlementMode.UNSPECIFIED, null);
        }
        try {
            SettlementMode mode = SettlementMode.valueOf(modeValue.trim().toUpperCase(Locale.ROOT));
            String quoted = safeText(evidence);
            if (mode == SettlementMode.UNSPECIFIED) {
                return new SettlementResolution(mode, quoted == null ? null
                        : "Az elszámolási mód AI-javaslatát nem támasztja alá ellenőrizhető szövegrész.");
            }
            if (containsEvidence(emailBody, quoted) || containsEvidence(additionalNotes, quoted)) {
                String supportedText = normalizeHungarian(quoted);
                if (supportsSettlementMode(mode, supportedText)) {
                    return new SettlementResolution(mode, null);
                }
            }
            return new SettlementResolution(SettlementMode.UNSPECIFIED,
                    "Az elszámolási mód AI-javaslatát nem támasztja alá pontosan idézett, ellenőrizhető szövegrész.");
        } catch (IllegalArgumentException exception) {
            return new SettlementResolution(SettlementMode.UNSPECIFIED,
                    "Az AI által megadott elszámolási mód érvénytelen.");
        }
    }

    private boolean supportsSettlementMode(SettlementMode mode, String evidence) {
        return switch (mode) {
            case UNSPECIFIED -> false;
            case MATERIAL_AND_LABOR -> containsAny(evidence,
                    "anyag es munkadij", "anyaggal es munkadijjal", "anyag es munkadij egyutt",
                    "anyagkoltseggel egyutt", "az anyag benne van", "anyag is benne van",
                    "material and labor", "materials and labor", "including material", "material included");
            case LABOR_ONLY -> containsAny(evidence,
                    "csak munkadij", "kizarolag munkadij", "anyag nelkul", "anyag nem resze",
                    "munkadij anyag nelkul", "labor only", "labour only", "without materials");
            case CUSTOMER_SUPPLIED_MATERIAL -> containsAny(evidence,
                    "az anyagot en biztositom", "anyagot en biztositom", "az anyagot mi biztositjuk",
                    "megrendelo biztositja az anyagot", "ugyfel biztositja az anyagot",
                    "customer supplies the material", "customer supplied material",
                    "materials supplied by customer");
        };
    }

    private boolean containsAny(String text, String... phrases) {
        return text != null && Arrays.stream(phrases).anyMatch(text::contains);
    }

    private boolean verifiedNumericEvidence(
            InputSource source,
            String evidence,
            BigDecimal value,
            String unit,
            String emailBody,
            String additionalNotes) {
        String quote = safeText(evidence);
        if (quote == null) {
            return false;
        }
        String sourceText = source == null ? null
                : source.isCustomerDescription() ? emailBody
                : source.isContractorNote() ? additionalNotes : null;
        return containsEvidence(sourceText, quote)
                && containsNumber(quote, value) && containsUnit(quote, unit);
    }

    private boolean containsEvidence(String sourceText, String evidence) {
        if (sourceText == null || evidence == null || evidence.isBlank()) {
            return false;
        }
        return normalizeEvidenceText(sourceText).contains(normalizeEvidenceText(evidence));
    }

    private String normalizeEvidenceText(String text) {
        return text.replace('\u00a0', ' ')
                .replace('\u202f', ' ')
                .replaceAll("\\s+", " ")
                .strip();
    }

    private boolean containsUnit(String evidence, String unitCode) {
        QuantityUnit unit;
        try {
            unit = QuantityUnit.fromCode(unitCode);
        } catch (IllegalArgumentException exception) {
            return false;
        }
        String expression = switch (unit) {
            case MILLIMETER -> "(?:(?<=\\d)mm|(?<![\\p{L}\\p{N}])mm)(?![\\p{L}\\p{N}])";
            case CENTIMETER -> "(?:(?<=\\d)cm|(?<![\\p{L}\\p{N}])cm)(?![\\p{L}\\p{N}])";
            case METER ->
                    "(?:(?<=\\d)m(?![²23³])|(?<![\\p{L}\\p{N}])(?:m(?![²23³])|fm|folyóméter|folyometer|méter|meter))(?![\\p{L}\\p{N}])";
            case SQUARE_METER ->
                    "(?:(?<=\\d)(?:m2|m²|nm)|(?<![\\p{L}\\p{N}])(?:m2|m²|nm|négyzetméter(?:es)?|negyzetmeter(?:es)?))(?![\\p{L}\\p{N}])";
            case CUBIC_METER ->
                    "(?:(?<=\\d)(?:m3|m³)|(?<![\\p{L}\\p{N}])(?:m3|m³|köbméter|kobmeter))(?![\\p{L}\\p{N}])";
            case LITER -> "(?:(?<=\\d)l|(?<![\\p{L}\\p{N}])(?:l|liter|litre))(?![\\p{L}\\p{N}])";
            case SQUARE_METER_PER_LITER -> "(?:(?<=\\d)m(?:2|²)/l|(?<![\\p{L}\\p{N}])m(?:2|²)/l)(?![\\p{L}\\p{N}])";
            case EACH -> null;
            case PERCENT -> "(?:%|százalék|szazalek)";
            case SCALAR -> null;
            case KILOGRAM -> "(?:(?<=\\d)kg|(?<![\\p{L}\\p{N}])kg)(?![\\p{L}\\p{N}])";
            case HOUR -> "(?:(?<=\\d)h|(?<![\\p{L}\\p{N}])(?:h|óra|ora))(?![\\p{L}\\p{N}])";
        };
        return expression == null || Pattern.compile(expression, Pattern.CASE_INSENSITIVE)
                .matcher(evidence).find();
    }

    private boolean containsNumber(String text, BigDecimal value) {
        BigDecimal normalized = value.stripTrailingZeros();
        String numeric = normalized.toPlainString();
        for (String variant : List.of(numeric, numeric.replace('.', ','))) {
            String pattern = "(?<![\\p{L}\\p{N}])" + Pattern.quote(variant) + "(?![\\p{L}\\p{N}])";
            if (Pattern.compile(pattern, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher(text).find()) {
                return true;
            }
        }
        if (normalized.scale() <= 0 && normalized.intValue() >= 0) {
            for (String word : HUNGARIAN_NUMBER_WORDS.getOrDefault(normalized.intValue(), List.of())) {
                String normalizedText = normalizeHungarian(text);
                if (Pattern.compile("(^|[^\\p{L}])" + Pattern.quote(normalizeHungarian(word))
                        + "([^\\p{L}]|$)").matcher(normalizedText).find()) {
                    return true;
                }
            }
        }
        return false;
    }

    private String normalizeHungarian(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT);
    }

    private String configuredUnit(CatalogCalculationConfig config, String id, String proposedUnit) {
        CatalogParameterConstraint constraint = config.parameterConstraints().get(id);
        return constraint == null ? canonicalizeSupportedUnit(safeText(proposedUnit)) : constraint.unit();
    }

    private String canonicalizeSupportedUnit(String unit) {
        try {
            return QuantityUnit.fromCode(unit).code();
        } catch (IllegalArgumentException exception) {
            return unit;
        }
    }

    private List<ChargeComponent> components(CatalogItemType type) {
        return switch (type) {
            case MATERIAL -> List.of(ChargeComponent.MATERIAL);
            case LABOR -> List.of(ChargeComponent.LABOR);
            case COMBINED -> List.of(ChargeComponent.MATERIAL, ChargeComponent.LABOR);
            case OTHER -> List.of(ChargeComponent.OTHER);
        };
    }

    private WorkRecognitionStatus recognitionStatus(WorkBuild work) {
        if (!work.reviewReasons.isEmpty()) {
            return WorkRecognitionStatus.NEEDS_REVIEW;
        }
        if (work.proposedLineCount == 0 || work.mappedLineCount == 0) {
            return WorkRecognitionStatus.UNMAPPED;
        }
        if (work.unmappedLineCount > 0) {
            return WorkRecognitionStatus.PARTIALLY_MAPPED;
        }
        return WorkRecognitionStatus.MAPPED;
    }

    private boolean isAiRecommendation(DraftQuoteSnapshot.QuoteWorkSnapshot work) {
        return !work.explicitlyRequested()
                && work.recognitionStatus() == WorkRecognitionStatus.NEEDS_REVIEW;
    }

    private CalculationStatus overallStatus(
            DraftQuoteSnapshot snapshot, CostCalculationResult pricing) {
        if (snapshot.lineItems().stream().anyMatch(line ->
                line.calculationResult().status() == CalculationStatus.INVALID)) {
            return CalculationStatus.INVALID;
        }
        if (snapshot.lineItems().stream().anyMatch(line ->
                line.calculationResult().status() == CalculationStatus.NEEDS_INPUT)) {
            return CalculationStatus.NEEDS_INPUT;
        }
        if (snapshot.lineItems().stream().anyMatch(line ->
                line.calculationResult().status() == CalculationStatus.NEEDS_REVIEW
                        || line.calculationResult().status() == CalculationStatus.ESTIMATE)
                || snapshot.workItems().stream().anyMatch(work ->
                !isAiRecommendation(work)
                        && work.recognitionStatus() != WorkRecognitionStatus.MAPPED)) {
            return CalculationStatus.NEEDS_REVIEW;
        }
        if (pricing.pricingStatus() == PricingStatus.INVALID) {
            return CalculationStatus.INVALID;
        }
        if (pricing.pricingStatus() == PricingStatus.NEEDS_INPUT
                || pricing.netQuotePrice() == null
                || snapshot.lineItems().stream().noneMatch(DraftQuoteSnapshot.QuoteLineSnapshot::chargeable)) {
            return CalculationStatus.NEEDS_INPUT;
        }
        if (snapshot.lineItems().stream().filter(DraftQuoteSnapshot.QuoteLineSnapshot::chargeable)
                .anyMatch(line -> line.netLineTotal() == null)) {
            return CalculationStatus.NEEDS_INPUT;
        }
        return CalculationStatus.VALID;
    }

    private DraftQuoteSnapshot.QuoteLineSnapshot copyWithTotal(
            DraftQuoteSnapshot.QuoteLineSnapshot line, BigDecimal total) {
        return new DraftQuoteSnapshot.QuoteLineSnapshot(
                line.lineItemId(), line.workId(), line.catalogItemId(), line.catalogItem(),
                line.settlementMode(), line.requirements(), line.calculationPlan(), line.calculationResult(),
                line.requiredQuantity(), line.procurementQuantity(), line.customerChargeQuantity(),
                line.userOverrideQuantity(), line.assumptionsApproved(), line.approvedFingerprint(),
                line.explanation(), total, line.chargeable(), line.procurementPackageCount(),
                line.assumptions(), line.procurementOutputReference(),
                line.procurementPackageCountReference());
    }

    private CalculationResult invalidResult(String code, String message, String reference) {
        return new CalculationResult(CalculationStatus.INVALID, null,
                List.of(new CalculationIssue(code, message, reference)), List.of());
    }

    private String requirementId(String lineItemId, ChargeComponent component) {
        return lineItemId + "-" + component.name().toLowerCase(Locale.ROOT);
    }

    private Quantity zero(QuantityUnit unit) {
        return new Quantity(BigDecimal.ZERO, unit);
    }

    private InputSource parseSource(String source) {
        if (source == null || source.isBlank()) {
            return null;
        }
        try {
            return InputSource.valueOf(source.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private CalculationOperation parseOperation(String operation) {
        if (operation == null || operation.isBlank()) {
            return null;
        }
        try {
            return CalculationOperation.valueOf(operation.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private RoundingMode parseRoundingMode(String mode) {
        if (mode == null || mode.isBlank()) {
            return null;
        }
        try {
            return RoundingMode.valueOf(mode.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private String formatMissingParameter(AiQuoteDtos.MissingParameter missing) {
        if (missing.id() == null || missing.id().isBlank()) {
            return null;
        }
        String label = missing.id() + (missing.unit() == null ? "" : " (" + missing.unit() + ")");
        return missing.reason() == null || missing.reason().isBlank()
                ? label : label + ": " + safeText(missing.reason());
    }

    private List<String> boundedStrings(List<String> values, int limit) {
        if (values == null) {
            return List.of();
        }
        return values.stream()
                .filter(value -> value != null && !value.isBlank())
                .map(this::safeText)
                .filter(Objects::nonNull)
                .distinct()
                .limit(limit)
                .toList();
    }

    private String requireDescription(String value) {
        String result = safeText(value);
        if (result == null) {
            throw new IllegalArgumentException("Minden felismert munkához meg kell adni a leírást.");
        }
        return result;
    }

    private String safeText(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim();
        return normalized.length() > MAX_TEXT_LENGTH
                ? normalized.substring(0, MAX_TEXT_LENGTH) : normalized;
    }

    private void requireSafeId(String value, String name) {
        if (value == null || !SAFE_ID.matcher(value).matches()) {
            throw new IllegalArgumentException("Az AI-elemzés érvénytelen azonosítót tartalmaz: " + name + ".");
        }
    }

    private String safeMessage(RuntimeException exception) {
        return exception.getMessage() == null ? "A kalkuláció érvénytelen." : exception.getMessage();
    }

    private boolean hasCalculatedQuantity(CalculationStatus status) {
        return status == CalculationStatus.VALID || status == CalculationStatus.ESTIMATE;
    }

    private boolean hasSupportedUnit(String unit) {
        try {
            QuantityUnit.fromCode(unit);
            return true;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    public record BuildResult(
            DraftQuoteSnapshot snapshot,
            List<String> reviewWarnings,
            List<String> unmappedRequests,
            CalculationStatus calculationStatus,
            BigDecimal netQuotePrice,
            CostCalculationResult costResult) {
        public BuildResult {
            reviewWarnings = List.copyOf(reviewWarnings);
            unmappedRequests = List.copyOf(unmappedRequests);
        }
    }

    private record PlanPreparation(CalculationPlan plan, CalculationResult result) {
    }

    private record SourceResolution(InputSource source, String evidence, String issue) {
    }

    private record SettlementResolution(SettlementMode mode, String issue) {
    }

    private record LineBuild(
            DraftQuoteSnapshot.QuoteLineSnapshot snapshot,
            CalculationResult calculation,
            List<MaterialRequirement> materialRequirements,
            List<LaborRequirement> laborRequirements,
            List<OtherCost> otherCosts,
            QuoteLineItem customerQuoteLine) {
        private LineBuild {
            materialRequirements = List.copyOf(materialRequirements);
            laborRequirements = List.copyOf(laborRequirements);
            otherCosts = List.copyOf(otherCosts);
        }
    }

    private static final class WorkBuild {
        private final String workId;
        private final String description;
        private final InputSource source;
        private final Quantity requestedQuantity;
        private final String requestedUnit;
        private final SettlementMode settlementMode;
        private Long suggestedCatalogItemId;
        private final String sourceEvidence;
        private final String explanation;
        private final boolean explicitlyRequested;
        private final boolean aiRecommendation;
        private final List<String> assumptions;
        private final List<String> missingParameters;
        private final List<DraftQuoteSnapshot.ClarificationSnapshot> clarificationQuestions =
                new ArrayList<>();
        private final List<String> reviewReasons;
        private final List<LineBuild> lineBuilds = new ArrayList<>();
        private final List<DraftQuoteSnapshot.UnmappedLineSnapshot> unmappedLines = new ArrayList<>();
        private int proposedLineCount;
        private int mappedLineCount;
        private int unmappedLineCount;
        private boolean multipleCatalogItems;

        private WorkBuild(
                String workId,
                String description,
                InputSource source,
                Quantity requestedQuantity,
                String requestedUnit,
                SettlementMode settlementMode,
                Long suggestedCatalogItemId,
                String sourceEvidence,
                String explanation,
                boolean explicitlyRequested,
                boolean aiRecommendation,
                List<String> assumptions,
                List<String> missingParameters,
                List<String> reviewReasons) {
            this.workId = workId;
            this.description = description;
            this.source = source;
            this.requestedQuantity = requestedQuantity;
            this.requestedUnit = requestedUnit;
            this.settlementMode = settlementMode;
            this.suggestedCatalogItemId = suggestedCatalogItemId;
            this.sourceEvidence = sourceEvidence;
            this.explanation = explanation;
            this.explicitlyRequested = explicitlyRequested;
            this.aiRecommendation = aiRecommendation;
            this.assumptions = List.copyOf(assumptions);
            this.missingParameters = List.copyOf(missingParameters);
            this.reviewReasons = List.copyOf(reviewReasons);
        }
    }

    private static final class CalculationFailure extends RuntimeException {
        private CalculationFailure(String message) {
            super(message);
        }
    }
}
