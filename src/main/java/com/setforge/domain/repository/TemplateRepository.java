package com.setforge.domain.repository;

import com.setforge.domain.model.WorkoutTemplate;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

public interface TemplateRepository {
    WorkoutTemplate save(WorkoutTemplate template);

    WorkoutTemplate update(WorkoutTemplate template);

    Optional<WorkoutTemplate> findById(int templateId);

    List<WorkoutTemplate> findAll();

    boolean deleteById(int templateId);

    void updateTargetWeight(int templateId, int exerciseId, BigDecimal newWeightKg);

    boolean existsByExerciseId(int exerciseId);
}
