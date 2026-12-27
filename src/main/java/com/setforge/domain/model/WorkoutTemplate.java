package com.setforge.domain.model;

import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public class WorkoutTemplate {
    private final int templateId;
    private String name;
    private ProgressionType progressionType;
    private final OffsetDateTime createdAt;
    private List<TemplateExercise> exercises;

    public WorkoutTemplate(
            int templateId,
            String name,
            ProgressionType progressionType,
            OffsetDateTime createdAt,
            List<TemplateExercise> exercises) {
        this.templateId = DomainValidation.requireNonNegative(templateId, "templateId");
        this.name = DomainValidation.requireText(name, "Template name", DomainValidation.MAX_NAME_LENGTH);
        this.progressionType = Objects.requireNonNull(progressionType, "progressionType is required.");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt is required.");
        this.exercises = validateAndCopyExercises(exercises);
    }

    public void update(String name, ProgressionType progressionType, List<TemplateExercise> exercises) {
        String validName = DomainValidation.requireText(name, "Template name", DomainValidation.MAX_NAME_LENGTH);
        Objects.requireNonNull(progressionType, "progressionType is required.");
        List<TemplateExercise> validExercises = validateAndCopyExercises(exercises);
        this.name = validName;
        this.progressionType = progressionType;
        this.exercises = validExercises;
    }

    public WorkoutTemplate withId(int id) {
        List<TemplateExercise> boundExercises = exercises.stream()
                .map(item -> item.withTemplateId(id))
                .toList();
        return new WorkoutTemplate(id, name, progressionType, createdAt, boundExercises);
    }

    public WorkoutTemplate copy() {
        return new WorkoutTemplate(templateId, name, progressionType, createdAt, exercises);
    }

    private static List<TemplateExercise> validateAndCopyExercises(List<TemplateExercise> items) {
        Objects.requireNonNull(items, "exercises list is required.");
        Set<Integer> seenExerciseIds = new HashSet<>();
        Set<Integer> seenSortOrders = new HashSet<>();
        for (TemplateExercise item : items) {
            if (item == null) {
                throw new IllegalArgumentException("Template exercise entry cannot be null.");
            }
            if (!seenExerciseIds.add(item.getExerciseId())) {
                throw new IllegalArgumentException("Duplicate exerciseId in template: " + item.getExerciseId());
            }
            if (!seenSortOrders.add(item.getSortOrder())) {
                throw new IllegalArgumentException("Duplicate sortOrder in template: " + item.getSortOrder());
            }
        }
        return items.stream()
                .map(TemplateExercise::copy)
                .sorted(Comparator.comparingInt(TemplateExercise::getSortOrder))
                .toList();
    }

    public int getTemplateId() {
        return templateId;
    }

    public String getName() {
        return name;
    }

    public ProgressionType getProgressionType() {
        return progressionType;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public List<TemplateExercise> getExercises() {
        return List.copyOf(exercises);
    }
}