package com.buildassist.calculation;

import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CalculationPlanValidatorTest {

    @Test
    void invalidOutputReferenceHasHungarianUserMessage() {
        CalculationPlan plan = new CalculationPlan(List.of(), List.of(), "missing", List.of());

        CalculationIssue issue = new CalculationPlanValidator().validate(plan).stream()
                .filter(candidate -> "INVALID_OUTPUT_REFERENCE".equals(candidate.code()))
                .findFirst()
                .orElseThrow();

        assertEquals(
                "A számítás eredményének egy bemenetre vagy korábbi lépésre kell hivatkoznia.",
                issue.message());
    }

    @Test
    void repairsInvalidOutputReferenceWhenThereIsOneTerminalStep() {
        CalculationPlan plan = new CalculationPlan(
                List.of(new CalculationInput("area", null, "m2", InputSource.USER_OVERRIDE, true)),
                List.of(new CalculationStep(
                        "result", CalculationOperation.DIRECT, List.of("area"), "m2", null, null)),
                "missing",
                List.of());

        CalculationPlan normalized = new CalculationPlanValidator()
                .normalizeUnambiguousOutputReference(plan);

        assertEquals("result", normalized.outputReference());
        assertEquals(List.of(), new CalculationPlanValidator().validate(normalized));
    }

    @Test
    void repairsInvalidOutputReferenceToOnlyInputWhenThereAreNoSteps() {
        CalculationPlan plan = new CalculationPlan(
                List.of(new CalculationInput("area", null, "m2", InputSource.USER_OVERRIDE, true)),
                List.of(),
                "missing",
                List.of());

        CalculationPlan normalized = new CalculationPlanValidator()
                .normalizeUnambiguousOutputReference(plan);

        assertEquals("area", normalized.outputReference());
        assertEquals(List.of(), new CalculationPlanValidator().validate(normalized));
    }

    @Test
    void leavesAmbiguousInvalidOutputReferenceForValidation() {
        CalculationPlan plan = new CalculationPlan(
                List.of(
                        new CalculationInput("area", null, "m2", InputSource.USER_OVERRIDE, true),
                        new CalculationInput("height", null, "m", InputSource.USER_OVERRIDE, true)),
                List.of(),
                "missing",
                List.of());

        CalculationPlan normalized = new CalculationPlanValidator()
                .normalizeUnambiguousOutputReference(plan);

        assertEquals("missing", normalized.outputReference());
        assertNotEquals(List.of(), new CalculationPlanValidator().validate(normalized));
    }

    @Test
    void rejectsSelfReferencesAsUnknownOrForwardReferences() {
        CalculationPlan plan = new CalculationPlan(
                List.of(new CalculationInput("area", null, "m2", InputSource.USER_OVERRIDE, true)),
                List.of(new CalculationStep("result", CalculationOperation.ADD,
                        List.of("area", "result"))),
                "result", List.of());

        List<CalculationIssue> issues = new CalculationPlanValidator().validate(plan);

        assertTrue(issues.stream().anyMatch(issue ->
                "FORWARD_OR_UNKNOWN_REFERENCE".equals(issue.code())
                        && "result".equals(issue.reference())));
    }
}
