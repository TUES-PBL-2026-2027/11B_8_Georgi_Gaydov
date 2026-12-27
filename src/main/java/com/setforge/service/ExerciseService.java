package com.setforge.service;

import com.setforge.domain.exception.ConflictException;
import com.setforge.domain.exception.NotFoundException;
import com.setforge.domain.model.Equipment;
import com.setforge.domain.model.Exercise;
import com.setforge.domain.model.MuscleGroup;
import com.setforge.domain.repository.ExerciseRepository;
import com.setforge.domain.repository.MilestoneRepository;
import com.setforge.domain.repository.SessionRepository;
import com.setforge.domain.repository.TemplateRepository;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;

public class ExerciseService {
    private final ExerciseRepository exerciseRepository;
    private final TemplateRepository templateRepository;
    private final SessionRepository sessionRepository;
    private final MilestoneRepository milestoneRepository;

    public ExerciseService(
            ExerciseRepository exerciseRepository,
            TemplateRepository templateRepository,
            SessionRepository sessionRepository,
            MilestoneRepository milestoneRepository) {
        this.exerciseRepository = Objects.requireNonNull(exerciseRepository, "exerciseRepository is required.");
        this.templateRepository = Objects.requireNonNull(templateRepository, "templateRepository is required.");
        this.sessionRepository = Objects.requireNonNull(sessionRepository, "sessionRepository is required.");
        this.milestoneRepository = Objects.requireNonNull(milestoneRepository, "milestoneRepository is required.");
    }

    public Exercise createExercise(String name, MuscleGroup muscleGroup, Equipment equipment) {
        Exercise exercise = new Exercise(0, name, muscleGroup, equipment, OffsetDateTime.now());
        return exerciseRepository.save(exercise);
    }

    public Exercise updateExercise(int exerciseId, String name, MuscleGroup muscleGroup, Equipment equipment) {
        Exercise existing = getExercise(exerciseId);
        existing.update(name, muscleGroup, equipment);
        return exerciseRepository.update(existing);
    }

    public Exercise getExercise(int exerciseId) {
        return exerciseRepository.findById(exerciseId)
                .orElseThrow(() -> new NotFoundException("Exercise not found: " + exerciseId));
    }

    public List<Exercise> listExercises() {
        return exerciseRepository.findAll();
    }

    public void deleteExercise(int exerciseId) {
        getExercise(exerciseId);
        // Mirror SQL ON DELETE RESTRICT so offline in-memory tests behave identically to PostgreSQL.
        if (templateRepository.existsByExerciseId(exerciseId)) {
            throw new ConflictException("Exercise " + exerciseId + " is still referenced by a workout template.");
        }
        if (sessionRepository.existsByExerciseId(exerciseId)) {
            throw new ConflictException("Exercise " + exerciseId + " is still referenced by logged sets.");
        }
        if (milestoneRepository.existsByExerciseId(exerciseId)) {
            throw new ConflictException("Exercise " + exerciseId + " is still referenced by session milestones.");
        }
        if (!exerciseRepository.deleteById(exerciseId)) {
            throw new NotFoundException("Exercise not found: " + exerciseId);
        }
    }
}