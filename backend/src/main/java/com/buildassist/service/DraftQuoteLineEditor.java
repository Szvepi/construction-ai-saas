package com.buildassist.service;

import com.buildassist.calculation.CalculationInput;
import com.buildassist.calculation.CalculationOperation;
import com.buildassist.calculation.CalculationPlanValidator;
import com.buildassist.calculation.CalculationPlan;
import com.buildassist.calculation.CalculationResult;
import com.buildassist.calculation.CalculationStep;
import com.buildassist.calculation.CalculationStatus;
import com.buildassist.calculation.ChargeComponent;
import com.buildassist.calculation.CatalogCalculationConfig;
import com.buildassist.calculation.CatalogItemType;
import com.buildassist.calculation.DeterministicQuantityCalculator;
import com.buildassist.calculation.DraftQuoteSnapshot;
import com.buildassist.calculation.DraftQuoteSnapshot.QuoteLineSnapshot;
import com.buildassist.calculation.InputSource;
import com.buildassist.calculation.Quantity;
import com.buildassist.calculation.QuantityUnit;
import com.buildassist.calculation.SettlementMode;
import com.buildassist.dto.AiDtos.CalculationParameter;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public final class DraftQuoteLineEditor {

    private static final String REJECTED_ASSUMPTION_EVIDENCE = "USER_REJECTED_ASSUMPTION";
    private final DeterministicQuantityCalculator calculator = new DeterministicQuantityCalculator();
    private final CalculationPlanValidator planValidator = new CalculationPlanValidator();

    public QuoteLineSnapshot apply(
            QuoteLineSnapshot line,
            List<CalculationParameter> submittedParameters,
            boolean approveAssumptions) {
        return apply(line, submittedParameters, approveAssumptions, null, null);
    }

    public QuoteLineSnapshot applyClarification(
            QuoteLineSnapshot line,
            List<CalculationParameter> submittedParameters,
            boolean approveAssumptions,
            String parameterId,
            String resolvedReason) {
        return apply(line, submittedParameters, approveAssumptions, parameterId, resolvedReason);
    }

    private QuoteLineSnapshot apply(
            QuoteLineSnapshot line,
            List<CalculationParameter> submittedParameters,
            boolean approveAssumptions,
            String parameterId,
            String resolvedReason) {
        Objects.requireNonNull(line, "line");
        if (line.calculationPlan() == null) {
            if (submittedParameters != null && !submittedParameters.isEmpty()) {
                throw new IllegalArgumentException("Ehhez a sorhoz nem módosítható kalkulációs bemenet.");
            }
            return line;
        }
        Map<String, CalculationParameter> submittedById = new java.util.HashMap<>();
        if (submittedParameters != null) {
            for (CalculationParameter parameter : submittedParameters) {
                if (parameter == null || parameter.id() == null
                        || submittedById.putIfAbsent(parameter.id(), parameter) != null) {
                    throw new IllegalArgumentException("A kalkulációs paraméterek azonosítói hiányoznak vagy duplikáltak.");
                }
            }
        }

        boolean approvalRequested = approveAssumptions;
        List<CalculationInput> inputs = new ArrayList<>();
        for (CalculationInput original : line.calculationPlan().inputs()) {
            CalculationParameter submitted = submittedById.remove(original.id());
            if (submitted == null) {
                inputs.add(original);
                continue;
            }
            if (!Objects.equals(original.unit(), submitted.unit())) {
                throw new IllegalArgumentException("A kalkulációs paraméter mértékegysége nem módosítható.");
            }
            InputSource source = original.source();
            BigDecimal value = submitted.value();
            boolean approved = original.approved();
            if (submitted.rejected()) {
                if (source != InputSource.AI_ASSUMPTION) {
                    throw new IllegalArgumentException("Csak AI-feltételezés utasítható el.");
                }
                value = null;
                approved = false;
                inputs.add(new CalculationInput(
                        original.id(), null, original.unit(), InputSource.AI_ASSUMPTION,
                        false, REJECTED_ASSUMPTION_EVIDENCE));
                continue;
            } else if (InputSource.USER_OVERRIDE.name().equals(submitted.source()) && value != null) {
                source = InputSource.USER_OVERRIDE;
                approved = true;
            } else if (source == InputSource.AI_ASSUMPTION) {
                approved = approvalRequested && value != null;
            } else if (!Objects.equals(original.value(), value)) {
                source = InputSource.USER_OVERRIDE;
                approved = true;
            }
            validateConstraint(line, original.id(), value, submitted.unit());
            inputs.add(new CalculationInput(
                    original.id(), value, original.unit(), source, approved,
                    source == InputSource.USER_OVERRIDE ? "Kivitelezői kézi módosítás"
                            : original.evidence()));
        }
        if (!submittedById.isEmpty()) {
            throw new IllegalArgumentException("A kérés nem módosítható kalkulációs paramétert tartalmaz.");
        }

        List<String> assumptions = line.assumptions().stream()
                .filter(assumption -> !matchesResolvedReason(assumption, parameterId, resolvedReason))
                .toList();
        boolean unresolvedAiAssumption = inputs.stream().anyMatch(input ->
                input.source() == InputSource.AI_ASSUMPTION && input.value() != null && !input.approved())
                || (!assumptions.isEmpty() && !approvalRequested);
        Set<String> usedInputs = line.calculationPlan().steps().stream()
                .flatMap(step -> step.operands().stream())
                .collect(java.util.stream.Collectors.toSet());
        boolean missingUsedInput = inputs.stream()
                .anyMatch(input -> usedInputs.contains(input.id()) && input.value() == null);
        List<String> reviewReasons = line.calculationPlan().reviewReasons().stream()
                .filter(reason -> !matchesResolvedReason(reason, parameterId, resolvedReason))
                .filter(reason -> !approvalRequested
                        || (missingUsedInput && reason.startsWith("Hiányzó paraméter:")))
                .filter(reason -> !reason.startsWith("AI-javaslat,") || unresolvedAiAssumption)
                .filter(reason -> missingUsedInput || !reason.startsWith("Hiányzó paraméter:"))
                .toList();
        CalculationPlan plan = planValidator.normalizeUnambiguousOutputReference(new CalculationPlan(
                inputs, line.calculationPlan().steps(),
                line.calculationPlan().outputReference(), reviewReasons));
        CalculationResult result = calculator.calculate(plan);
        if (line.settlementMode() == SettlementMode.UNSPECIFIED) {
            List<DraftQuoteSnapshot.RequirementSnapshot> unresolved = line.requirements().stream()
                    .map(requirement -> new DraftQuoteSnapshot.RequirementSnapshot(
                            requirement.requirementId(), requirement.component(), null, null, null, null,
                            requirement.netUnitCost(), requirement.directCost()))
                    .toList();
            CalculationResult settlementRequired = new CalculationResult(
                    CalculationStatus.NEEDS_REVIEW, null,
                    List.of(new com.buildassist.calculation.CalculationIssue(
                            "SETTLEMENT_MODE_REQUIRED",
                            "Az elszámolási mód kiválasztása szükséges a mennyiség és az ár meghatározásához.",
                            line.lineItemId())), List.of());
            return copy(line, plan, settlementRequired, null, null, null, null,
                    unresolved, null, null, false, null, assumptions);
        }
        boolean assumptionsApproved = approvalRequested
                && inputs.stream().noneMatch(input -> input.source() == InputSource.AI_ASSUMPTION
                && !input.approved());
        String approvedFingerprint = assumptionsApproved ? fingerprint(plan) : null;
        if (!hasCalculatedQuantity(result.status())) {
            List<DraftQuoteSnapshot.RequirementSnapshot> incomplete = line.requirements().stream()
                    .map(requirement -> new DraftQuoteSnapshot.RequirementSnapshot(
                            requirement.requirementId(), requirement.component(), null, null, null,
                            requirement.netUnitCost(), requirement.directCost()))
                    .toList();
            return copy(line, plan, result, null, null, null, null,
                    incomplete, null, approvedFingerprint, assumptionsApproved, null, assumptions);
        }

        Quantity required = result.quantity().convertTo(QuantityUnit.fromCode(line.catalogItem().unit()));
        CatalogCalculationConfig config = line.catalogItem().calculationConfig();
        BigDecimal allowancePercent = config == null ? null : config.materialAllowancePercent();
        Quantity adjusted = allowancePercent == null || allowancePercent.signum() == 0
                ? required
                : new Quantity(required.value().multiply(BigDecimal.ONE.add(allowancePercent.movePointLeft(2))),
                        required.unit());
        Quantity procurement = null;
        Quantity packageCount = null;
        if (hasMaterial(line)) {
            if (line.settlementMode()
                    == com.buildassist.calculation.SettlementMode.CUSTOMER_SUPPLIED_MATERIAL) {
                procurement = new Quantity(BigDecimal.ZERO, required.unit());
            } else if (line.procurementOutputReference() != null) {
                procurement = calculateOutput(plan, line.procurementOutputReference())
                        .quantity().convertTo(required.unit());
            } else {
                procurement = adjusted;
            }
        }
        if (line.procurementPackageCountReference() != null) {
            CalculationResult packageResult = calculateOutput(plan, line.procurementPackageCountReference());
            if (!hasCalculatedQuantity(packageResult.status())
                    || packageResult.quantity().unit() != QuantityUnit.EACH
                    || packageResult.quantity().value().stripTrailingZeros().scale() > 0) {
                throw new IllegalArgumentException("A beszerzési kiszerelések darabszáma érvénytelen.");
            }
            packageCount = packageResult.quantity();
        }

        List<DraftQuoteSnapshot.RequirementSnapshot> requirements = new ArrayList<>();
        for (DraftQuoteSnapshot.RequirementSnapshot requirement : line.requirements()) {
            Quantity charge = !line.chargeable()
                    ? new Quantity(BigDecimal.ZERO, required.unit())
                    : requirement.component() == ChargeComponent.MATERIAL
                    ? (line.settlementMode() == SettlementMode.MATERIAL_AND_LABOR ? adjusted : required)
                    : required;
            Quantity requirementProcurement = requirement.component() == ChargeComponent.MATERIAL
                    ? procurement : null;
            requirements.add(new DraftQuoteSnapshot.RequirementSnapshot(
                    requirement.requirementId(), requirement.component(), required,
                    requirement.component() == ChargeComponent.MATERIAL ? adjusted : null,
                    requirementProcurement, charge, requirement.netUnitCost(), requirement.directCost()));
        }
        Quantity customerCharge = !line.chargeable()
                ? new Quantity(BigDecimal.ZERO, required.unit())
                : line.catalogItem().itemType() == CatalogItemType.MATERIAL
                ? (line.settlementMode() == SettlementMode.MATERIAL_AND_LABOR ? adjusted : required)
                : required;

        return copy(line, plan, result, required, procurement, customerCharge, packageCount,
                requirements, adjusted, approvedFingerprint, assumptionsApproved, null, assumptions);
    }

    public QuoteLineSnapshot applySettlementMode(QuoteLineSnapshot line, SettlementMode settlementMode) {
        Objects.requireNonNull(line, "line");
        Objects.requireNonNull(settlementMode, "settlementMode");
        if (line.settlementMode() == settlementMode) {
            return line;
        }
        if (settlementMode == SettlementMode.UNSPECIFIED) {
            List<DraftQuoteSnapshot.RequirementSnapshot> unresolved = line.requirements().stream()
                    .map(requirement -> new DraftQuoteSnapshot.RequirementSnapshot(
                            requirement.requirementId(), requirement.component(), null, null, null, null,
                            requirement.netUnitCost(), requirement.directCost()))
                    .toList();
            return new QuoteLineSnapshot(
                    line.lineItemId(), line.workId(), line.catalogItemId(), line.catalogItem(), settlementMode,
                    unresolved, line.calculationPlan(), new CalculationResult(CalculationStatus.NEEDS_REVIEW, null,
                    List.of(new com.buildassist.calculation.CalculationIssue(
                            "SETTLEMENT_MODE_REQUIRED",
                            "Az elszámolási mód kiválasztása szükséges a mennyiség és az ár meghatározásához.",
                            line.lineItemId())), List.of()),
                    null, null, null, null, line.assumptionsApproved(), line.approvedFingerprint(),
                    line.explanation(), null, false, null, line.assumptions(),
                    line.procurementOutputReference(), line.procurementPackageCountReference(),
                    line.manualNetUnitPrice(), line.manualPriceReason(), line.userOverrideLine());
        }

        boolean chargeable = settlementMode == SettlementMode.MATERIAL_AND_LABOR || !hasMaterial(line);
        QuoteLineSnapshot updated = new QuoteLineSnapshot(
                line.lineItemId(), line.workId(), line.catalogItemId(), line.catalogItem(), settlementMode,
                line.requirements(), line.calculationPlan(), line.calculationResult(),
                line.requiredQuantity(), line.procurementQuantity(), line.customerChargeQuantity(),
                line.userOverrideQuantity(), line.assumptionsApproved(), line.approvedFingerprint(),
                line.explanation(), null, chargeable, line.procurementPackageCount(), line.assumptions(),
                line.procurementOutputReference(), line.procurementPackageCountReference(),
                line.manualNetUnitPrice(), line.manualPriceReason(), line.userOverrideLine());

        if (updated.calculationPlan() == null || updated.catalogItem() == null) {
            return applySettlementModeWithoutPlan(updated);
        }
        List<CalculationParameter> parameters = updated.calculationPlan().inputs().stream()
                .map(input -> new CalculationParameter(
                        input.id(), input.value(), input.unit(), input.source().name(), input.approved(),
                        input.source() == InputSource.AI_ASSUMPTION
                                && REJECTED_ASSUMPTION_EVIDENCE.equals(input.evidence())))
                .toList();
        return apply(updated, parameters, updated.assumptionsApproved());
    }

    private QuoteLineSnapshot applySettlementModeWithoutPlan(QuoteLineSnapshot line) {
        Quantity required = line.requiredQuantity();
        if (required == null) {
            return line;
        }
        Quantity zero = new Quantity(BigDecimal.ZERO, required.unit());
        CatalogCalculationConfig config = line.catalogItem() == null
                ? null : line.catalogItem().calculationConfig();
        BigDecimal allowancePercent = config == null ? null : config.materialAllowancePercent();
        Quantity adjusted = hasMaterial(line) && line.settlementMode() == SettlementMode.MATERIAL_AND_LABOR
                && allowancePercent != null && allowancePercent.signum() > 0
                ? new Quantity(required.value().multiply(BigDecimal.ONE.add(allowancePercent.movePointLeft(2))),
                        required.unit())
                : required;
        Quantity procurement = hasMaterial(line)
                ? line.settlementMode() == SettlementMode.CUSTOMER_SUPPLIED_MATERIAL ? zero : adjusted
                : null;
        List<DraftQuoteSnapshot.RequirementSnapshot> requirements = line.requirements().stream()
                .map(requirement -> {
                    Quantity charge = !line.chargeable() ? zero
                            : requirement.component() == ChargeComponent.MATERIAL
                            ? (line.settlementMode() == SettlementMode.MATERIAL_AND_LABOR ? adjusted : required)
                            : required;
                    Quantity requirementProcurement = requirement.component() == ChargeComponent.MATERIAL
                            ? procurement : null;
                    return new DraftQuoteSnapshot.RequirementSnapshot(
                            requirement.requirementId(), requirement.component(), required,
                            requirement.component() == ChargeComponent.MATERIAL ? adjusted : null,
                            requirementProcurement, charge, requirement.netUnitCost(), requirement.directCost());
                })
                .toList();
        Quantity customerCharge = !line.chargeable() ? zero
                : line.catalogItem() != null && line.catalogItem().itemType() == CatalogItemType.MATERIAL
                && line.settlementMode() == SettlementMode.MATERIAL_AND_LABOR ? adjusted : required;
        return new QuoteLineSnapshot(
                line.lineItemId(), line.workId(), line.catalogItemId(), line.catalogItem(),
                line.settlementMode(), requirements, line.calculationPlan(), line.calculationResult(),
                required, procurement, customerCharge, line.userOverrideQuantity(),
                line.assumptionsApproved(), line.approvedFingerprint(), line.explanation(), null,
                line.chargeable(), line.procurementPackageCount(), line.assumptions(),
                line.procurementOutputReference(), line.procurementPackageCountReference(),
                line.manualNetUnitPrice(), line.manualPriceReason(), line.userOverrideLine());
    }

    public QuoteLineSnapshot applyManualQuantityOverride(
            QuoteLineSnapshot line, BigDecimal submittedQuantity) {
        Objects.requireNonNull(line, "line");
        if (line.settlementMode() == SettlementMode.UNSPECIFIED) {
            throw new IllegalArgumentException("Az elszámolási módot a mennyiség megadása előtt ki kell választani.");
        }
        if (line.catalogItem() == null || submittedQuantity == null || submittedQuantity.signum() <= 0) {
            throw new IllegalArgumentException("Érvényes katalógustételhez pozitív kézi mennyiség szükséges.");
        }

        Quantity required = new Quantity(
                submittedQuantity, QuantityUnit.fromCode(line.catalogItem().unit()));
        String inputId = "manualQuantity";
        CalculationPlan plan = new CalculationPlan(
                List.of(new CalculationInput(
                        inputId, required.value(), required.unit().code(),
                        InputSource.USER_OVERRIDE, true, "Kézi ajánlati mennyiség")),
                List.of(new CalculationStep(
                        "manualDirect", CalculationOperation.DIRECT,
                        List.of(inputId), required.unit().code(), null, null)),
                "manualDirect",
                List.of());
        CalculationResult result = calculator.calculate(plan);

        boolean hasMaterial = hasMaterial(line);
        CatalogCalculationConfig config = line.catalogItem().calculationConfig();
        BigDecimal allowancePercent = config == null ? null : config.materialAllowancePercent();
        Quantity allowanceAdjusted = hasMaterial
                && line.settlementMode()
                == com.buildassist.calculation.SettlementMode.MATERIAL_AND_LABOR
                && allowancePercent != null && allowancePercent.signum() > 0
                ? new Quantity(required.value().multiply(
                        BigDecimal.ONE.add(allowancePercent.movePointLeft(2))), required.unit())
                : required;
        Quantity procurement = hasMaterial
                ? line.settlementMode()
                == com.buildassist.calculation.SettlementMode.CUSTOMER_SUPPLIED_MATERIAL
                ? new Quantity(BigDecimal.ZERO, required.unit()) : allowanceAdjusted
                : null;
        Quantity notChargeable = new Quantity(BigDecimal.ZERO, required.unit());
        List<DraftQuoteSnapshot.RequirementSnapshot> requirements = line.requirements().stream()
                .map(requirement -> {
                    Quantity charged = line.chargeable()
                            ? requirement.component() == ChargeComponent.MATERIAL
                            ? allowanceAdjusted : required
                            : notChargeable;
                    return switch (requirement.component()) {
                        case MATERIAL -> new DraftQuoteSnapshot.RequirementSnapshot(
                                requirement.requirementId(), requirement.component(), required,
                                allowanceAdjusted, procurement, charged,
                                requirement.netUnitCost(), requirement.directCost());
                        case LABOR -> new DraftQuoteSnapshot.RequirementSnapshot(
                                requirement.requirementId(), requirement.component(), required,
                                null, null, charged,
                                requirement.netUnitCost(), requirement.directCost());
                        case OTHER -> new DraftQuoteSnapshot.RequirementSnapshot(
                                requirement.requirementId(), requirement.component(), required,
                                null, null, charged,
                                requirement.netUnitCost(), requirement.directCost());
                    };
                })
                .toList();
        boolean assumptionsApproved = line.assumptions().isEmpty();
        String explanation = line.explanation() == null || line.explanation().isBlank()
                ? "A mennyiséget kézzel adtad meg, mert az automatikus számítás nem tudta meghatározni."
                : line.explanation() + " A mennyiséget kézzel adtad meg, mert az automatikus számítás "
                + "nem tudta meghatározni.";
        Quantity customerCharge = !line.chargeable()
                ? notChargeable
                : line.catalogItem().itemType() == CatalogItemType.MATERIAL
                && line.settlementMode()
                == com.buildassist.calculation.SettlementMode.MATERIAL_AND_LABOR
                ? allowanceAdjusted : required;
        return new QuoteLineSnapshot(
                line.lineItemId(), line.workId(), line.catalogItemId(), line.catalogItem(),
                line.settlementMode(), requirements, plan, result, required, procurement,
                customerCharge, null, assumptionsApproved,
                assumptionsApproved ? fingerprint(plan) : null,
                explanation, null, line.chargeable(), null, line.assumptions(),
                null, null, line.manualNetUnitPrice(), line.manualPriceReason(), line.userOverrideLine());
    }

    private CalculationResult calculateOutput(CalculationPlan plan, String reference) {
        return calculator.calculate(new CalculationPlan(
                plan.inputs(), plan.steps(), reference, plan.reviewReasons()));
    }

    private void validateConstraint(
            QuoteLineSnapshot line, String id, BigDecimal value, String unit) {
        if (value == null || line.catalogItem() == null
                || line.catalogItem().calculationConfig() == null) {
            return;
        }
        var constraint = line.catalogItem().calculationConfig().parameterConstraints().get(id);
        if (constraint == null) {
            return;
        }
        Quantity converted;
        try {
            converted = new Quantity(value, QuantityUnit.fromCode(unit))
                    .convertTo(QuantityUnit.fromCode(constraint.unit()));
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(
                    CalculationParameterLabels.incompatibleUnitMessage(id, unit, constraint.unit()), exception);
        }
        if ((constraint.minimum() != null && converted.value().compareTo(constraint.minimum()) < 0)
                || (constraint.maximum() != null && converted.value().compareTo(constraint.maximum()) > 0)) {
            throw new IllegalArgumentException("A megadott paraméter kívül esik a katalógusban rögzített tartományon.");
        }
    }

    private boolean hasMaterial(QuoteLineSnapshot line) {
        return line.requirements().stream()
                .anyMatch(requirement -> requirement.component() == ChargeComponent.MATERIAL);
    }

    private boolean hasCalculatedQuantity(CalculationStatus status) {
        return status == CalculationStatus.VALID || status == CalculationStatus.ESTIMATE;
    }

    private String fingerprint(CalculationPlan plan) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(plan.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available.", exception);
        }
    }

    private QuoteLineSnapshot copy(
            QuoteLineSnapshot line, CalculationPlan plan, CalculationResult result,
            Quantity required, Quantity procurement, Quantity customerCharge, Quantity packageCount,
            List<DraftQuoteSnapshot.RequirementSnapshot> requirements, Quantity allowanceAdjusted,
            String approvedFingerprint, boolean assumptionsApproved, BigDecimal netLineTotal,
            List<String> assumptions) {
        return new QuoteLineSnapshot(
                line.lineItemId(), line.workId(), line.catalogItemId(), line.catalogItem(),
                line.settlementMode(), requirements, plan, result, required, procurement,
                customerCharge,
                hasCalculatedQuantity(result.status()) ? line.userOverrideQuantity() : null,
                assumptionsApproved,
                approvedFingerprint, line.explanation(), netLineTotal, line.chargeable(),
                packageCount, assumptions, line.procurementOutputReference(),
                line.procurementPackageCountReference(), line.manualNetUnitPrice(), line.manualPriceReason(),
                line.userOverrideLine());
    }

    private boolean matchesResolvedReason(String candidate, String parameterId, String resolvedReason) {
        if (candidate == null || candidate.isBlank() || resolvedReason == null || resolvedReason.isBlank()) {
            return false;
        }
        return normalizeReason(candidate, parameterId).equals(normalizeReason(resolvedReason, parameterId));
    }

    private String normalizeReason(String reason, String parameterId) {
        String normalized = reason.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
        boolean removedPrefix;
        do {
            removedPrefix = false;
            for (String prefix : List.of("kérlek pontosítsd:", "hiányzó paraméter:")) {
                if (!normalized.startsWith(prefix)) {
                    continue;
                }
                normalized = normalized.substring(prefix.length()).trim();
                removedPrefix = true;
                break;
            }
        } while (removedPrefix);
        if (parameterId != null && !parameterId.isBlank()) {
            String parameterPrefix = parameterId.toLowerCase(Locale.ROOT);
            if (normalized.startsWith(parameterPrefix + " (")) {
                int separator = normalized.indexOf(":");
                if (separator >= 0) {
                    normalized = normalized.substring(separator + 1).trim();
                }
            } else if (normalized.startsWith(parameterPrefix + ":")) {
                normalized = normalized.substring(parameterPrefix.length() + 1).trim();
            }
        }
        return normalized.replaceAll("[.?!]+$", "").trim();
    }
}
