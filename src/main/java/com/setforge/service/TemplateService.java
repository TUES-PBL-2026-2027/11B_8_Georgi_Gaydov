package com.setforge.service;

import com.setforge.domain.exception.NotFoundException;
import com.setforge.domain.model.ProgressionType;
import com.setforge.domain.model.TemplateExercise;
import com.setforge.domain.model.WorkoutTemplate;
import com.setforge.domain.repository.ExerciseRepository;
import com.setforge.domain.repository.TemplateRepository;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public class TemplateService {
    private final TemplateRepository templateRepository;
    private final ExerciseRepository exerciseRepository;

    public TemplateService(TemplateRepository templateRepository, ExerciseRepository exerciseRepository) {
        this.templateRepository = Objects.requireNonNull(templateRepository, "templateRepository is required.");
        this.exerciseRepository = Objects.requireNonNull(exerciseRepository, "exerciseRepository is required.");
    }

    public WorkoutTemplate createTemplate(
            String name,
            ProgressionType progressionType,
            List<TemplateItemInput> items) {
        List<TemplateExercise> exercises = buildExercises(0, items);
        WorkoutTemplate template = new WorkoutTemplate(0, name, progressionType, OffsetDateTime.now(), exercises);
        verifyExercisesExist(template.getExercises());
        return templateRepository.save(template);
    }

    public WorkoutTemplate updateTemplate(
            int templateId,
            String name,
            ProgressionType progressionType,
            List<TemplateItemInput> items) {
        WorkoutTemplate existing = getTemplate(templateId);
        List<TemplateExercise> exercises = buildExercises(templateId, items);
        // Validate duplicate exerciseId/sortOrder before hitting storage.
        existing.update(name, progressionType, exercises);
        verifyExercisesExist(existing.getExercises());
        return templateRepository.update(existing);
    }

    public WorkoutTemplate getTemplate(int templateId) {
        return templateRepository.findById(templateId)
                .orElseThrow(() -> new NotFoundException("Template not found: " + templateId));
    }

    public List<WorkoutTemplate> listTemplates() {
        return templateRepository.findAll();
    }

    public void deleteTemplate(int templateId) {
        if (!templateRepository.deleteById(templateId)) {
            throw new NotFoundException("Template not found: " + templateId);
        }
    }

    private List<TemplateExercise> buildExercises(int templateId, List<TemplateItemInput> items) {
        if (items == null) {
            throw new IllegalArgumentException("exercises list is required.");
        }
        List<TemplateExercise> result = new ArrayList<>(items.size());
        for (TemplateItemInput item : items) {
            if (item == null) {
                throw new IllegalArgumentException("Template exercise entry cannot be null.");
            }
            result.add(new TemplateExercise(
                    templateId,
                    item.exerciseId(),
                    item.sortOrder(),
                    item.targetSets(),
                    item.minReps(),
                    item.maxReps(),
                    item.workingWeightKg()));
        }
        return result;
    }

    private void verifyExercisesExist(List<TemplateExercise> exercises) {
        for (TemplateExercise item : exercises) {
            if (exerciseRepository.findById(item.getExerciseId()).isEmpty()) {
                throw new NotFoundException("Exercise not found: " + item.getExerciseId());
            }
        }
    }

    public record TemplateItemInput(
            int sortOrder,
            int exerciseId,
            int targetSets,
            int minReps,
            int maxReps,
            BigDecimal workingWeightKg) {
    }
}