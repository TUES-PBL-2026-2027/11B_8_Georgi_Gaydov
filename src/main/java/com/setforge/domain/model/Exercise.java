package com.setforge.domain.model;

import java.time.OffsetDateTime;
import java.util.Objects;

public class Exercise {
    private final int exerciseId;
    private String name;
    private MuscleGroup muscleGroup;
    private Equipment equipment;
    private final OffsetDateTime createdAt;

    public Exercise(int exerciseId, String name, MuscleGroup muscleGroup, Equipment equipment, OffsetDateTime createdAt) {
        this.exerciseId = DomainValidation.requireNonNegative(exerciseId, "exerciseId");
        this.name = DomainValidation.requireText(name, "Exercise name", DomainValidation.MAX_NAME_LENGTH);
        this.muscleGroup = Objects.requireNonNull(muscleGroup, "muscleGroup is required.");
        this.equipment = Objects.requireNonNull(equipment, "equipment is required.");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt is required.");
    }

    public void update(String name, MuscleGroup muscleGroup, Equipment equipment) {
        String validName = DomainValidation.requireText(name, "Exercise name", DomainValidation.MAX_NAME_LENGTH);
        Objects.requireNonNull(muscleGroup, "muscleGroup is required.");
        Objects.requireNonNull(equipment, "equipment is required.");
        this.name = validName;
        this.muscleGroup = muscleGroup;
        this.equipment = equipment;
    }

    public Exercise withId(int id) {
        return new Exercise(id, name, muscleGroup, equipment, createdAt);
    }

    public Exercise copy() {
        return new Exercise(exerciseId, name, muscleGroup, equipment, createdAt);
    }

    public int getExerciseId() {
        return exerciseId;
    }

    public String getName() {
        return name;
    }

    public MuscleGroup getMuscleGroup() {
        return muscleGroup;
    }

    public Equipment getEquipment() {
        return equipment;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }
}