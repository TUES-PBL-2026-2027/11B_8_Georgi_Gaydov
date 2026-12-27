package com.setforge.data.memory;

import com.setforge.domain.exception.ConflictException;
import com.setforge.domain.exception.NotFoundException;
import com.setforge.domain.model.TemplateExercise;
import com.setforge.domain.model.WorkoutTemplate;
import com.setforge.domain.repository.TemplateRepository;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public class InMemoryTemplateRepository implements TemplateRepository {
    private final Map<Integer, WorkoutTemplate> store = new HashMap<>();
    private int nextId = 1;

    @Override
    public synchronized WorkoutTemplate save(WorkoutTemplate template) {
        Objects.requireNonNull(template, "template is required.");
        ensureUniqueName(template.getName(), -1);
        WorkoutTemplate stored = template.withId(nextId++);
        store.put(stored.getTemplateId(), stored);
        return stored.copy();
    }

    @Override
    public synchronized WorkoutTemplate update(WorkoutTemplate template) {
        Objects.requireNonNull(template, "template is required.");
        int id = template.getTemplateId();
        if (!store.containsKey(id)) {
            throw new NotFoundException("Template not found: " + id);
        }
        ensureUniqueName(template.getName(), id);
        WorkoutTemplate stored = template.withId(id);
        store.put(id, stored);
        return stored.copy();
    }

    @Override
    public synchronized Optional<WorkoutTemplate> findById(int templateId) {
        return Optional.ofNullable(store.get(templateId)).map(WorkoutTemplate::copy);
    }

    @Override
    public synchronized List<WorkoutTemplate> findAll() {
        return store.values().stream()
                .sorted(Comparator.comparingInt(WorkoutTemplate::getTemplateId))
                .map(WorkoutTemplate::copy)
                .toList();
    }

    @Override
    public synchronized boolean deleteById(int templateId) {
        return store.remove(templateId) != null;
    }

    @Override
    public synchronized void updateTargetWeight(int templateId, int exerciseId, BigDecimal newWeightKg) {
        WorkoutTemplate template = store.get(templateId);
        if (template == null) {
            throw new NotFoundException("Template not found: " + templateId);
        }
        List<TemplateExercise> updated = template.getExercises().stream()
                .map(item -> {
                    TemplateExercise copy = item.copy();
                    if (copy.getExerciseId() == exerciseId) {
                        copy.updateTargetWeight(newWeightKg);
                    }
                    return copy;
                })
                .toList();
        boolean found = updated.stream().anyMatch(item -> item.getExerciseId() == exerciseId);
        if (!found) {
            throw new NotFoundException("Exercise " + exerciseId + " not found in template " + templateId);
        }
        template.update(template.getName(), template.getProgressionType(), updated);
    }

    @Override
    public synchronized boolean existsByExerciseId(int exerciseId) {
        return store.values().stream()
                .flatMap(t -> t.getExercises().stream())
                .anyMatch(item -> item.getExerciseId() == exerciseId);
    }

    private void ensureUniqueName(String name, int ignoredId) {
        boolean duplicate = store.values().stream()
                .anyMatch(t -> t.getTemplateId() != ignoredId && t.getName().equals(name));
        if (duplicate) {
            throw new ConflictException("Template name already exists: " + name);
        }
    }
}