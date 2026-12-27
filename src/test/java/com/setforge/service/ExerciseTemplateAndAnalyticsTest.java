package com.setforge.service;

import com.setforge.data.memory.InMemoryAnalyticsRepository;
import com.setforge.data.memory.InMemoryExerciseRepository;
import com.setforge.data.memory.InMemoryMilestoneRepository;
import com.setforge.data.memory.InMemorySessionRepository;
import com.setforge.data.memory.InMemoryTemplateRepository;
import com.setforge.domain.exception.ConflictException;
import com.setforge.domain.model.Equipment;
import com.setforge.domain.model.Exercise;
import com.setforge.domain.model.ExercisePrRow;
import com.setforge.domain.model.MilestoneType;
import com.setforge.domain.model.MuscleGroup;
import com.setforge.domain.model.ProgressionType;
import com.setforge.domain.model.SessionMilestone;
import com.setforge.domain.model.SessionStatus;
import com.setforge.domain.model.SetLog;
import com.setforge.domain.model.WeeklyVolumeRow;
import com.setforge.domain.model.WorkoutSession;
import com.setforge.domain.model.WorkoutTemplate;
import com.setforge.service.TemplateService.TemplateItemInput;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ExerciseTemplateAndAnalyticsTest {
    private InMemoryExerciseRepository exerciseRepo;
    private InMemoryTemplateRepository templateRepo;
    private InMemorySessionRepository sessionRepo;
    private InMemoryMilestoneRepository milestoneRepo;
    private ExerciseService exerciseService;
    private TemplateService templateService;
    private AnalyticsService analyticsService;

    @BeforeEach
    void setUp() {
        exerciseRepo = new InMemoryExerciseRepository();
        templateRepo = new InMemoryTemplateRepository();
        sessionRepo = new InMemorySessionRepository();
        milestoneRepo = new InMemoryMilestoneRepository();
        exerciseService = new ExerciseService(exerciseRepo, templateRepo, sessionRepo, milestoneRepo);
        templateService = new TemplateService(templateRepo, exerciseRepo);
        analyticsService = new AnalyticsService(new InMemoryAnalyticsRepository(exerciseRepo, sessionRepo));
    }

    @Test
    void updateTemplate_withDuplicateExerciseId_throwsIllegalArgumentException() {
        Exercise bench = exerciseService.createExercise("Bench Press", MuscleGroup.CHEST, Equipment.BARBELL);
        WorkoutTemplate tpl = templateService.createTemplate("Push", ProgressionType.LINEAR,
                List.of(new TemplateItemInput(1, bench.getExerciseId(), 3, 5, 5, new BigDecimal("80.00"))));

        List<TemplateItemInput> duplicates = List.of(
                new TemplateItemInput(1, bench.getExerciseId(), 3, 5, 5, new BigDecimal("80.00")),
                new TemplateItemInput(2, bench.getExerciseId(), 3, 8, 12, new BigDecimal("60.00")));

        assertThrows(IllegalArgumentException.class,
                () -> templateService.updateTemplate(tpl.getTemplateId(), "Push", ProgressionType.LINEAR, duplicates));
    }

    @Test
    void deleteExercise_whenReferencedInTemplateSetOrMilestone_throwsConflictException() {
        Exercise inTemplate = exerciseService.createExercise("Incline Press", MuscleGroup.CHEST, Equipment.DUMBBELL);
        Exercise inSet = exerciseService.createExercise("Overhead Press", MuscleGroup.SHOULDERS, Equipment.BARBELL);
        Exercise inMilestone = exerciseService.createExercise("Deadlift", MuscleGroup.BACK, Equipment.BARBELL);
        Exercise unused = exerciseService.createExercise("Plank", MuscleGroup.CORE, Equipment.BODYWEIGHT);

        templateService.createTemplate("Push", ProgressionType.LINEAR,
                List.of(new TemplateItemInput(1, inTemplate.getExerciseId(), 3, 8, 12, new BigDecimal("30.00"))));

        OffsetDateTime t = OffsetDateTime.parse("2026-12-23T10:00:00Z");
        WorkoutSession session = sessionRepo.save(new WorkoutSession(
                0, null, "Test", SessionStatus.IN_PROGRESS, t, t, null, List.of()));
        sessionRepo.saveSet(new SetLog(0, session.getSessionId(), inSet.getExerciseId(), 1,
                new BigDecimal("60.00"), 5, new BigDecimal("8.0"), t));
        milestoneRepo.save(new SessionMilestone(
                0, session.getSessionId(), inMilestone.getExerciseId(), MilestoneType.NEW_EST_1RM_PR, "PR", t));

        assertThrows(ConflictException.class, () -> exerciseService.deleteExercise(inTemplate.getExerciseId()));
        assertThrows(ConflictException.class, () -> exerciseService.deleteExercise(inSet.getExerciseId()));
        assertThrows(ConflictException.class, () -> exerciseService.deleteExercise(inMilestone.getExerciseId()));

        exerciseService.deleteExercise(unused.getExerciseId());
        assertEquals(3, exerciseService.listExercises().size());
    }

    @Test
    void analytics_ranksBestSetPerCompletedSessionAndIncludesZeroVolumeMuscleGroups() {
        Exercise bench = exerciseService.createExercise("Bench Press", MuscleGroup.CHEST, Equipment.BARBELL);
        OffsetDateTime day1 = OffsetDateTime.parse("2026-12-23T10:00:00Z");
        OffsetDateTime day2 = OffsetDateTime.parse("2026-12-24T10:00:00Z");

        WorkoutSession s1 = sessionRepo.save(new WorkoutSession(
                0, null, "Session 1", SessionStatus.IN_PROGRESS, day1, day1, null, List.of()));
        sessionRepo.saveSet(new SetLog(0, s1.getSessionId(), bench.getExerciseId(), 1,
                new BigDecimal("100.00"), 5, new BigDecimal("8.0"), day1));
        sessionRepo.saveSet(new SetLog(0, s1.getSessionId(), bench.getExerciseId(), 2,
                new BigDecimal("90.00"), 5, new BigDecimal("7.5"), day1.plusMinutes(3)));
        WorkoutSession s1Loaded = sessionRepo.findByIdWithSets(s1.getSessionId()).orElseThrow();
        s1Loaded.complete();
        sessionRepo.save(s1Loaded);

        WorkoutSession s2 = sessionRepo.save(new WorkoutSession(
                0, null, "Session 2", SessionStatus.IN_PROGRESS, day2, day2, null, List.of()));
        sessionRepo.saveSet(new SetLog(0, s2.getSessionId(), bench.getExerciseId(), 1,
                new BigDecimal("110.00"), 5, new BigDecimal("9.0"), day2));
        WorkoutSession s2Loaded = sessionRepo.findByIdWithSets(s2.getSessionId()).orElseThrow();
        s2Loaded.complete();
        sessionRepo.save(s2Loaded);

        // In-progress session must be excluded from both views.
        WorkoutSession open = sessionRepo.save(new WorkoutSession(
                0, null, "Open", SessionStatus.IN_PROGRESS, day2, day2, null, List.of()));
        sessionRepo.saveSet(new SetLog(0, open.getSessionId(), bench.getExerciseId(), 1,
                new BigDecimal("200.00"), 5, new BigDecimal("10.0"), day2));

        List<ExercisePrRow> prs = analyticsService.getExercisePrLeaderboard();
        assertEquals(2, prs.size());
        assertEquals(1, prs.get(0).prRank());
        assertEquals(s2.getSessionId(), prs.get(0).sessionId());
        assertEquals(0, new BigDecimal("128.33").compareTo(prs.get(0).estOneRepMax()));
        assertEquals(2, prs.get(1).prRank());
        assertEquals(s1.getSessionId(), prs.get(1).sessionId());

        OffsetDateTime expectedWeek = OffsetDateTime.parse("2026-12-21T00:00:00Z");
        List<WeeklyVolumeRow> volume = analyticsService.getWeeklyMuscleVolume();
        WeeklyVolumeRow chestRow = volume.stream()
                .filter(v -> v.weekStart().isEqual(expectedWeek) && v.muscleGroup() == MuscleGroup.CHEST)
                .findFirst().orElseThrow();
        WeeklyVolumeRow coreRow = volume.stream()
                .filter(v -> v.weekStart().isEqual(expectedWeek) && v.muscleGroup() == MuscleGroup.CORE)
                .findFirst().orElseThrow();

        assertEquals(3L, chestRow.workingSets());
        assertEquals(0, new BigDecimal("1500.00").compareTo(chestRow.totalVolumeKg()));
        assertEquals(0L, coreRow.workingSets());
        assertEquals(0, BigDecimal.ZERO.compareTo(coreRow.totalVolumeKg()));
    }
}