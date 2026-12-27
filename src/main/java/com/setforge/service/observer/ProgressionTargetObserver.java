package com.setforge.service.observer;

import com.setforge.domain.model.MilestoneType;
import com.setforge.domain.model.ProgressionType;
import com.setforge.domain.model.SessionMilestone;
import com.setforge.domain.model.SetLog;
import com.setforge.domain.model.TemplateExercise;
import com.setforge.domain.model.WorkoutSession;
import com.setforge.domain.model.WorkoutTemplate;
import com.setforge.domain.observer.SessionCompletedObserver;
import com.setforge.domain.progression.ProgressionStrategy;
import com.setforge.domain.repository.MilestoneRepository;
import com.setforge.domain.repository.TemplateRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public class ProgressionTargetObserver implements SessionCompletedObserver {
    private final TemplateRepository templateRepository;
    private final MilestoneRepository milestoneRepository;
    private final Map<ProgressionType, ProgressionStrategy> strategies;

    public ProgressionTargetObserver(
            TemplateRepository templateRepository,
            MilestoneRepository milestoneRepository,
            Map<ProgressionType, ProgressionStrategy> strategies) {
        this.templateRepository = Objects.requireNonNull(templateRepository, "templateRepository is required.");
        this.milestoneRepository = Objects.requireNonNull(milestoneRepository, "milestoneRepository is required.");
        this.strategies = Map.copyOf(Objects.requireNonNull(strategies, "strategies map is required."));
    }

    @Override
    public void onSessionCompleted(WorkoutSession session) {
        if (session.getTemplateId() == null) {
            return;
        }
        Optional<WorkoutTemplate> maybeTemplate = templateRepository.findById(session.getTemplateId());
        if (maybeTemplate.isEmpty()) {
            return;
        }

        WorkoutTemplate template = maybeTemplate.get();
        ProgressionStrategy strategy = strategies.get(template.getProgressionType());
        if (strategy == null) {
            throw new IllegalStateException("No progression strategy registered for " + template.getProgressionType());
        }

        Map<Integer, List<SetLog>> setsByExercise = groupSetsByExercise(session.getSets());
        for (TemplateExercise target : template.getExercises()) {
            List<SetLog> performed = setsByExercise.getOrDefault(target.getExerciseId(), List.of());
            // Skipped template exercise: leave target weight untouched and emit no milestone.
            if (performed.isEmpty()) {
                continue;
            }
            BigDecimal current = target.getWorkingWeightKg();
            BigDecimal next = strategy.calculateNextWeight(target, performed);
            int cmp = next.compareTo(current);
            if (cmp == 0) {
                continue;
            }

            templateRepository.updateTargetWeight(template.getTemplateId(), target.getExerciseId(), next);
            MilestoneType type = cmp > 0 ? MilestoneType.TARGET_WEIGHT_UP : MilestoneType.DELOAD_TRIGGERED;
            String message = cmp > 0
                    ? "Target weight increased from " + formatKg(current) + " to " + formatKg(next) + " kg."
                    : "Deload triggered from " + formatKg(current) + " to " + formatKg(next) + " kg.";
            milestoneRepository.save(new SessionMilestone(
                    0,
                    session.getSessionId(),
                    target.getExerciseId(),
                    type,
                    message,
                    OffsetDateTime.now()));
        }
    }

    private static Map<Integer, List<SetLog>> groupSetsByExercise(List<SetLog> sets) {
        Map<Integer, List<SetLog>> grouped = new HashMap<>();
        for (SetLog set : sets) {
            grouped.computeIfAbsent(set.getExerciseId(), k -> new ArrayList<>()).add(set);
        }
        return grouped;
    }

    private static String formatKg(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}