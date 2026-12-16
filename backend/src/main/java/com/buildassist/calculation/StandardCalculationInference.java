package com.buildassist.calculation;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

public final class StandardCalculationInference {

    public static final String CUSTOMER_VALUE_MATCH = "CUSTOMER_VALUE_MATCH";
    private static final String LEGACY_CEILING_AREA_FROM_ROOM_AREA =
            "STANDARD_CEILING_AREA_FROM_ROOM_AREA";

    private StandardCalculationInference() {
    }

    public static boolean isValid(CalculationInput inferred, List<CalculationInput> inputs) {
        if (inferred == null || inferred.source() != InputSource.AI_INFERENCE || !inferred.approved()
                || inferred.value() == null || inferred.unit() == null || inputs == null) {
            return false;
        }
        boolean genericMatch = CUSTOMER_VALUE_MATCH.equals(inferred.evidence());
        boolean legacyCeilingMatch = LEGACY_CEILING_AREA_FROM_ROOM_AREA.equals(inferred.evidence())
                && "ceilingarea".equals(normalizeId(inferred.id()))
                && "m2".equalsIgnoreCase(inferred.unit());
        if (!genericMatch && !legacyCeilingMatch) {
            return false;
        }
        return inputs.stream()
                .filter(Objects::nonNull)
                .filter(input -> input.source() == InputSource.CUSTOMER_EMAIL
                        || input.source() == InputSource.CUSTOMER_SUPPLEMENT)
                .filter(input -> !legacyCeilingMatch || isRoomArea(input))
                .filter(input -> input.value() != null && input.approved())
                .filter(input -> input.evidence() != null && !input.evidence().isBlank())
                .anyMatch(input -> hasSameValue(input, inferred));
    }

    private static boolean isRoomArea(CalculationInput input) {
        String id = normalizeId(input.id());
        return "area".equals(id) || "floorarea".equals(id) || "roomarea".equals(id);
    }

    private static String normalizeId(String id) {
        return id == null ? "" : id.replaceAll("[^A-Za-z0-9]", "").toLowerCase(Locale.ROOT);
    }

    private static boolean hasSameValue(CalculationInput source, CalculationInput inferred) {
        try {
            Quantity sourceQuantity = new Quantity(source.value(), QuantityUnit.fromCode(source.unit()));
            Quantity inferredQuantity = new Quantity(inferred.value(), QuantityUnit.fromCode(inferred.unit()));
            return sourceQuantity.convertTo(inferredQuantity.unit()).value()
                    .compareTo(inferredQuantity.value()) == 0;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }
}
