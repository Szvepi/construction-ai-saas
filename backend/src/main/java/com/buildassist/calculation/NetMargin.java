package com.buildassist.calculation;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

public record NetMargin(BigDecimal huf) {
    public NetMargin {
        Objects.requireNonNull(huf, "huf");
        if (huf.precision() > 24 || huf.abs().compareTo(Quantity.MAX_ABSOLUTE_VALUE) > 0) {
            throw new IllegalArgumentException("A nettó árrés kívül esik a támogatott tartományon.");
        }
        huf = huf.setScale(0, RoundingMode.HALF_UP);
    }
}
