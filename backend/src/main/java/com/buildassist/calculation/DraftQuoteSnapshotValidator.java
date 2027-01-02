package com.buildassist.calculation;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

public final class DraftQuoteSnapshotValidator {

    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,79}");
    private static final Pattern FINGERPRINT = Pattern.compile("[a-fA-F0-9]{64}");
    private final CalculationPlanValidator planValidator = new CalculationPlanValidator();
    private final CatalogCalculationConfigValidator configValidator =
            new CatalogCalculationConfigValidator();

    public List<String> validate(DraftQuoteSnapshot snapshot) {
        if (snapshot == null) {
            return List.of("Az ajánlati adatok hiányoznak.");
        }
        if (snapshot.fingerprint() == null || !FINGERPRINT.matcher(snapshot.fingerprint()).matches()) {
            return List.of("Az ajánlati adatok ellenőrző ujjlenyomata érvénytelen.");
        }
        Set<String> workIds = new HashSet<>();
        Set<String> clarificationIds = new HashSet<>();
        Set<String> clarificationTargets = new HashSet<>();
        for (DraftQuoteSnapshot.QuoteWorkSnapshot work : snapshot.workItems()) {
            if (work == null || !validId(work.workId()) || !workIds.add(work.workId())) {
                return List.of("A munkák azonosítóinak megadása kötelező, és egyedinek kell lenniük.");
            }
            if (work.settlementMode() == null || work.source() == null) {
                return List.of("Minden munkánál meg kell adni a forrást és az elszámolási módot.");
            }
            if (work.source() == InputSource.CATALOG_DEFAULT
                    || work.source() == InputSource.CONTRACTOR_PROFILE) {
                return List.of("A munkakérés nem jelölhető katalógus- vagy vállalkozói profilból származónak.");
            }
            if (work.recognitionStatus() == null) {
                return List.of("Minden munkához meg kell adni a felismerés állapotát.");
            }
            if (work.customerRequestedQuantity() != null
                    && (work.customerRequestedUnit() == null || work.customerRequestedUnit().isBlank())) {
                return List.of("A kért mennyiség mértékegysége hiányzik.");
            }
            if (work.customerRequestedQuantity() != null) {
                try {
                    if (work.customerRequestedQuantity()
                            .convertTo(QuantityUnit.fromCode(work.customerRequestedUnit()))
                            .value().compareTo(work.customerRequestedQuantity().value()) != 0) {
                        return List.of("A kért mennyiségnek meg kell egyeznie a megadott mértékegységgel.");
                    }
                } catch (IllegalArgumentException exception) {
                    return List.of("A kért mennyiség mértékegysége nem támogatott.");
                }
            }
            if (work.source().isProvidedText()
                    && (work.sourceEvidence() == null || work.sourceEvidence().isBlank())) {
                return List.of("Az ügyfélnek tulajdonított munkához ellenőrizhető forrásszöveg szükséges.");
            }
            if (work.source() == InputSource.AI_ASSUMPTION
                    && work.customerRequestedQuantity() != null) {
                return List.of("Az AI-becslés nem tárolható ügyfél által megadott mennyiségként.");
            }
            if (work.unmappedLines().stream().anyMatch(line ->
                    line == null || line.reason() == null || line.reason().isBlank())) {
                return List.of("Minden be nem sorolt ajánlati sornál meg kell őrizni az ellenőrzés magyarázatát.");
            }
            for (DraftQuoteSnapshot.UnmappedLineSnapshot unmapped : work.unmappedLines()) {
                if (unmapped.suggestedCalculationPlan() == null) {
                    continue;
                }
                if (!planValidator.validate(unmapped.suggestedCalculationPlan()).isEmpty()) {
                    return List.of("A be nem sorolt munkához érvénytelen javasolt számítási terv tartozik.");
                }
                for (CalculationInput input : unmapped.suggestedCalculationPlan().inputs()) {
                    if (input.source() == InputSource.CATALOG_DEFAULT
                            || input.source() == InputSource.CONTRACTOR_PROFILE
                            || input.source() == InputSource.AI_INFERENCE
                            || input.source() == InputSource.USER_OVERRIDE
                            || (input.source() == InputSource.AI_ASSUMPTION && input.approved())
                            || (input.source().isProvidedText()
                            && input.value() != null
                            && (input.evidence() == null || input.evidence().isBlank()))) {
                        return List.of("A be nem sorolt számítási terv nem ellenőrzött paraméterforrást tartalmaz.");
                    }
                }
            }
            for (DraftQuoteSnapshot.ClarificationSnapshot clarification : work.clarificationQuestions()) {
                if (clarification == null || !validId(clarification.clarificationId())
                        || !clarificationIds.add(clarification.clarificationId())
                        || !validId(clarification.lineItemId())
                        || !validId(clarification.parameterId())
                        || clarification.status() == null
                        || clarification.question() == null || clarification.question().isBlank()
                        || clarification.question().length() > 2_000) {
                    return List.of("A pontosító kérdéshez egyedi azonosító, szöveg és állapot szükséges.");
                }
                try {
                    QuantityUnit.fromCode(clarification.unit());
                } catch (IllegalArgumentException exception) {
                    return List.of("A pontosító kérdés csak támogatott mértékegységű számítási bemenethez kapcsolható.");
                }
                String target = work.workId() + "|" + clarification.lineItemId()
                        + "|" + clarification.parameterId();
                if (!clarificationTargets.add(target)) {
                    return List.of("Egy munkán belül ugyanahhoz a bemenethez csak egy pontosító kérdés tartozhat.");
                }
            }
        }

        Set<String> lineIds = new HashSet<>();
        Map<String, DraftQuoteSnapshot.QuoteLineSnapshot> linesById = new java.util.HashMap<>();
        Set<String> requirementIds = new HashSet<>();
        Set<String> worksWithLines = new HashSet<>();
        for (DraftQuoteSnapshot.QuoteLineSnapshot line : snapshot.lineItems()) {
            if (line == null || !validId(line.lineItemId()) || !lineIds.add(line.lineItemId())) {
                return List.of("Az ajánlati sorok azonosítóinak megadása kötelező, és egyedinek kell lenniük.");
            }
            linesById.put(line.lineItemId(), line);
            if (!workIds.contains(line.workId())) {
                return List.of("Minden ajánlati sornak egy létező munkához kell kapcsolódnia.");
            }
            worksWithLines.add(line.workId());
            if (line.catalogItemId() != null && line.catalogItem() == null) {
                return List.of("A katalógustétel hivatkozásához rögzített katalógusadat szükséges.");
            }
            if (line.chargeable()
                    && (line.catalogItem() == null || line.catalogItem().netSellingUnitPrice() == null
                    || (line.catalogItemId() == null && !line.userOverrideLine()))) {
                return List.of("A számlázható ajánlati sorhoz katalógusár vagy ellenőrzött kézi ár szükséges.");
            }
            if (line.userOverrideLine()
                    && (line.catalogItemId() != null || line.catalogItem() == null
                    || line.manualNetUnitPrice() == null || line.manualPriceReason() == null
                    || !line.manualPriceReason().startsWith("USER_OVERRIDE:"))) {
                return List.of("A kézi ajánlati sort egyértelműen kéziként kell jelölni, katalógustétel nem rendelhető hozzá.");
            }
            DraftQuoteSnapshot.QuoteWorkSnapshot work = snapshot.workItems().stream()
                    .filter(item -> item.workId().equals(line.workId()))
                    .findFirst().orElseThrow();
            if (line.settlementMode() == null || line.settlementMode() != work.settlementMode()) {
                return List.of("Az ajánlati sornak a munkához tartozó elszámolási módot kell használnia.");
            }
            if (line.settlementMode() == SettlementMode.UNSPECIFIED
                    && (line.chargeable() || line.netLineTotal() != null
                    || line.calculationResult() == null
                    || line.calculationResult().status() != CalculationStatus.NEEDS_REVIEW
                    || line.requiredQuantity() != null || line.procurementQuantity() != null
                    || line.customerChargeQuantity() != null || line.userOverrideQuantity() != null
                    || line.requirements().stream().anyMatch(requirement -> requirement != null
                    && (requirement.requiredQuantity() != null
                    || requirement.allowanceAdjustedQuantity() != null
                    || requirement.procurementQuantity() != null
                    || requirement.customerChargeQuantity() != null)))) {
                return List.of("Az ismeretlen elszámolási módú sor nem tartalmazhat mennyiséget vagy árat.");
            }
            if (line.catalogItem() != null && line.catalogItem().itemType() == null) {
                return List.of("A rögzített katalógusadatból hiányzik a tétel típusa.");
            }
            if (line.catalogItem() != null) {
                try {
                    QuantityUnit.fromCode(line.catalogItem().unit());
                } catch (IllegalArgumentException exception) {
                    return List.of("A rögzített katalógusadat mértékegysége nem támogatott.");
                }
                if (line.catalogItem().netSellingUnitPrice() == null
                        || line.catalogItem().netSellingUnitPrice().signum() < 0
                        || (line.catalogItem().netProcurementUnitCost() != null
                        && line.catalogItem().netProcurementUnitCost().signum() < 0)
                        || (line.catalogItem().estimatedOwnLaborUnitCost() != null
                        && line.catalogItem().estimatedOwnLaborUnitCost().signum() < 0)) {
                    return List.of("A rögzített katalógusárak és költségek nem lehetnek negatívak.");
                }
                List<String> configErrors = configValidator.validate(line.catalogItem().calculationConfig());
                if (!configErrors.isEmpty()) {
                    return List.of("A rögzített katalógus számítási beállítása érvénytelen.");
                }
            }
            if (line.calculationResult() == null) {
                return List.of("Minden ajánlati sornál meg kell őrizni a számítás állapotát.");
            }
            if (line.netLineTotal() != null && line.netLineTotal().signum() < 0) {
                return List.of("Az ajánlati sor végösszege nem lehet negatív.");
            }
            if ((line.manualNetUnitPrice() == null) != (line.manualPriceReason() == null)
                    || (line.manualNetUnitPrice() != null
                    && (line.manualNetUnitPrice().signum() <= 0
                    || line.manualPriceReason().isBlank()))) {
                return List.of("A kézi egységárnak pozitívnak kell lennie, és indoklást kell megadni hozzá.");
            }
            if (hasCalculatedQuantity(line.calculationResult().status())) {
                if (line.requiredQuantity() == null || line.calculationResult().quantity() == null) {
                    return List.of("Érvényes számításnál meg kell őrizni a kiszámított mennyiséget.");
                }
                if (line.calculationPlan() == null
                        || !planValidator.validate(line.calculationPlan()).isEmpty()) {
                    return List.of("Érvényes számításnál meg kell őrizni az érvényes számítási tervet.");
                }
                try {
                    if (line.requiredQuantity().convertTo(line.calculationResult().quantity().unit())
                            .value().compareTo(line.calculationResult().quantity().value()) != 0) {
                        return List.of("A tárolt szükséges mennyiségnek egyeznie kell a számítás eredményével.");
                    }
                    if (line.catalogItem() != null) {
                        line.requiredQuantity().convertTo(QuantityUnit.fromCode(line.catalogItem().unit()));
                    }
                } catch (IllegalArgumentException exception) {
                    return List.of("A tárolt szükséges mennyiség mértékegysége nem kompatibilis.");
                }
                if (line.userOverrideQuantity() != null) {
                    if (line.customerChargeQuantity() == null
                            || line.userOverrideQuantity().value().signum() <= 0) {
                        return List.of("A kézzel megadott mennyiségnek pozitívnak kell lennie.");
                    }
                    try {
                        line.userOverrideQuantity().convertTo(line.customerChargeQuantity().unit());
                    } catch (IllegalArgumentException exception) {
                        return List.of("A kézzel megadott mennyiség mértékegysége nem kompatibilis.");
                    }
                }
                if (line.requirements().stream().anyMatch(requirement ->
                        requirement == null || requirement.requiredQuantity() == null
                                || requirement.customerChargeQuantity() == null
                                || (requirement.component() == ChargeComponent.MATERIAL
                                && requirement.procurementQuantity() == null))) {
                    return List.of("Érvényes számításnál meg kell őrizni minden költségigény mennyiségét.");
                }
            } else if (line.requiredQuantity() != null
                    || line.procurementQuantity() != null
                    || line.customerChargeQuantity() != null
                    || line.userOverrideQuantity() != null
                    || line.netLineTotal() != null
                    || line.requirements().stream().anyMatch(requirement ->
                    requirement != null && (requirement.requiredQuantity() != null
                            || requirement.allowanceAdjustedQuantity() != null
                            || requirement.procurementQuantity() != null
                            || requirement.customerChargeQuantity() != null))) {
                return List.of("Hiányos vagy érvénytelen számítás nem tartalmazhat végleges mennyiséget vagy árat.");
            }
            if (line.requirements().isEmpty()) {
                return List.of("Az ajánlati sornak legalább egy költségigényt le kell fednie.");
            }
            for (DraftQuoteSnapshot.RequirementSnapshot requirement : line.requirements()) {
                if (requirement == null || !validId(requirement.requirementId())
                        || !requirementIds.add(requirement.requirementId())) {
                    return List.of("A költségigények azonosítóinak megadása kötelező, és csak egyszer számolhatók el.");
                }
                if (requirement.component() == null) {
                    return List.of("Minden költségigényhez meg kell adni a díj összetevőjét.");
                }
                if (requirement.requiredQuantity() != null
                        && requirement.requiredQuantity().value().signum() < 0) {
                    return List.of("A költségigény mennyisége nem lehet negatív.");
                }
                if (hasCalculatedQuantity(line.calculationResult().status())) {
                    if (requirement.component() == ChargeComponent.MATERIAL
                            && requirement.allowanceAdjustedQuantity() == null) {
                        return List.of("Érvényes anyagigénynél meg kell őrizni a ráhagyással növelt mennyiséget.");
                    }
                    if (requirement.component() != ChargeComponent.MATERIAL
                            && requirement.allowanceAdjustedQuantity() != null) {
                        return List.of("Ráhagyással növelt mennyiség csak anyagigénynél adható meg.");
                    }
                    try {
                        QuantityUnit resultUnit = line.requiredQuantity().unit();
                        requirement.requiredQuantity().convertTo(resultUnit);
                        requirement.customerChargeQuantity().convertTo(resultUnit);
                        if (requirement.component() == ChargeComponent.MATERIAL) {
                            requirement.allowanceAdjustedQuantity().convertTo(resultUnit);
                            requirement.procurementQuantity().convertTo(resultUnit);
                        } else if (requirement.procurementQuantity() != null) {
                            return List.of("Beszerzési mennyiség csak anyagigénynél adható meg.");
                        }
                    } catch (IllegalArgumentException exception) {
                        return List.of("A költségigények mennyiségeinek kompatibilis mértékegységet kell használniuk.");
                    }
                }
                if (requirement.component() == ChargeComponent.OTHER
                        && requirement.netUnitCost() != null) {
                    return List.of("Az egyéb költségeket közvetlen összegként, nem egységköltségként kell rögzíteni.");
                }
                if (requirement.component() != ChargeComponent.OTHER
                        && requirement.directCost() != null) {
                    return List.of("Rögzített közvetlen költség csak egyéb költséghez adható meg.");
                }
                if ((requirement.netUnitCost() != null && requirement.netUnitCost().signum() < 0)
                        || (requirement.directCost() != null && requirement.directCost().signum() < 0)) {
                    return List.of("A költségigény költségértékei nem lehetnek negatívak.");
                }
                if (line.settlementMode() != SettlementMode.MATERIAL_AND_LABOR
                        && requirement.component() == ChargeComponent.MATERIAL && line.chargeable()) {
                    return List.of("A munka elszámolási módja nem teszi lehetővé az anyag ügyfélre terhelését.");
                }
                if (line.catalogItem() != null
                        && !supports(line.catalogItem().itemType(), requirement.component())) {
                    return List.of("A katalógustétel nem számlázható ebben a díjösszetevőben.");
                }
            }
            if (line.assumptionsApproved()
                    && (line.approvedFingerprint() == null
                    || !FINGERPRINT.matcher(line.approvedFingerprint()).matches())) {
                return List.of("A jóváhagyott becslésnek érvényes számítási ellenőrző ujjlenyomatra kell hivatkoznia.");
            }
            if (!line.chargeable() && line.netLineTotal() != null
                    && line.netLineTotal().signum() != 0) {
                return List.of("Nem számlázható ajánlati sornak nem lehet végösszege.");
            }
            if (line.procurementPackageCount() != null
                    && line.procurementPackageCount().unit() != QuantityUnit.EACH) {
                return List.of("A beszerzési csomagok számát darab mértékegységben kell megadni.");
            }
            if (line.calculationPlan() != null) {
                List<String> provenanceErrors = validateInputProvenance(
                        line.calculationPlan(), line.catalogItem(), line.userOverrideLine(),
                        hasCalculatedQuantity(line.calculationResult().status()),
                        line.assumptionsApproved());
                if (!provenanceErrors.isEmpty()) {
                    return provenanceErrors;
                }
                if (hasCalculatedQuantity(line.calculationResult().status())) {
                    List<String> operationErrors = validateOperations(
                            line.calculationPlan(), line.catalogItem());
                    if (!operationErrors.isEmpty()) {
                        return operationErrors;
                    }
                }
            }
        }
        for (DraftQuoteSnapshot.QuoteWorkSnapshot work : snapshot.workItems()) {
            for (DraftQuoteSnapshot.ClarificationSnapshot clarification : work.clarificationQuestions()) {
                DraftQuoteSnapshot.QuoteLineSnapshot line = linesById.get(clarification.lineItemId());
                if (line == null || !work.workId().equals(line.workId()) || line.calculationPlan() == null) {
                    return List.of("A pontosító kérdésnek a saját munkájához tartozó számítási sorra kell hivatkoznia.");
                }
                CalculationInput input = line.calculationPlan().inputs().stream()
                        .filter(candidate -> clarification.parameterId().equals(candidate.id()))
                        .findFirst().orElse(null);
                if (input == null || !clarification.unit().equals(input.unit())) {
                    return List.of("A pontosító kérdésnek létező számítási bemenetre és annak mértékegységére kell hivatkoznia.");
                }
                if (clarification.status() == DraftQuoteSnapshot.ClarificationStatus.ANSWERED
                        && (input.value() == null || !input.approved())) {
                    return List.of("A megválaszolt pontosításhoz jóváhagyott számítási bemenet szükséges.");
                }
            }
            if (work.recognitionStatus() == WorkRecognitionStatus.MAPPED
                    && !worksWithLines.contains(work.workId())) {
                return List.of("A besorolt munkához legalább egy közvetlenül kapcsolódó ajánlati sor szükséges.");
            }
            if (work.source() == InputSource.USER_OVERRIDE
                    && snapshot.lineItems().stream().noneMatch(line ->
                    line.workId().equals(work.workId()) && line.userOverrideLine())) {
                return List.of("A kézzel felvett munkához meg kell őrizni a kézzel létrehozott ajánlati sort.");
            }
        }
        return List.of();
    }

    private List<String> validateOperations(
            CalculationPlan plan, DraftQuoteSnapshot.CatalogItemSnapshot catalogItem) {
        Set<CalculationOperation> allowed = catalogItem == null
                || catalogItem.calculationConfig() == null
                || catalogItem.calculationConfig().allowedCalculations().isEmpty()
                ? Set.of(CalculationOperation.values())
                : catalogItem.calculationConfig().allowedCalculations();
        for (CalculationStep step : plan.steps()) {
            if (step == null || step.operation() == null) {
                continue;
            }
            boolean configuredAllowance = "miraMaterialAllowance".equals(step.id())
                    && step.operation() == CalculationOperation.PERCENT_ADJUSTMENT
                    && catalogItem != null && catalogItem.calculationConfig() != null
                    && catalogItem.calculationConfig().materialAllowancePercent() != null;
            if (!allowed.contains(step.operation()) && !configuredAllowance) {
                return List.of("A számítási terv olyan műveletet tartalmaz, amelyet a rögzített katalógus nem engedélyez.");
            }
        }
        return List.of();
    }

    private List<String> validateInputProvenance(
            CalculationPlan plan,
            DraftQuoteSnapshot.CatalogItemSnapshot catalogItem,
            boolean userOverrideLine,
            boolean strictUnits,
            boolean assumptionsApproved) {
        Map<String, CatalogParameterDefault> defaults = catalogItem == null
                || catalogItem.calculationConfig() == null
                ? java.util.Map.of() : catalogItem.calculationConfig().defaultParameters();
        for (CalculationInput input : plan.inputs()) {
            if (input == null || input.source() == null) {
                return List.of("Minden számítási bemenetnél meg kell őrizni a forrást.");
            }
            if (strictUnits && input.value() != null) {
                try {
                    new Quantity(input.value(), QuantityUnit.fromCode(input.unit()));
                } catch (IllegalArgumentException exception) {
                    return List.of("A számítási bemenet értéke vagy mértékegysége érvénytelen.");
                }
            }
            if (input.source().isProvidedText()
                    && input.value() != null
                    && (!input.approved() || input.evidence() == null || input.evidence().isBlank())) {
                return List.of("Az ügyfél által megadott értékhez ellenőrzött forrásszöveg szükséges.");
            }
            if (input.source() == InputSource.AI_ASSUMPTION && input.approved()
                    && !assumptionsApproved) {
                return List.of("Az AI-becslés csak kifejezett felhasználói döntés után tekinthető jóváhagyottnak.");
            }
            if (input.source() == InputSource.AI_INFERENCE
                    && !StandardCalculationInference.isValid(input, plan.inputs())) {
                return List.of("Az AI-következtetés nem felel meg támogatott, ellenőrzött szabálynak.");
            }
            if (input.source() == InputSource.USER_OVERRIDE
                    && (!input.approved() || input.evidence() == null || input.evidence().isBlank())) {
                return List.of("A felhasználó által megadott számítási bemenethez konkrét érték és ellenőrzési nyom szükséges.");
            }
            if ((input.source() == InputSource.CATALOG_DEFAULT
                    || input.source() == InputSource.CONTRACTOR_PROFILE)
                    && !input.approved()) {
                return List.of("A rendszer által számított vagy beállított bemenetet ellenőrizni kell.");
            }
            if (input.source() == InputSource.CATALOG_DEFAULT
                    || input.source() == InputSource.CONTRACTOR_PROFILE) {
                CatalogParameterDefault configured = defaults.get(input.id());
                boolean materialAllowance = "miraMaterialAllowancePercent".equals(input.id())
                        && catalogItem != null && catalogItem.calculationConfig() != null
                        && catalogItem.calculationConfig().materialAllowancePercent() != null;
                if (!input.approved() || (configured == null && !materialAllowance)) {
                    return List.of("A beállított bemenet forrásának szerepelnie kell a rögzített katalógusadatok között.");
                }
                if (configured != null && (!configured.value().equals(input.value())
                        || !configured.unit().equals(input.unit())
                        || configured.source() != input.source())) {
                    return List.of("A beállított bemenetnek egyeznie kell a rögzített katalógusalapértékkel.");
                }
                if (materialAllowance && input.value().compareTo(
                        catalogItem.calculationConfig().materialAllowancePercent()) != 0) {
                    return List.of("Az anyagráhagyásnak egyeznie kell a rögzített katalógusbeállítással.");
                }
            }
        }
        return List.of();
    }

    private boolean supports(CatalogItemType itemType, ChargeComponent component) {
        return switch (itemType) {
            case MATERIAL -> component == ChargeComponent.MATERIAL;
            case LABOR -> component == ChargeComponent.LABOR;
            case COMBINED -> component == ChargeComponent.MATERIAL || component == ChargeComponent.LABOR;
            case OTHER -> component == ChargeComponent.OTHER;
        };
    }

    private boolean validId(String value) {
        return value != null && IDENTIFIER.matcher(value).matches();
    }

    private boolean hasCalculatedQuantity(CalculationStatus status) {
        return status == CalculationStatus.VALID || status == CalculationStatus.ESTIMATE;
    }
}
