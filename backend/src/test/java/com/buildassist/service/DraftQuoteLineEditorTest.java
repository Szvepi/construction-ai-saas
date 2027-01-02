package com.buildassist.service;

import com.buildassist.calculation.CalculationInput;
import com.buildassist.calculation.CalculationOperation;
import com.buildassist.calculation.CalculationPlan;
import com.buildassist.calculation.CalculationResult;
import com.buildassist.calculation.CalculationStatus;
import com.buildassist.calculation.CalculationStep;
import com.buildassist.calculation.CatalogCalculationConfig;
import com.buildassist.calculation.CatalogItemType;
import com.buildassist.calculation.CatalogParameterConstraint;
import com.buildassist.calculation.ChargeComponent;
import com.buildassist.calculation.DraftQuoteSnapshot;
import com.buildassist.calculation.InputSource;
import com.buildassist.calculation.Quantity;
import com.buildassist.calculation.QuantityUnit;
import com.buildassist.calculation.SettlementMode;
import com.buildassist.calculation.WorkRecognitionStatus;
import com.buildassist.dto.AiDtos.CalculationParameter;
import com.buildassist.dto.AiDtos.CoverageDecision;
import com.buildassist.dto.AiDtos.CoverageStatus;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DraftQuoteLineEditorTest {

    @Test
    void supplyingAndApprovingMissingThicknessRecalculatesVolumeDeterministically() {
        DraftQuoteSnapshot.QuoteLineSnapshot line = missingThicknessLine();
        DraftQuoteLineEditor editor = new DraftQuoteLineEditor();
        List<CalculationParameter> parameters = List.of(
                new CalculationParameter("area", new BigDecimal("45"), "m2", "CUSTOMER_EMAIL", true),
                new CalculationParameter("thickness", new BigDecimal("0.15"), "m", "AI_ASSUMPTION", false));
        DraftQuoteSnapshot.QuoteLineSnapshot needsReview = editor.apply(line, parameters, false);
        assertEquals(CalculationStatus.ESTIMATE, needsReview.calculationResult().status());
        DraftQuoteSnapshot.QuoteLineSnapshot edited = editor.apply(needsReview, List.of(
                new CalculationParameter("area", new BigDecimal("45"), "m2", "CUSTOMER_EMAIL", true),
                new CalculationParameter("thickness", new BigDecimal("0.15"), "m", "AI_ASSUMPTION", true)
        ), true);

        assertEquals(CalculationStatus.VALID, edited.calculationResult().status());
        assertEquals(0, new BigDecimal("6.75").compareTo(edited.requiredQuantity().value()));
        assertEquals(0, new BigDecimal("6.75").compareTo(
                edited.requirements().getFirst().allowanceAdjustedQuantity().value()));
        assertEquals(true, edited.assumptionsApproved());
        assertEquals(64, edited.approvedFingerprint().length());
    }

    @Test
    void rejectedAssumptionIsNotUsedAndARealValueRecalculatesTheLine() {
        DraftQuoteSnapshot.QuoteLineSnapshot line = missingThicknessLine();
        DraftQuoteLineEditor editor = new DraftQuoteLineEditor();

        DraftQuoteSnapshot.QuoteLineSnapshot rejected = editor.apply(line, List.of(
                new CalculationParameter("area", new BigDecimal("45"), "m2", "CUSTOMER_EMAIL", true),
                new CalculationParameter("thickness", new BigDecimal("0.15"), "m",
                        "AI_ASSUMPTION", false, true)), false);
        assertEquals(CalculationStatus.NEEDS_INPUT, rejected.calculationResult().status());
        assertEquals(null, rejected.calculationPlan().inputs().get(1).value());
        assertEquals("USER_REJECTED_ASSUMPTION", rejected.calculationPlan().inputs().get(1).evidence());

        List<CalculationParameter> actualValue = List.of(
                new CalculationParameter("area", new BigDecimal("45"), "m2", "CUSTOMER_EMAIL", true),
                new CalculationParameter("thickness", new BigDecimal("0.2"), "m",
                        "USER_OVERRIDE", true, false));
        DraftQuoteSnapshot.QuoteLineSnapshot awaitingTextAssumptionReview =
                editor.apply(rejected, actualValue, false);
        DraftQuoteSnapshot.QuoteLineSnapshot withActualValue =
                editor.apply(awaitingTextAssumptionReview, actualValue, true);
        assertEquals(CalculationStatus.VALID, withActualValue.calculationResult().status());
        assertEquals(0, new BigDecimal("9.0").compareTo(withActualValue.requiredQuantity().value()));
        assertEquals(InputSource.USER_OVERRIDE, withActualValue.calculationPlan().inputs().get(1).source());
    }

    @Test
    void contractorCanExplicitlyConfirmAnEstimateUsingTheSameNumericValue() {
        DraftQuoteLineEditor editor = new DraftQuoteLineEditor();
        DraftQuoteSnapshot.QuoteLineSnapshot estimated = editor.apply(missingThicknessLine(), List.of(
                new CalculationParameter("area", new BigDecimal("45"), "m2", "CUSTOMER_EMAIL", true),
                new CalculationParameter("thickness", new BigDecimal("0.15"), "m",
                        "AI_ASSUMPTION", false)), false);

        DraftQuoteSnapshot.QuoteLineSnapshot confirmed = editor.apply(estimated, List.of(
                new CalculationParameter("area", new BigDecimal("45"), "m2", "CUSTOMER_EMAIL", true),
                new CalculationParameter("thickness", new BigDecimal("0.15"), "m",
                        "USER_OVERRIDE", true)), true);

        CalculationInput thickness = confirmed.calculationPlan().inputs().stream()
                .filter(input -> input.id().equals("thickness")).findFirst().orElseThrow();
        assertEquals(InputSource.USER_OVERRIDE, thickness.source());
        assertEquals(true, thickness.approved());
        assertEquals(CalculationStatus.VALID, confirmed.calculationResult().status());
    }

    @Test
    void approvingEstimateResolvesSoftReviewReasonsAndAllowsInclusionWithChangedInput() {
        DraftQuoteSnapshot.QuoteLineSnapshot original = missingThicknessLine();
        CalculationPlan plan = new CalculationPlan(
                original.calculationPlan().inputs(), original.calculationPlan().steps(),
                original.calculationPlan().outputReference(),
                List.of("Az elszámolási mód AI-javaslatát nem támasztja alá ellenőrizhető szövegrész.",
                        "A helyi javítások felülete nincs megadva, ezért a területmennyiség nem számítható ki.",
                        "Kézi ellenőrzés szükséges.",
                        "AI-javaslat, kivitelezői ellenőrzés szükséges: vastagság"));
        DraftQuoteSnapshot.QuoteLineSnapshot line = withPlan(original, plan);
        List<CalculationParameter> parameters = List.of(
                new CalculationParameter("area", new BigDecimal("45"), "m2", "CUSTOMER_EMAIL", true),
                new CalculationParameter("thickness", new BigDecimal("0.15"), "m", "AI_ASSUMPTION", false));
        DraftQuoteLineEditor editor = new DraftQuoteLineEditor();

        DraftQuoteSnapshot.QuoteLineSnapshot estimate = editor.apply(line, parameters, false);
        assertEquals(CalculationStatus.ESTIMATE, estimate.calculationResult().status());

        DraftQuoteSnapshot.QuoteLineSnapshot approved = editor.apply(
                estimate, List.of(
                        new CalculationParameter("area", new BigDecimal("45"), "m2", "CUSTOMER_EMAIL", true),
                        new CalculationParameter("thickness", new BigDecimal("0.20"), "m",
                                "USER_OVERRIDE", true)), true);
        assertEquals(CalculationStatus.VALID, approved.calculationResult().status());
        assertTrue(approved.calculationPlan().reviewReasons().isEmpty());
        assertTrue(approved.assumptionsApproved());
        assertEquals(0, new BigDecimal("9.0").compareTo(approved.requiredQuantity().value()));

        DraftQuoteSnapshot snapshot = new DraftQuoteSnapshot(
                DraftQuoteSnapshot.CURRENT_SCHEMA_VERSION, null,
                List.of(new DraftQuoteSnapshot.QuoteWorkSnapshot(
                        "work-base", "Zúzottkő terítés", InputSource.CUSTOMER_EMAIL,
                        null, null, SettlementMode.MATERIAL_AND_LABOR,
                        WorkRecognitionStatus.MAPPED, null, null, null, true,
                        List.of(), List.of(), List.of(), List.of())),
                List.of(approved));
        QuoteCoverageService coverage = new QuoteCoverageService(new ObjectMapper().findAndRegisterModules());
        List<CoverageDecision> decisions = coverage.setDecision(
                List.of(), "work-base", CoverageStatus.INCLUDED,
                approved.lineItemId(), snapshot);

        assertEquals(CoverageStatus.INCLUDED,
                coverage.evaluate(snapshot, decisions).getFirst().status());
    }

    @Test
    void changingSettlementModeUpdatesChargeabilityAndMaterialProcurement() {
        DraftQuoteLineEditor editor = new DraftQuoteLineEditor();
        DraftQuoteSnapshot.QuoteLineSnapshot line = editor.apply(missingThicknessLine(), List.of(
                new CalculationParameter("area", new BigDecimal("45"), "m2", "CUSTOMER_EMAIL", true),
                new CalculationParameter("thickness", new BigDecimal("0.15"), "m",
                        "AI_ASSUMPTION", true)), true);

        DraftQuoteSnapshot.QuoteLineSnapshot laborOnly =
                editor.applySettlementMode(line, SettlementMode.LABOR_ONLY);
        assertEquals(SettlementMode.LABOR_ONLY, laborOnly.settlementMode());
        assertFalse(laborOnly.chargeable());
        assertEquals(0, BigDecimal.ZERO.compareTo(
                laborOnly.requirements().getFirst().customerChargeQuantity().value()));
        assertEquals(0, new BigDecimal("6.75").compareTo(
                laborOnly.procurementQuantity().value()));

        DraftQuoteSnapshot.QuoteLineSnapshot customerSupplied =
                editor.applySettlementMode(laborOnly, SettlementMode.CUSTOMER_SUPPLIED_MATERIAL);
        assertEquals(0, BigDecimal.ZERO.compareTo(customerSupplied.procurementQuantity().value()));

        DraftQuoteSnapshot.QuoteLineSnapshot materialAndLabor =
                editor.applySettlementMode(customerSupplied, SettlementMode.MATERIAL_AND_LABOR);
        assertTrue(materialAndLabor.chargeable());
        assertEquals(0, new BigDecimal("6.75").compareTo(
                materialAndLabor.requirements().getFirst().customerChargeQuantity().value()));
    }

    @Test
    void unspecifiedSettlementClearsDerivedPricingAndPreventsQuantityOverrides() {
        DraftQuoteLineEditor editor = new DraftQuoteLineEditor();
        DraftQuoteSnapshot.QuoteLineSnapshot priced = editor.apply(missingThicknessLine(), List.of(
                new CalculationParameter("area", new BigDecimal("45"), "m2", "CUSTOMER_EMAIL", true),
                new CalculationParameter("thickness", new BigDecimal("0.15"), "m",
                        "USER_OVERRIDE", true)), true);

        DraftQuoteSnapshot.QuoteLineSnapshot unresolved =
                editor.applySettlementMode(priced, SettlementMode.UNSPECIFIED);

        assertEquals(CalculationStatus.NEEDS_REVIEW, unresolved.calculationResult().status());
        assertFalse(unresolved.chargeable());
        assertNull(unresolved.requiredQuantity());
        assertNull(unresolved.procurementQuantity());
        assertNull(unresolved.customerChargeQuantity());
        assertNull(unresolved.netLineTotal());
        assertTrue(unresolved.requirements().stream().allMatch(requirement ->
                requirement.requiredQuantity() == null
                        && requirement.procurementQuantity() == null
                        && requirement.customerChargeQuantity() == null));
        assertThrows(IllegalArgumentException.class,
                () -> editor.applyManualQuantityOverride(unresolved, new BigDecimal("10")));
    }

    @Test
    void approvalDoesNotHideMissingInputsOrInvalidCalculationPlans() {
        DraftQuoteSnapshot.QuoteLineSnapshot original = missingThicknessLine();
        DraftQuoteLineEditor editor = new DraftQuoteLineEditor();
        DraftQuoteSnapshot.QuoteLineSnapshot missingInput = editor.apply(original, List.of(
                new CalculationParameter("area", new BigDecimal("45"), "m2", "CUSTOMER_EMAIL", true),
                new CalculationParameter("thickness", null, "m", "AI_ASSUMPTION", false)), true);
        assertEquals(CalculationStatus.NEEDS_INPUT, missingInput.calculationResult().status());
        assertNull(missingInput.requiredQuantity());

        CalculationPlan invalidPlan = new CalculationPlan(
                original.calculationPlan().inputs(),
                List.of(new CalculationStep(
                        "volume", null, List.of("area", "thickness"), "m3", null, null)),
                original.calculationPlan().outputReference(),
                List.of("A terv érvénytelen."));
        DraftQuoteSnapshot.QuoteLineSnapshot invalidCalculation = editor.apply(
                withPlan(original, invalidPlan), List.of(
                        new CalculationParameter("area", new BigDecimal("45"), "m2", "CUSTOMER_EMAIL", true),
                        new CalculationParameter("thickness", new BigDecimal("0.20"), "m",
                                "USER_OVERRIDE", true)), true);
        assertEquals(CalculationStatus.INVALID, invalidCalculation.calculationResult().status());
        assertNull(invalidCalculation.requiredQuantity());
    }

    @Test
    void providingClarificationResolvesOnlyItsMatchingTextAssumption() {
        DraftQuoteSnapshot.QuoteLineSnapshot line = missingThicknessLine();
        String resolvedReason = "A rétegvastagság hiányzik.";
        CalculationPlan plan = new CalculationPlan(
                line.calculationPlan().inputs(), line.calculationPlan().steps(),
                line.calculationPlan().outputReference(),
                List.of("Hiányzó paraméter: " + resolvedReason,
                        "AI-javaslat, kivitelezői ellenőrzés szükséges: vastagság"));
        List<CalculationParameter> parameters = List.of(
                new CalculationParameter("area", new BigDecimal("45"), "m2", "CUSTOMER_EMAIL", true),
                new CalculationParameter("thickness", new BigDecimal("0.20"), "m", "USER_OVERRIDE", true));
        DraftQuoteLineEditor editor = new DraftQuoteLineEditor();

        DraftQuoteSnapshot.QuoteLineSnapshot resolved = editor.applyClarification(
                withAssumptions(withPlan(line, plan), List.of(resolvedReason)),
                parameters, false, "thickness", resolvedReason);

        assertEquals(List.of(), resolved.assumptions());
        assertEquals(List.of(), resolved.calculationPlan().reviewReasons());
        assertEquals(CalculationStatus.VALID, resolved.calculationResult().status());

        DraftQuoteSnapshot.QuoteLineSnapshot withIndependentAssumption = editor.applyClarification(
                withAssumptions(withPlan(line, plan), List.of(
                        resolvedReason, "A fugázás méretét helyszínen ellenőrizni kell.")),
                parameters, false, "thickness", resolvedReason);

        assertEquals(List.of("A fugázás méretét helyszínen ellenőrizni kell."),
                withIndependentAssumption.assumptions());
        assertEquals(CalculationStatus.ESTIMATE, withIndependentAssumption.calculationResult().status());
    }

    @Test
    void repairsAnUnambiguousOutputReferenceOnAnExistingDraftWhenValuesAreSaved() {
        DraftQuoteSnapshot.QuoteLineSnapshot line = missingThicknessLine();
        CalculationPlan brokenPlan = new CalculationPlan(
                line.calculationPlan().inputs(), line.calculationPlan().steps(),
                "missing-result", line.calculationPlan().reviewReasons());

        DraftQuoteSnapshot.QuoteLineSnapshot edited = new DraftQuoteLineEditor().apply(
                withPlan(line, brokenPlan), List.of(
                        new CalculationParameter("area", new BigDecimal("45"), "m2", "CUSTOMER_EMAIL", true),
                        new CalculationParameter("thickness", new BigDecimal("0.15"), "m",
                                "USER_OVERRIDE", true)), false);

        assertEquals("volume", edited.calculationPlan().outputReference());
        assertEquals(CalculationStatus.ESTIMATE, edited.calculationResult().status());
        assertEquals(0, new BigDecimal("6.75").compareTo(edited.customerChargeQuantity().value()));
    }

    @Test
    void manualQuantityCanReplaceAnInvalidCalculationPlan() {
        DraftQuoteSnapshot.QuoteLineSnapshot line = missingThicknessLine();
        CalculationPlan brokenPlan = new CalculationPlan(
                line.calculationPlan().inputs(), line.calculationPlan().steps(),
                "missing-result", line.calculationPlan().reviewReasons());

        DraftQuoteSnapshot.QuoteLineSnapshot edited = new DraftQuoteLineEditor()
                .applyManualQuantityOverride(withPlan(line, brokenPlan), new BigDecimal("14"));

        assertEquals(CalculationStatus.VALID, edited.calculationResult().status());
        assertEquals("manualDirect", edited.calculationPlan().outputReference());
        assertEquals(0, new BigDecimal("14").compareTo(edited.customerChargeQuantity().value()));
        assertEquals(0, new BigDecimal("14").compareTo(
                edited.requirements().getFirst().customerChargeQuantity().value()));
        assertEquals(InputSource.USER_OVERRIDE, edited.calculationPlan().inputs().getFirst().source());
        assertEquals(true, edited.explanation().contains("kézzel adtad meg"));
    }

    @Test
    void manualQuantityDoesNotChargeNonChargeableOtherRequirements() {
        DraftQuoteSnapshot.QuoteLineSnapshot line = missingThicknessLine();
        DraftQuoteSnapshot.RequirementSnapshot otherRequirement =
                new DraftQuoteSnapshot.RequirementSnapshot(
                        "req-other", ChargeComponent.OTHER, null, null, null,
                        new BigDecimal("1000"), null);
        DraftQuoteSnapshot.QuoteLineSnapshot nonChargeable = new DraftQuoteSnapshot.QuoteLineSnapshot(
                line.lineItemId(), line.workId(), line.catalogItemId(), line.catalogItem(),
                line.settlementMode(), List.of(otherRequirement), line.calculationPlan(),
                line.calculationResult(), line.requiredQuantity(), line.procurementQuantity(),
                line.customerChargeQuantity(), line.userOverrideQuantity(), line.assumptionsApproved(),
                line.approvedFingerprint(), line.explanation(), line.netLineTotal(), false,
                line.procurementPackageCount(), line.assumptions(), line.procurementOutputReference(),
                line.procurementPackageCountReference(), line.manualNetUnitPrice(),
                line.manualPriceReason(), line.userOverrideLine());

        DraftQuoteSnapshot.QuoteLineSnapshot edited =
                new DraftQuoteLineEditor().applyManualQuantityOverride(nonChargeable, new BigDecimal("14"));

        assertEquals(0, BigDecimal.ZERO.compareTo(
                edited.requirements().getFirst().customerChargeQuantity().value()));
    }

    @Test
    void resolvingCalculationInputDoesNotPriceLineWithUnspecifiedSettlement() {
        DraftQuoteLineEditor editor = new DraftQuoteLineEditor();
        DraftQuoteSnapshot.QuoteLineSnapshot unresolved = editor.applySettlementMode(
                missingThicknessLine(), SettlementMode.UNSPECIFIED);

        DraftQuoteSnapshot.QuoteLineSnapshot edited = editor.applyClarification(
                unresolved,
                List.of(new CalculationParameter("area", new BigDecimal("45"), "m2", "CUSTOMER_EMAIL", true),
                        new CalculationParameter("thickness", new BigDecimal("0.20"), "m",
                                "USER_OVERRIDE", true)),
                true, "thickness", "A rétegvastagság hiányzik.");

        assertEquals(new BigDecimal("0.20"), edited.calculationPlan().inputs().get(1).value());
        assertEquals(CalculationStatus.NEEDS_REVIEW, edited.calculationResult().status());
        assertNull(edited.requiredQuantity());
        assertNull(edited.procurementQuantity());
        assertNull(edited.customerChargeQuantity());
        assertNull(edited.netLineTotal());
        assertFalse(edited.chargeable());
        assertNull(edited.requirements().getFirst().requiredQuantity());
        assertNull(edited.requirements().getFirst().customerChargeQuantity());
    }

    private DraftQuoteSnapshot.QuoteLineSnapshot missingThicknessLine() {
        CatalogCalculationConfig config = new CatalogCalculationConfig(
                Set.of(CalculationOperation.VOLUME), Map.of(),
                Map.of("thickness", new CatalogParameterConstraint(
                        "m", true, new BigDecimal("0.10"), new BigDecimal("0.30"))),
                null, null);
        CalculationPlan plan = new CalculationPlan(
                List.of(
                        new CalculationInput("area", new BigDecimal("45"), "m2",
                                InputSource.CUSTOMER_EMAIL, true, "45 m2"),
                        new CalculationInput("thickness", null, "m", InputSource.AI_ASSUMPTION, false)),
                List.of(new CalculationStep(
                        "volume", CalculationOperation.VOLUME,
                        List.of("area", "thickness"), "m3", null, null)),
                "volume", List.of("AI-javaslat, kivitelezői ellenőrzés szükséges: vastagság"));
        return new DraftQuoteSnapshot.QuoteLineSnapshot(
                "line-base", "work-base", 7L,
                new DraftQuoteSnapshot.CatalogItemSnapshot(
                        "Zúzottkő", "m3", CatalogItemType.MATERIAL,
                        new BigDecimal("5000"), new BigDecimal("3000"), null, config),
                SettlementMode.MATERIAL_AND_LABOR,
                List.of(new DraftQuoteSnapshot.RequirementSnapshot(
                        "req-material", ChargeComponent.MATERIAL, null, null, null,
                        new BigDecimal("3000"), null)),
                plan,
                new CalculationResult(CalculationStatus.NEEDS_INPUT, null, List.of(), List.of()),
                null, null, null, null, false, null,
                "Mennyiség × rétegvastagság", null, true, null,
                List.of("Rétegvastagság ellenőrzése szükséges"));
    }

    private DraftQuoteSnapshot.QuoteLineSnapshot withPlan(
            DraftQuoteSnapshot.QuoteLineSnapshot line, CalculationPlan plan) {
        return new DraftQuoteSnapshot.QuoteLineSnapshot(
                line.lineItemId(), line.workId(), line.catalogItemId(), line.catalogItem(),
                line.settlementMode(), line.requirements(), plan, line.calculationResult(),
                line.requiredQuantity(), line.procurementQuantity(), line.customerChargeQuantity(),
                line.userOverrideQuantity(), line.assumptionsApproved(), line.approvedFingerprint(),
                line.explanation(), line.netLineTotal(), line.chargeable(), line.procurementPackageCount(),
                line.assumptions(), line.procurementOutputReference(),
                line.procurementPackageCountReference(), line.manualNetUnitPrice(),
                line.manualPriceReason(), line.userOverrideLine());
    }

    private DraftQuoteSnapshot.QuoteLineSnapshot withAssumptions(
            DraftQuoteSnapshot.QuoteLineSnapshot line, List<String> assumptions) {
        return new DraftQuoteSnapshot.QuoteLineSnapshot(
                line.lineItemId(), line.workId(), line.catalogItemId(), line.catalogItem(),
                line.settlementMode(), line.requirements(), line.calculationPlan(), line.calculationResult(),
                line.requiredQuantity(), line.procurementQuantity(), line.customerChargeQuantity(),
                line.userOverrideQuantity(), line.assumptionsApproved(), line.approvedFingerprint(),
                line.explanation(), line.netLineTotal(), line.chargeable(), line.procurementPackageCount(),
                assumptions, line.procurementOutputReference(), line.procurementPackageCountReference(),
                line.manualNetUnitPrice(), line.manualPriceReason(), line.userOverrideLine());
    }
}
