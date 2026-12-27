package com.setforge.domain.model;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record WeeklyVolumeRow(
        OffsetDateTime weekStart,
        MuscleGroup muscleGroup,
        long workingSets,
        BigDecimal totalVolumeKg) {
}