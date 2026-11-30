package com.fintrack.profile;

import java.math.BigDecimal;

/** How far above the usual a day must be before it's flagged (SPEC §4.17): the MAD multiplier. */
public enum AnomalySensitivity {
    LOW("4"), NORMAL("3"), HIGH("2.5");

    private final BigDecimal multiplier;

    AnomalySensitivity(String multiplier) {
        this.multiplier = new BigDecimal(multiplier);
    }

    public BigDecimal multiplier() {
        return multiplier;
    }
}
