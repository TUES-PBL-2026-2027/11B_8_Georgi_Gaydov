package com.setforge.domain.progression;

import com.setforge.domain.model.SetLog;
import com.setforge.domain.model.TemplateExercise;
import java.math.BigDecimal;
import java.util.List;

public final class DoubleProgressionStrategy implements ProgressionStrategy {
    @Override
    public BigDecimal calculateNextWeight(TemplateExercise target, List<SetLog> performedSets) {
        ProgressionStrategy.requireValidInputs(target, performedSets);
        boolean allTargetSetsDone = performedSets.size() >= target.getTargetSets();
        boolean allSetsHitMaxReps = performedSets.stream().allMatch(s -> s.getReps() >= target.getMaxReps());

        if (allTargetSetsDone && allSetsHitMaxReps) {
            return ProgressionStrategy.roundToPlate(target.getWorkingWeightKg().add(INCREMENT_KG));
        }
        return target.getWorkingWeightKg();
    }
}
