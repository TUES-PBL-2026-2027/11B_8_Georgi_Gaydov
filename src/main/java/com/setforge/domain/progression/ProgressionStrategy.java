package com.setforge.domain.progression;

import com.setforge.domain.model.SetLog;
import com.setforge.domain.model.TemplateExercise;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Objects;

public interface ProgressionStrategy {
    BigDecimal INCREMENT_KG = new BigDecimal("2.50");
    BigDecimal DELOAD_FACTOR = new BigDecimal("0.90");
    BigDecimal WEIGHT_ROUNDING_STEP_KG = new BigDecimal("2.50");

    BigDecimal calculateNextWeight(TemplateExercise target, List<SetLog> performedSets);

    static BigDecimal roundToPlate(BigDecimal weight) {
        Objects.requireNonNull(weight, "weight is required.");
        BigDecimal clamped = weight.compareTo(BigDecimal.ZERO) < 0 ? BigDecimal.ZERO : weight;
        return clamped
                .divide(WEIGHT_ROUNDING_STEP_KG, 0, RoundingMode.HALF_UP)
                .multiply(WEIGHT_ROUNDING_STEP_KG)
                .setScale(2, RoundingMode.HALF_UP);
    }

    static BigDecimal averageRpe(List<SetLog> performedSets) {
        BigDecimal sum = performedSets.stream()
                .map(SetLog::getRpe)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return sum.divide(BigDecimal.valueOf(performedSets.size()), 4, RoundingMode.HALF_UP);
    }

    static void requireValidInputs(TemplateExercise target, List<SetLog> performedSets) {
        Objects.requireNonNull(target, "target is required.");
        if (performedSets == null || performedSets.isEmpty()) {
            throw new IllegalArgumentException("At least one performed set is required.");
        }
    }
}
