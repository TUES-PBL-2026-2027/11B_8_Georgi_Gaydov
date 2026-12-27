package com.setforge.domain.progression;

import com.setforge.domain.model.SetLog;
import com.setforge.domain.model.TemplateExercise;
import java.math.BigDecimal;
import java.util.List;

public final class LinearProgressionStrategy implements ProgressionStrategy {
    private static final BigDecimal MAX_AVG_RPE_FOR_INCREASE = new BigDecimal("9.0");

    @Override
    public BigDecimal calculateNextWeight(TemplateExercise target, List<SetLog> performedSets) {
        ProgressionStrategy.requireValidInputs(target, performedSets);
        boolean allTargetSetsDone = performedSets.size() >= target.getTargetSets();
        boolean allSetsHitMinReps = performedSets.stream().allMatch(s -> s.getReps() >= target.getMinReps());
        boolean rpeWithinLimit = ProgressionStrategy.averageRpe(performedSets).compareTo(MAX_AVG_RPE_FOR_INCREASE) <= 0;

        if (allTargetSetsDone && allSetsHitMinReps && rpeWithinLimit) {
            return ProgressionStrategy.roundToPlate(target.getWorkingWeightKg().add(INCREMENT_KG));
        }
        return target.getWorkingWeightKg();
    }
}
