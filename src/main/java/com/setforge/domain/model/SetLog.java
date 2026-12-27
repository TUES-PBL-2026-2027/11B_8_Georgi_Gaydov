package com.setforge.domain.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.Objects;

public class SetLog {
    public static final int EPLEY_DIVISOR = 30;
    public static final BigDecimal MIN_RPE = new BigDecimal("1.0");
    public static final BigDecimal MAX_RPE = new BigDecimal("10.0");

    private final int setId;
    private final int sessionId;
    private final int exerciseId;
    private final int setNumber;
    private final BigDecimal weightKg;
    private final int reps;
    private final BigDecimal rpe;
    private final OffsetDateTime loggedAt;

    public SetLog(
            int setId,
            int sessionId,
            int exerciseId,
            int setNumber,
            BigDecimal weightKg,
            int reps,
            BigDecimal rpe,
            OffsetDateTime loggedAt) {
        this.setId = DomainValidation.requireNonNegative(setId, "setId");
        this.sessionId = DomainValidation.requirePositive(sessionId, "sessionId");
        this.exerciseId = DomainValidation.requirePositive(exerciseId, "exerciseId");
        this.setNumber = DomainValidation.requirePositive(setNumber, "setNumber");
        this.weightKg = DomainValidation.requireWeight(weightKg, "weightKg");
        this.reps = DomainValidation.requirePositive(reps, "reps");
        this.rpe = validateRpe(rpe);
        this.loggedAt = Objects.requireNonNull(loggedAt, "loggedAt is required.");
    }

    private static BigDecimal validateRpe(BigDecimal value) {
        Objects.requireNonNull(value, "rpe is required.");
        if (value.compareTo(MIN_RPE) < 0 || value.compareTo(MAX_RPE) > 0) {
            throw new IllegalArgumentException("rpe must be between " + MIN_RPE + " and " + MAX_RPE + ".");
        }
        return value.setScale(1, RoundingMode.HALF_UP);
    }

    /** Matches PostgreSQL view formula: ROUND(weight_kg * (30 + reps) / 30.0, 2). */
    public BigDecimal estimateOneRepMax() {
        if (weightKg.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        if (reps == 1) {
            return weightKg.setScale(2, RoundingMode.HALF_UP);
        }
        return weightKg
                .multiply(BigDecimal.valueOf(EPLEY_DIVISOR + reps))
                .divide(BigDecimal.valueOf(EPLEY_DIVISOR), 2, RoundingMode.HALF_UP);
    }

    public SetLog withId(int id) {
        return new SetLog(id, sessionId, exerciseId, setNumber, weightKg, reps, rpe, loggedAt);
    }

    public int getSetId() {
        return setId;
    }

    public int getSessionId() {
        return sessionId;
    }

    public int getExerciseId() {
        return exerciseId;
    }

    public int getSetNumber() {
        return setNumber;
    }

    public BigDecimal getWeightKg() {
        return weightKg;
    }

    public int getReps() {
        return reps;
    }

    public BigDecimal getRpe() {
        return rpe;
    }

    public OffsetDateTime getLoggedAt() {
        return loggedAt;
    }
}