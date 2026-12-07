package com.buildassist.calculation;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

public final class CatalogCalculationConfigValidator {

    private static final int MAX_PARAMETERS = 32;
    private static final Pattern PARAMETER_ID = Pattern.compile("[A-Za-z][A-Za-z0-9._:-]{0,79}");

    public List<String> validate(CatalogCalculationConfig config) {
        if (config == null) {
            return List.of();
        }
        List<String> errors = new ArrayList<>();
        if (config.allowedCalculations().size() > CalculationOperation.values().length) {
            errors.add("Túl sok engedélyezett számítási művelet van megadva.");
        }
        if (config.defaultParameters().size() > MAX_PARAMETERS
                || config.parameterConstraints().size() > MAX_PARAMETERS) {
            errors.add("Egy katalógusbeállítás legfeljebb 32 paramétert tartalmazhat.");
        }
        if (config.materialAllowancePercent() != null
                && (config.materialAllowancePercent().signum() < 0
                || config.materialAllowancePercent().compareTo(new BigDecimal("100")) > 0)) {
            errors.add("Az anyagráhagyás 0 és 100 százalék közé essen.");
        }
        if (config.roundingPolicy() != null) {
            if (config.roundingPolicy().scale() < 0 || config.roundingPolicy().scale() > 6) {
                errors.add("A mennyiség kerekítési pontossága 0 és 6 közé essen.");
            }
            if (config.roundingPolicy().mode() == null) {
                errors.add("Kerekítési szabály megadásakor a kerekítési módot is meg kell adni.");
            }
        }

        validateParameterNames(config.defaultParameters(), "alapértelmezett", errors);
        validateParameterNames(config.parameterConstraints(), "korlátozási", errors);
        config.defaultParameters().forEach((name, value) -> validateDefault(name, value, config, errors));
        config.parameterConstraints().forEach((name, constraint) ->
                validateConstraint(name, constraint, errors));
        return List.copyOf(errors);
    }

    private void validateParameterNames(Map<String, ?> values, String kind, List<String> errors) {
        values.keySet().stream()
                .filter(name -> name == null || !PARAMETER_ID.matcher(name).matches())
                .forEach(name -> errors.add("Érvénytelen " + kind + " paraméternév: " + name));
    }

    private void validateDefault(
            String name, CatalogParameterDefault value, CatalogCalculationConfig config, List<String> errors) {
        if (value == null || value.value() == null || value.source() == null) {
            errors.add("A(z) " + name + " alapértelmezett paraméterhez érték és forrás szükséges.");
            return;
        }
        validateUnit(value.unit(), "A(z) " + name + " alapértelmezett paraméter", errors);
        if (value.source() != InputSource.CATALOG_DEFAULT && value.source() != InputSource.CONTRACTOR_PROFILE) {
            errors.add("A(z) " + name + " alapértelmezett értékének a katalógusból vagy a vállalkozói profilból kell származnia.");
        }
        if (value.value().signum() < 0) {
            errors.add("A(z) " + name + " alapértelmezett értéke nem lehet negatív.");
        }
        validateQuantity(value.value(), value.unit(), "A(z) " + name + " alapértelmezett paraméter", errors);
        CatalogParameterConstraint constraint = config.parameterConstraints().get(name);
        if (constraint != null) {
            if (!Objects.equals(value.unit(), constraint.unit())) {
                errors.add("A(z) " + name + " alapértelmezett értékének és korlátozásának azonos mértékegységet kell használnia.");
            }
            if (constraint.minimum() != null && value.value().compareTo(constraint.minimum()) < 0) {
                errors.add("A(z) " + name + " alapértelmezett értéke kisebb a megengedett minimumnál.");
            }
            if (constraint.maximum() != null && value.value().compareTo(constraint.maximum()) > 0) {
                errors.add("A(z) " + name + " alapértelmezett értéke nagyobb a megengedett maximumnál.");
            }
        }
    }

    private void validateConstraint(
            String name, CatalogParameterConstraint constraint, List<String> errors) {
        if (constraint == null) {
            errors.add("A(z) " + name + " paraméterkorlátozása hiányzik.");
            return;
        }
        validateUnit(constraint.unit(), "A(z) " + name + " paraméterkorlátozása", errors);
        if (constraint.minimum() != null && constraint.minimum().signum() < 0) {
            errors.add("A(z) " + name + " paraméter minimális értéke nem lehet negatív.");
        }
        if (constraint.maximum() != null && constraint.maximum().signum() < 0) {
            errors.add("A(z) " + name + " paraméter maximális értéke nem lehet negatív.");
        }
        if (constraint.minimum() != null && constraint.maximum() != null
                && constraint.minimum().compareTo(constraint.maximum()) > 0) {
            errors.add("A(z) " + name + " paraméter minimuma nem lehet nagyobb a maximumánál.");
        }
        if (constraint.minimum() != null) {
            validateQuantity(constraint.minimum(), constraint.unit(),
                    "A(z) " + name + " paraméter minimuma", errors);
        }
        if (constraint.maximum() != null) {
            validateQuantity(constraint.maximum(), constraint.unit(),
                    "A(z) " + name + " paraméter maximuma", errors);
        }
    }

    private void validateUnit(String unit, String field, List<String> errors) {
        try {
            QuantityUnit.fromCode(unit);
        } catch (IllegalArgumentException exception) {
            errors.add(field + " mértékegysége ismeretlen.");
        }
    }

    private void validateQuantity(
            BigDecimal value, String unit, String field, List<String> errors) {
        QuantityUnit quantityUnit;
        try {
            quantityUnit = QuantityUnit.fromCode(unit);
        } catch (IllegalArgumentException exception) {
            return;
        }
        try {
            new Quantity(value, quantityUnit);
        } catch (IllegalArgumentException exception) {
            errors.add(field + " értéke kívül esik a támogatott tartományon.");
        }
    }
}
