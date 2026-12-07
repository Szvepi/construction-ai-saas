package com.buildassist.calculation;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

public final class StandardCalculationInference {

    public static final String CEILING_AREA_FROM_ROOM_AREA = "STANDARD_CEILING_AREA_FROM_ROOM_AREA";

    private StandardCalculationInference() {
    }

    public static boolean isValid(CalculationInput inferred, List<CalculationInput> inputs) {
        if (inferred == null
                || inferred.source() != InputSource.AI_INFERENCE
                || !inferred.approved()
                || !CEILING_AREA_FROM_ROOM_AREA.equals(inferred.evidence())
                || !"ceilingarea".equals(normalizeId(inferred.id()))
                || inferred.value() == null
                || !isSquareMeter(inferred.unit())
                || inputs == null) {
            return false;
        }
        return inputs.stream()
                .filter(Objects::nonNull)
                .filter(StandardCalculationInference::isRoomArea)
                .filter(input -> input.value() != null && input.approved())
                .filter(input -> input.evidence() != null && !input.evidence().isBlank())
                .anyMatch(input -> hasSameArea(input, inferred));
    }

    private static boolean isRoomArea(CalculationInput input) {
        String id = normalizeId(input.id());
        return ("area".equals(id) || "floorarea".equals(id) || "roomarea".equals(id))
                && (input.source() == InputSource.CUSTOMER_EMAIL
                || input.source() == InputSource.CUSTOMER_SUPPLEMENT);
    }

    private static boolean hasSameArea(CalculationInput source, CalculationInput inferred) {
        try {
            Quantity sourceQuantity = new Quantity(
                    source.value(), QuantityUnit.fromCode(source.unit()));
            Quantity inferredQuantity = new Quantity(
                    inferred.value(), QuantityUnit.fromCode(inferred.unit()));
            return sourceQuantity.convertTo(QuantityUnit.SQUARE_METER).value()
                    .compareTo(inferredQuantity.convertTo(QuantityUnit.SQUARE_METER).value()) == 0;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private static boolean isSquareMeter(String unit) {
        try {
            return QuantityUnit.fromCode(unit) == QuantityUnit.SQUARE_METER;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private static String normalizeId(String id) {
        return id == null ? "" : id.replaceAll("[^A-Za-z0-9]", "").toLowerCase(Locale.ROOT);
    }
}
