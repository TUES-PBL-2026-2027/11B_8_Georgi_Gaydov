package com.setforge.domain.progression;

import com.setforge.domain.model.SetLog;
import com.setforge.domain.model.TemplateExercise;
import java.math.BigDecimal;
import java.util.List;

public final class RpeDeloadStrategy implements ProgressionStrategy {
    private static final BigDecimal MAX_AVG_RPE_FOR_INCREASE = new BigDecimal("8.0");
    private static final BigDecimal MIN_AVG_RPE_FOR_DELOAD = new BigDecimal("9.5");

    @Override
    public BigDecimal calculateNextWeight(TemplateExercise target, List<SetLog> performedSets) {
        ProgressionStrategy.requireValidInputs(target, performedSets);
        BigDecimal current = target.getWorkingWeightKg();
        boolean allTargetSetsDone = performedSets.size() >= target.getTargetSets();
        boolean allSetsHitMinReps = performedSets.stream().allMatch(s -> s.getReps() >= target.getMinReps());

        if (!allTargetSetsDone || !allSetsHitMinReps) {
            return ProgressionStrategy.roundToPlate(current.multiply(DELOAD_FACTOR));
        }

        BigDecimal avgRpe = ProgressionStrategy.averageRpe(performedSets);
        if (avgRpe.compareTo(MIN_AVG_RPE_FOR_DELOAD) >= 0) {
            return ProgressionStrategy.roundToPlate(current.multiply(DELOAD_FACTOR));
        }
        if (avgRpe.compareTo(MAX_AVG_RPE_FOR_INCREASE) <= 0) {
            return ProgressionStrategy.roundToPlate(current.add(INCREMENT_KG));
        }
        return current;
    }
}
