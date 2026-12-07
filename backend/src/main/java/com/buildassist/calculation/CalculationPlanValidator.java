package com.buildassist.calculation;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

public final class CalculationPlanValidator {

    public static final int MAX_INPUTS = 64;
    public static final int MAX_STEPS = 32;
    public static final int MAX_OPERANDS = 8;
    public static final int MAX_ID_LENGTH = 80;
    public static final int MAX_SCALE = 12;

    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,79}");

    public CalculationPlan normalizeUnambiguousOutputReference(CalculationPlan plan) {
        if (plan == null || plan.inputs() == null || plan.steps() == null) {
            return plan;
        }

        Set<String> availableReferences = new HashSet<>();
        plan.inputs().stream()
                .filter(input -> input != null)
                .map(CalculationInput::id)
                .filter(this::isSafeId)
                .forEach(availableReferences::add);
        plan.steps().stream()
                .filter(step -> step != null)
                .map(CalculationStep::id)
                .filter(this::isSafeId)
                .forEach(availableReferences::add);
        if (plan.outputReference() != null && availableReferences.contains(plan.outputReference())) {
            return plan;
        }

        Set<String> consumedSteps = new HashSet<>();
        plan.steps().stream()
                .filter(step -> step != null && step.operands() != null)
                .flatMap(step -> step.operands().stream())
                .filter(java.util.Objects::nonNull)
                .forEach(consumedSteps::add);
        List<String> terminalSteps = plan.steps().stream()
                .filter(step -> step != null && isSafeId(step.id()))
                .map(CalculationStep::id)
                .filter(id -> !consumedSteps.contains(id))
                .distinct()
                .toList();

        String resolvedReference = null;
        if (terminalSteps.size() == 1) {
            resolvedReference = terminalSteps.getFirst();
        } else if (plan.steps().isEmpty()) {
            List<String> inputIds = plan.inputs().stream()
                    .filter(input -> input != null && isSafeId(input.id()))
                    .map(CalculationInput::id)
                    .distinct()
                    .toList();
            if (inputIds.size() == 1) {
                resolvedReference = inputIds.getFirst();
            }
        }
        if (resolvedReference == null) {
            return plan;
        }
        return new CalculationPlan(plan.inputs(), plan.steps(), resolvedReference, plan.reviewReasons());
    }

    public List<CalculationIssue> validate(CalculationPlan plan) {
        List<CalculationIssue> issues = new ArrayList<>();
        if (plan == null) {
            return List.of(new CalculationIssue("PLAN_REQUIRED", "A számítási terv megadása kötelező.", null));
        }
        if (plan.inputs() == null) {
            issues.add(new CalculationIssue("INPUTS_REQUIRED", "A számítási bemenetek hiányoznak.", null));
            return List.copyOf(issues);
        }
        if (plan.steps() == null) {
            issues.add(new CalculationIssue("STEPS_REQUIRED", "A számítási lépések hiányoznak.", null));
            return List.copyOf(issues);
        }
        if (plan.inputs().size() > MAX_INPUTS) {
            issues.add(new CalculationIssue("TOO_MANY_INPUTS", "A számítási terv túl sok bemenetet tartalmaz.", null));
        }
        if (plan.steps().size() > MAX_STEPS) {
            issues.add(new CalculationIssue("TOO_MANY_STEPS", "A számítási terv túl sok lépést tartalmaz.", null));
        }

        Set<String> availableReferences = new HashSet<>();
        for (CalculationInput input : plan.inputs()) {
            if (input == null) {
                issues.add(new CalculationIssue("INVALID_INPUT", "A számítási bemenet hiányos.", null));
                continue;
            }
            validateId(input.id(), "input", issues);
            if (input.id() != null && !availableReferences.add(input.id())) {
                issues.add(new CalculationIssue("DUPLICATE_REFERENCE", "A bemenetazonosítóknak egyedinek kell lenniük.", input.id()));
            }
            if (input.unit() == null || input.unit().isBlank()) {
                issues.add(new CalculationIssue("UNIT_REQUIRED", "A bemenet mértékegysége hiányzik.", input.id()));
            } else {
                try {
                    QuantityUnit.fromCode(input.unit());
                } catch (IllegalArgumentException exception) {
                    issues.add(new CalculationIssue("UNKNOWN_UNIT", exception.getMessage(), input.id()));
                }
            }
            if (input.value() != null) {
                try {
                    new Quantity(input.value(), QuantityUnit.fromCode(input.unit()));
                    if (input.value().signum() < 0) {
                        issues.add(new CalculationIssue("NEGATIVE_INPUT", "A mennyiség nem lehet negatív.", input.id()));
                    }
                } catch (IllegalArgumentException exception) {
                    if (!"UNKNOWN_UNIT".equals(lastIssueCode(issues, input.id()))) {
                        issues.add(new CalculationIssue("INVALID_NUMBER", "A bemeneti mennyiség érvénytelen.", input.id()));
                    }
                }
            }
            if (input.source() == null) {
                issues.add(new CalculationIssue("SOURCE_REQUIRED", "A bemenet forrása hiányzik.", input.id()));
            }
        }

        for (CalculationStep step : plan.steps()) {
            if (step == null) {
                issues.add(new CalculationIssue("INVALID_STEP", "A számítási lépés hiányos.", null));
                continue;
            }
            validateId(step.id(), "step", issues);
            if (step.id() != null && !availableReferences.add(step.id())) {
                issues.add(new CalculationIssue("DUPLICATE_REFERENCE", "A bemenet- és lépésazonosítóknak egyedinek kell lenniük.", step.id()));
            }
            if (step.operation() == null) {
                issues.add(new CalculationIssue("OPERATION_REQUIRED", "A számítási művelet hiányzik.", step.id()));
            }
            if (step.operands() == null || step.operands().isEmpty() || step.operands().size() > MAX_OPERANDS) {
                issues.add(new CalculationIssue("INVALID_OPERANDS", "Egy lépéshez 1–8 operandus szükséges.", step.id()));
            } else {
                for (String operand : step.operands()) {
                    if (operand == null || !SAFE_ID.matcher(operand).matches()) {
                        issues.add(new CalculationIssue("INVALID_REFERENCE", "Az operandus hivatkozása érvénytelen.", step.id()));
                    } else if (!availableReferences.contains(operand)) {
                        issues.add(new CalculationIssue(
                                "FORWARD_OR_UNKNOWN_REFERENCE",
                                "A lépés csak bemenetre vagy korábbi számítási lépésre hivatkozhat.",
                                operand));
                    }
                }
            }
            if (step.outputUnit() != null) {
                try {
                    QuantityUnit.fromCode(step.outputUnit());
                } catch (IllegalArgumentException exception) {
                    issues.add(new CalculationIssue("UNKNOWN_OUTPUT_UNIT", exception.getMessage(), step.id()));
                }
            }
            if (step.scale() != null && (step.scale() < 0 || step.scale() > MAX_SCALE)) {
                issues.add(new CalculationIssue("INVALID_SCALE", "A kerekítési pontosság 0 és 12 közé essen.", step.id()));
            }
            if (step.operation() == CalculationOperation.ROUND
                    && step.roundingMode() == null) {
                issues.add(new CalculationIssue("ROUNDING_MODE_REQUIRED", "A kerekítési mód megadása kötelező.", step.id()));
            }
            if (step.operation() != CalculationOperation.ROUND && step.roundingMode() != null) {
                issues.add(new CalculationIssue("UNEXPECTED_ROUNDING_MODE", "Kerekítési mód csak kerekítési műveletnél adható meg.", step.id()));
            }
            if (step.operation() != CalculationOperation.ROUND && step.scale() != null) {
                issues.add(new CalculationIssue("UNEXPECTED_SCALE", "Kerekítési pontosság csak kerekítési műveletnél adható meg.", step.id()));
            }
        }

        if (plan.outputReference() == null || !availableReferences.contains(plan.outputReference())) {
            issues.add(new CalculationIssue("INVALID_OUTPUT_REFERENCE",
                    "A számítás eredményének egy bemenetre vagy korábbi lépésre kell hivatkoznia.",
                    plan.outputReference()));
        }
        return List.copyOf(issues);
    }

    private void validateId(String id, String kind, List<CalculationIssue> issues) {
        if (id == null || !SAFE_ID.matcher(id).matches() || id.length() > MAX_ID_LENGTH) {
            String label = "input".equals(kind) ? "bemenet" : "lépés";
            issues.add(new CalculationIssue("INVALID_ID", "A(z) " + label + " azonosítója érvénytelen.", id));
        }
    }

    private boolean isSafeId(String id) {
        return id != null && SAFE_ID.matcher(id).matches();
    }

    private String lastIssueCode(List<CalculationIssue> issues, String reference) {
        for (int index = issues.size() - 1; index >= 0; index--) {
            CalculationIssue issue = issues.get(index);
            if (java.util.Objects.equals(issue.reference(), reference)) {
                return issue.code();
            }
        }
        return null;
    }
}
