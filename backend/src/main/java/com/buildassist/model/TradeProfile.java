package com.buildassist.model;

import java.util.Arrays;
import java.util.Locale;

public enum TradeProfile {
    PAVING("paving"),
    ELECTRICAL("electrical"),
    PAINTING("painting"),
    PLUMBING("plumbing"),
    MASONRY("masonry"),
    TILING("tiling"),
    GENERAL("general");

    private final String id;

    TradeProfile(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    public static TradeProfile fromId(String id) {
        if (id == null) {
            throw new IllegalArgumentException("A szakmai sablon megadása kötelező.");
        }
        String normalized = id.trim().toLowerCase(Locale.ROOT);
        return Arrays.stream(values())
                .filter(profile -> profile.id.equals(normalized))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Érvénytelen szakmai sablon."));
    }

    public static TradeProfile fromIdOrGeneral(String id) {
        if (id == null) {
            return GENERAL;
        }
        String normalized = id.trim().toLowerCase(Locale.ROOT);
        return Arrays.stream(values())
                .filter(profile -> profile.id.equals(normalized))
                .findFirst()
                .orElse(GENERAL);
    }
}
