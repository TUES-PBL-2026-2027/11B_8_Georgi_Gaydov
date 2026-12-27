package com.setforge.data.memory;

import com.setforge.domain.model.Exercise;
import com.setforge.domain.model.ExercisePrRow;
import com.setforge.domain.model.MuscleGroup;
import com.setforge.domain.model.SessionStatus;
import com.setforge.domain.model.SetLog;
import com.setforge.domain.model.WeeklyVolumeRow;
import com.setforge.domain.model.WorkoutSession;
import com.setforge.domain.repository.AnalyticsRepository;
import com.setforge.domain.repository.ExerciseRepository;
import com.setforge.domain.repository.SessionRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public class InMemoryAnalyticsRepository implements AnalyticsRepository {
    private final ExerciseRepository exerciseRepository;
    private final SessionRepository sessionRepository;

    public InMemoryAnalyticsRepository(ExerciseRepository exerciseRepository, SessionRepository sessionRepository) {
        this.exerciseRepository = Objects.requireNonNull(exerciseRepository, "exerciseRepository is required.");
        this.sessionRepository = Objects.requireNonNull(sessionRepository, "sessionRepository is required.");
    }

    @Override
    public List<ExercisePrRow> findExercisePrLeaderboard() {
        Map<Integer, List<SessionBest>> byExercise = new HashMap<>();

        for (WorkoutSession session : sessionRepository.findAll()) {
            if (session.getStatus() != SessionStatus.COMPLETED) {
                continue;
            }
            Map<Integer, SetLog> bestPerExercise = new HashMap<>();
            for (SetLog set : session.getSets()) {
                if (set.getWeightKg().compareTo(BigDecimal.ZERO) <= 0) {
                    continue;
                }
                bestPerExercise.merge(set.getExerciseId(), set, InMemoryAnalyticsRepository::betterSet);
            }
            for (SetLog best : bestPerExercise.values()) {
                byExercise.computeIfAbsent(best.getExerciseId(), k -> new ArrayList<>())
                        .add(new SessionBest(session, best, best.estimateOneRepMax()));
            }
        }

        List<ExercisePrRow> rows = new ArrayList<>();
        List<Integer> exerciseIds = byExercise.keySet().stream().sorted().toList();
        for (int exerciseId : exerciseIds) {
            Exercise exercise = exerciseRepository.findById(exerciseId)
                    .orElseThrow(() -> new IllegalStateException("Missing exercise: " + exerciseId));
            List<SessionBest> sorted = byExercise.get(exerciseId).stream()
                    .sorted(Comparator.comparing(SessionBest::est1Rm).reversed()
                            .thenComparing(sb -> sb.set().getLoggedAt()))
                    .toList();

            int rank = 1;
            for (int i = 0; i < sorted.size(); i++) {
                SessionBest current = sorted.get(i);
                if (i > 0) {
                    SessionBest prev = sorted.get(i - 1);
                    boolean tied = current.est1Rm().compareTo(prev.est1Rm()) == 0
                            && current.set().getLoggedAt().isEqual(prev.set().getLoggedAt());
                    if (!tied) {
                        rank = i + 1;
                    }
                }
                SetLog set = current.set();
                rows.add(new ExercisePrRow(
                        rank,
                        exerciseId,
                        exercise.getName(),
                        exercise.getMuscleGroup(),
                        current.session().getSessionId(),
                        current.session().getSessionName(),
                        set.getWeightKg(),
                        set.getReps(),
                        set.getRpe(),
                        current.est1Rm(),
                        set.getLoggedAt()));
            }
        }
        return rows;
    }

    @Override
    public List<WeeklyVolumeRow> findWeeklyMuscleVolume() {
        Set<OffsetDateTime> activeWeeks = new HashSet<>();
        activeWeeks.add(startOfIsoWeekUtc(OffsetDateTime.now(ZoneOffset.UTC)));

        Map<WeekMuscleKey, long[]> setCounts = new HashMap<>();
        Map<WeekMuscleKey, BigDecimal> volumes = new HashMap<>();

        for (WorkoutSession session : sessionRepository.findAll()) {
            if (session.getStatus() != SessionStatus.COMPLETED) {
                continue;
            }
            for (SetLog set : session.getSets()) {
                Exercise exercise = exerciseRepository.findById(set.getExerciseId())
                        .orElseThrow(() -> new IllegalStateException("Missing exercise: " + set.getExerciseId()));
                OffsetDateTime week = startOfIsoWeekUtc(set.getLoggedAt());
                activeWeeks.add(week);
                WeekMuscleKey key = new WeekMuscleKey(week, exercise.getMuscleGroup());
                setCounts.computeIfAbsent(key, k -> new long[1])[0]++;
                BigDecimal setVolume = set.getWeightKg().multiply(BigDecimal.valueOf(set.getReps()));
                volumes.merge(key, setVolume, BigDecimal::add);
            }
        }

        List<OffsetDateTime> sortedWeeks = activeWeeks.stream()
                .sorted(Comparator.reverseOrder())
                .toList();
        List<MuscleGroup> sortedGroups = List.of(MuscleGroup.values()).stream()
                .sorted(Comparator.comparing(MuscleGroup::name))
                .toList();

        List<WeeklyVolumeRow> rows = new ArrayList<>();
        for (OffsetDateTime week : sortedWeeks) {
            for (MuscleGroup group : sortedGroups) {
                WeekMuscleKey key = new WeekMuscleKey(week, group);
                long count = setCounts.getOrDefault(key, new long[1])[0];
                BigDecimal total = volumes.getOrDefault(key, BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
                rows.add(new WeeklyVolumeRow(week, group, count, total));
            }
        }
        return rows;
    }

    private static SetLog betterSet(SetLog a, SetLog b) {
        int cmp = b.estimateOneRepMax().compareTo(a.estimateOneRepMax());
        if (cmp != 0) {
            return cmp > 0 ? b : a;
        }
        int timeCmp = a.getLoggedAt().compareTo(b.getLoggedAt());
        if (timeCmp != 0) {
            return timeCmp <= 0 ? a : b;
        }
        return a.getSetId() <= b.getSetId() ? a : b;
    }

    private static OffsetDateTime startOfIsoWeekUtc(OffsetDateTime timestamp) {
        return timestamp.withOffsetSameInstant(ZoneOffset.UTC)
                .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                .truncatedTo(ChronoUnit.DAYS);
    }

    private record SessionBest(WorkoutSession session, SetLog set, BigDecimal est1Rm) {
    }

    private record WeekMuscleKey(OffsetDateTime weekStart, MuscleGroup muscleGroup) {
    }
}