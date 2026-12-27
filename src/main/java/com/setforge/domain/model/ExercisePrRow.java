package com.setforge.domain.model;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record ExercisePrRow(
        int prRank,
        int exerciseId,
        String exerciseName,
        MuscleGroup muscleGroup,
        int sessionId,
        String sessionName,
        BigDecimal weightKg,
        int reps,
        BigDecimal rpe,
        BigDecimal estOneRepMax,
        OffsetDateTime loggedAt) {
}