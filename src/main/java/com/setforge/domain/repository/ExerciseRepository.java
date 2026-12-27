package com.setforge.domain.repository;

import com.setforge.domain.model.Exercise;
import java.util.List;
import java.util.Optional;

public interface ExerciseRepository {
    Exercise save(Exercise exercise);

    Exercise update(Exercise exercise);

    Optional<Exercise> findById(int exerciseId);

    List<Exercise> findAll();

    boolean deleteById(int exerciseId);
}
