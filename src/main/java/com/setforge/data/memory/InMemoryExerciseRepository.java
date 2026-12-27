package com.setforge.data.memory;

import com.setforge.domain.exception.ConflictException;
import com.setforge.domain.exception.NotFoundException;
import com.setforge.domain.model.Exercise;
import com.setforge.domain.repository.ExerciseRepository;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public class InMemoryExerciseRepository implements ExerciseRepository {
    private final Map<Integer, Exercise> store = new HashMap<>();
    private int nextId = 1;

    @Override
    public synchronized Exercise save(Exercise exercise) {
        Objects.requireNonNull(exercise, "exercise is required.");
        ensureUniqueName(exercise.getName(), -1);
        Exercise stored = exercise.withId(nextId++);
        store.put(stored.getExerciseId(), stored);
        return stored.copy();
    }

    @Override
    public synchronized Exercise update(Exercise exercise) {
        Objects.requireNonNull(exercise, "exercise is required.");
        int id = exercise.getExerciseId();
        if (!store.containsKey(id)) {
            throw new NotFoundException("Exercise not found: " + id);
        }
        ensureUniqueName(exercise.getName(), id);
        Exercise stored = exercise.copy();
        store.put(id, stored);
        return stored.copy();
    }

    @Override
    public synchronized Optional<Exercise> findById(int exerciseId) {
        return Optional.ofNullable(store.get(exerciseId)).map(Exercise::copy);
    }

    @Override
    public synchronized List<Exercise> findAll() {
        return store.values().stream()
                .sorted(Comparator.comparingInt(Exercise::getExerciseId))
                .map(Exercise::copy)
                .toList();
    }

    @Override
    public synchronized boolean deleteById(int exerciseId) {
        return store.remove(exerciseId) != null;
    }

    private void ensureUniqueName(String name, int ignoredId) {
        boolean duplicate = store.values().stream()
                .anyMatch(e -> e.getExerciseId() != ignoredId && e.getName().equals(name));
        if (duplicate) {
            throw new ConflictException("Exercise name already exists: " + name);
        }
    }
}