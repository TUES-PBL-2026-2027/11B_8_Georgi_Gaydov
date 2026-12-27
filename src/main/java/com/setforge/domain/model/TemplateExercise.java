package com.setforge.domain.model;

import java.math.BigDecimal;

public class TemplateExercise {
    private final int templateId;
    private final int exerciseId;
    private final int sortOrder;
    private final int targetSets;
    private final int minReps;
    private final int maxReps;
    private BigDecimal workingWeightKg;

    public TemplateExercise(
            int templateId,
            int exerciseId,
            int sortOrder,
            int targetSets,
            int minReps,
            int maxReps,
            BigDecimal workingWeightKg) {
        this.templateId = DomainValidation.requireNonNegative(templateId, "templateId");
        this.exerciseId = DomainValidation.requirePositive(exerciseId, "exerciseId");
        this.sortOrder = DomainValidation.requirePositive(sortOrder, "sortOrder");
        this.targetSets = DomainValidation.requirePositive(targetSets, "targetSets");
        this.minReps = DomainValidation.requirePositive(minReps, "minReps");
        if (maxReps < minReps) {
            throw new IllegalArgumentException("maxReps must be greater than or equal to minReps.");
        }
        this.maxReps = maxReps;
        this.workingWeightKg = DomainValidation.requireWeight(workingWeightKg, "workingWeightKg");
    }

    public void updateTargetWeight(BigDecimal newWeight) {
        this.workingWeightKg = DomainValidation.requireWeight(newWeight, "workingWeightKg");
    }

    public TemplateExercise withTemplateId(int id) {
        return new TemplateExercise(id, exerciseId, sortOrder, targetSets, minReps, maxReps, workingWeightKg);
    }

    public TemplateExercise copy() {
        return new TemplateExercise(templateId, exerciseId, sortOrder, targetSets, minReps, maxReps, workingWeightKg);
    }

    public int getTemplateId() {
        return templateId;
    }

    public int getExerciseId() {
        return exerciseId;
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public int getTargetSets() {
        return targetSets;
    }

    public int getMinReps() {
        return minReps;
    }

    public int getMaxReps() {
        return maxReps;
    }

    public BigDecimal getWorkingWeightKg() {
        return workingWeightKg;
    }
}