package com.buildassist.service;

import com.buildassist.calculation.CatalogCalculationConfig;
import com.buildassist.calculation.CatalogCalculationConfigValidator;
import com.buildassist.calculation.CatalogItemType;
import com.buildassist.calculation.QuantityUnit;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class CatalogItemValidator {

    private final CatalogCalculationConfigValidator configValidator = new CatalogCalculationConfigValidator();

    public void validate(
            String name,
            BigDecimal netSellingUnitPrice,
            String unit,
            CatalogItemType itemType,
            BigDecimal netProcurementUnitCost,
            BigDecimal estimatedOwnLaborUnitCost,
            CatalogCalculationConfig calculationConfig) {
        List<String> errors = new ArrayList<>();
        if (name == null || name.isBlank() || name.length() > 255) {
            errors.add("A katalógustétel neve kötelező, és legfeljebb 255 karakter lehet.");
        }
        validateMoney(netSellingUnitPrice, "Nettó eladási egységár", 10, errors, true);
        if (unit == null || unit.isBlank() || unit.length() > 50) {
            errors.add("A katalógustétel mértékegysége kötelező, és legfeljebb 50 karakter lehet.");
        } else {
            try {
                QuantityUnit.fromCode(unit);
            } catch (IllegalArgumentException exception) {
                errors.add("A katalógustétel mértékegysége nem támogatott.");
            }
        }
        if (itemType == null) {
            errors.add("A katalógustétel típusát meg kell adni.");
        } else {
            validateCosts(itemType, netProcurementUnitCost, estimatedOwnLaborUnitCost, errors);
        }
        errors.addAll(configValidator.validate(calculationConfig));
        if (!errors.isEmpty()) {
            throw new IllegalArgumentException(String.join(" ", errors));
        }
    }

    private void validateCosts(
            CatalogItemType itemType,
            BigDecimal procurementCost,
            BigDecimal laborCost,
            List<String> errors) {
        validateMoney(procurementCost, "Nettó beszerzési egységköltség", 12, errors, false);
        validateMoney(laborCost, "Becsült saját munkadíj-egységköltség", 12, errors, false);
        if ((itemType == CatalogItemType.LABOR || itemType == CatalogItemType.OTHER)
                && procurementCost != null) {
            errors.add("Ehhez a tételtípushoz nem adható meg anyag-beszerzési költség.");
        }
        if ((itemType == CatalogItemType.MATERIAL || itemType == CatalogItemType.OTHER)
                && laborCost != null) {
            errors.add("Ehhez a tételtípushoz nem adható meg becsült saját munkadíj-költség.");
        }
    }

    private void validateMoney(
            BigDecimal value, String field, int maximumPrecision, List<String> errors, boolean required) {
        if (value == null) {
            if (required) {
                errors.add(field + " megadása kötelező.");
            }
            return;
        }
        if (value.signum() < 0 || value.scale() > 2 || value.precision() > maximumPrecision) {
            errors.add(field + " nem lehet negatív, és bele kell férnie a katalógusban támogatott számérték-tartományba.");
        }
    }
}
