package com.neusoft.cloudclinic.ai.domain;

/**
 * Deterministic drug safety risk ordering: UNKNOWN/CRITICAL/HIGH(3) > MEDIUM(2) > LOW(1).
 */
public enum DrugRiskLevel {
    LOW(1),
    MEDIUM(2),
    HIGH(3),
    CRITICAL(3),
    UNKNOWN(3);

    private final int rank;

    DrugRiskLevel(int rank) {
        this.rank = rank;
    }

    public int rank() {
        return rank;
    }
}
