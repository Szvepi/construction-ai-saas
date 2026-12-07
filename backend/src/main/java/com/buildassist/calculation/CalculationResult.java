package com.buildassist.calculation;

import java.util.List;

public record CalculationResult(
        CalculationStatus status,
        Quantity quantity,
        List<CalculationIssue> issues,
        List<CalculationTraceEntry> trace) {

    public CalculationResult {
        issues = List.copyOf(issues);
        trace = List.copyOf(trace);
        if (status != CalculationStatus.VALID && status != CalculationStatus.ESTIMATE && quantity != null) {
            throw new IllegalArgumentException("Mennyiséget csak érvényes számítás vagy becslés tartalmazhat.");
        }
    }
}
