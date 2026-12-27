package com.setforge.service;

import com.setforge.data.memory.InMemoryExerciseRepository;
import com.setforge.data.memory.InMemoryMilestoneRepository;
import com.setforge.data.memory.InMemorySessionRepository;
import com.setforge.data.memory.InMemoryTemplateRepository;
import com.setforge.domain.exception.InvalidSessionStateException;
import com.setforge.domain.exception.NotFoundException;
import com.setforge.domain.model.Equipment;
import com.setforge.domain.model.Exercise;
import com.setforge.domain.model.MilestoneType;
import com.setforge.domain.model.MuscleGroup;
import com.setforge.domain.model.ProgressionType;
import com.setforge.domain.model.SessionMilestone;
import com.setforge.domain.model.SessionStatus;
import com.setforge.domain.model.SetLog;
import com.setforge.domain.model.WorkoutSession;
import com.setforge.domain.model.WorkoutTemplate;
import com.setforge.domain.progression.DoubleProgressionStrategy;
import com.setforge.domain.progression.LinearProgressionStrategy;
import com.setforge.domain.progression.ProgressionStrategy;
import com.setforge.domain.progression.RpeDeloadStrategy;
import com.setforge.service.TemplateService.TemplateItemInput;
import com.setforge.service.WorkoutSessionService.SessionCompletionResult;
import com.setforge.service.observer.MilestoneDetectionObserver;
import com.setforge.service.observer.ProgressionTargetObserver;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkoutSessionServiceTest {
    private InMemoryExerciseRepository exerciseRepo;
    private InMemoryTemplateRepository templateRepo;
    private InMemorySessionRepository sessionRepo;
    private InMemoryMilestoneRepository milestoneRepo;

    private ExerciseService exerciseService;
    private TemplateService templateService;
    private WorkoutSessionService sessionService;

    private Exercise bench;
    private Exercise squat;
    private Exercise pullUp;

    @BeforeEach
    void setUp() {
        exerciseRepo = new InMemoryExerciseRepository();
        templateRepo = new InMemoryTemplateRepository();
        sessionRepo = new InMemorySessionRepository();
        milestoneRepo = new InMemoryMilestoneRepository();

        Map<ProgressionType, ProgressionStrategy> strategies = Map.of(
                ProgressionType.LINEAR, new LinearProgressionStrategy(),
                ProgressionType.DOUBLE_PROGRESSION, new DoubleProgressionStrategy(),
                ProgressionType.RPE_DELOAD, new RpeDeloadStrategy());

        TransactionRunner noOpTx = new TransactionRunner() {
            @Override
            public <T> T runInTransaction(Supplier<T> work) {
                return work.get();
            }
        };
        exerciseService = new ExerciseService(exerciseRepo, templateRepo, sessionRepo, milestoneRepo);
        templateService = new TemplateService(templateRepo, exerciseRepo);
        sessionService = new WorkoutSessionService(
                sessionRepo,
                templateRepo,
                exerciseRepo,
                milestoneRepo,
                noOpTx,
                List.of(
                        new ProgressionTargetObserver(templateRepo, milestoneRepo, strategies),
                        new MilestoneDetectionObserver(sessionRepo, milestoneRepo)));

        bench = exerciseService.createExercise("Bench Press", MuscleGroup.CHEST, Equipment.BARBELL);
        squat = exerciseService.createExercise("Back Squat", MuscleGroup.LEGS, Equipment.BARBELL);
        pullUp = exerciseService.createExercise("Pull Up", MuscleGroup.BACK, Equipment.BODYWEIGHT);
    }

    @Test
    void createSession_initializesPlannedStatusWithCreatedAtAndNullStartedCompletedTimestamps() {
        WorkoutSession session = sessionService.createSession(null, "Blank Push");

        assertEquals(SessionStatus.PLANNED, session.getStatus());
        assertNotNull(session.getCreatedAt());
        assertNull(session.getStartedAt());
        assertNull(session.getCompletedAt());
    }

    @Test
    void completeSession_linearTargetMet_increasesWorkingWeightAndCreatesMilestone() {
        WorkoutTemplate tpl = templateService.createTemplate("Push A", ProgressionType.LINEAR,
                List.of(new TemplateItemInput(1, bench.getExerciseId(), 3, 5, 5, new BigDecimal("80.00"))));

        WorkoutSession session = sessionService.createSession(tpl.getTemplateId(), "Day 1");
        sessionService.startSession(session.getSessionId());
        logSets(session.getSessionId(), bench.getExerciseId(), 3, "80.00", 5, "9.0");

        SessionCompletionResult result = sessionService.completeSession(session.getSessionId());

        assertEquals(SessionStatus.COMPLETED, result.session().getStatus());
        assertKg("82.50", templateService.getTemplate(tpl.getTemplateId()).getExercises().getFirst().getWorkingWeightKg());
        assertTrue(hasMilestone(result.milestones(), bench.getExerciseId(), MilestoneType.TARGET_WEIGHT_UP));
        assertTrue(hasMilestone(result.milestones(), bench.getExerciseId(), MilestoneType.NEW_EST_1RM_PR));
    }

    @Test
    void completeSession_linearWithMissedSetsOrHighRpe_keepsWeightUnchanged() {
        WorkoutTemplate tplMissed = templateService.createTemplate("Linear Missed", ProgressionType.LINEAR,
                List.of(new TemplateItemInput(1, bench.getExerciseId(), 3, 5, 5, new BigDecimal("80.00"))));
        WorkoutSession s1 = startSession(tplMissed.getTemplateId(), "Missed");
        logSets(s1.getSessionId(), bench.getExerciseId(), 2, "80.00", 5, "7.0");
        SessionCompletionResult r1 = sessionService.completeSession(s1.getSessionId());

        assertKg("80.00", templateService.getTemplate(tplMissed.getTemplateId()).getExercises().getFirst().getWorkingWeightKg());
        assertEquals(false, hasMilestone(r1.milestones(), bench.getExerciseId(), MilestoneType.TARGET_WEIGHT_UP));

        WorkoutTemplate tplHighRpe = templateService.createTemplate("Linear High RPE", ProgressionType.LINEAR,
                List.of(new TemplateItemInput(1, squat.getExerciseId(), 3, 5, 5, new BigDecimal("100.00"))));
        WorkoutSession s2 = startSession(tplHighRpe.getTemplateId(), "High RPE");
        logSets(s2.getSessionId(), squat.getExerciseId(), 3, "100.00", 5, "9.1");
        SessionCompletionResult r2 = sessionService.completeSession(s2.getSessionId());

        assertKg("100.00", templateService.getTemplate(tplHighRpe.getTemplateId()).getExercises().getFirst().getWorkingWeightKg());
        assertEquals(false, hasMilestone(r2.milestones(), squat.getExerciseId(), MilestoneType.TARGET_WEIGHT_UP));
    }

    @Test
    void completeSession_doubleProgressionPartialMaxReps_keepsWeightFixed() {
        WorkoutTemplate tpl = templateService.createTemplate("Double", ProgressionType.DOUBLE_PROGRESSION,
                List.of(new TemplateItemInput(1, bench.getExerciseId(), 3, 8, 12, new BigDecimal("50.00"))));
        WorkoutSession s = startSession(tpl.getTemplateId(), "Partial Max");
        sessionService.logSet(s.getSessionId(), bench.getExerciseId(), new BigDecimal("50.00"), 12, new BigDecimal("8.0"));
        sessionService.logSet(s.getSessionId(), bench.getExerciseId(), new BigDecimal("50.00"), 12, new BigDecimal("8.5"));
        sessionService.logSet(s.getSessionId(), bench.getExerciseId(), new BigDecimal("50.00"), 11, new BigDecimal("9.0"));

        SessionCompletionResult result = sessionService.completeSession(s.getSessionId());

        assertKg("50.00", templateService.getTemplate(tpl.getTemplateId()).getExercises().getFirst().getWorkingWeightKg());
        assertEquals(false, hasMilestone(result.milestones(), bench.getExerciseId(), MilestoneType.TARGET_WEIGHT_UP));
    }

    @Test
    void completeSession_rpeDeloadBands_increasesAtLowRpeHoldsAtMidDeloadsAndRoundsAtHighRpe() {
        WorkoutTemplate tplUp = templateService.createTemplate("RPE Up", ProgressionType.RPE_DELOAD,
                List.of(new TemplateItemInput(1, bench.getExerciseId(), 3, 5, 8, new BigDecimal("62.50"))));
        WorkoutSession sUp = startSession(tplUp.getTemplateId(), "Up");
        logSets(sUp.getSessionId(), bench.getExerciseId(), 3, "62.50", 5, "8.0");
        SessionCompletionResult rUp = sessionService.completeSession(sUp.getSessionId());
        assertKg("65.00", templateService.getTemplate(tplUp.getTemplateId()).getExercises().getFirst().getWorkingWeightKg());
        assertTrue(hasMilestone(rUp.milestones(), bench.getExerciseId(), MilestoneType.TARGET_WEIGHT_UP));

        WorkoutTemplate tplHold = templateService.createTemplate("RPE Hold", ProgressionType.RPE_DELOAD,
                List.of(new TemplateItemInput(1, bench.getExerciseId(), 3, 5, 8, new BigDecimal("62.50"))));
        WorkoutSession sHold = startSession(tplHold.getTemplateId(), "Hold");
        logSets(sHold.getSessionId(), bench.getExerciseId(), 3, "62.50", 5, "8.5");
        SessionCompletionResult rHold = sessionService.completeSession(sHold.getSessionId());
        assertKg("62.50", templateService.getTemplate(tplHold.getTemplateId()).getExercises().getFirst().getWorkingWeightKg());
        assertEquals(false, hasMilestone(rHold.milestones(), bench.getExerciseId(), MilestoneType.DELOAD_TRIGGERED));
        assertEquals(false, hasMilestone(rHold.milestones(), bench.getExerciseId(), MilestoneType.TARGET_WEIGHT_UP));

        WorkoutTemplate tplDeload = templateService.createTemplate("RPE Deload", ProgressionType.RPE_DELOAD,
                List.of(new TemplateItemInput(1, bench.getExerciseId(), 3, 5, 8, new BigDecimal("62.50"))));
        WorkoutSession sDeload = startSession(tplDeload.getTemplateId(), "Deload");
        logSets(sDeload.getSessionId(), bench.getExerciseId(), 3, "62.50", 5, "9.5");
        SessionCompletionResult rDeload = sessionService.completeSession(sDeload.getSessionId());
        assertKg("57.50", templateService.getTemplate(tplDeload.getTemplateId()).getExercises().getFirst().getWorkingWeightKg());
        assertTrue(hasMilestone(rDeload.milestones(), bench.getExerciseId(), MilestoneType.DELOAD_TRIGGERED));
    }

    @Test
    void completeSession_skippedTemplateExerciseWithZeroSets_leavesWeightUnchangedAndNoDeloadMilestone() {
        WorkoutTemplate tpl = templateService.createTemplate("RPE Two", ProgressionType.RPE_DELOAD, List.of(
                new TemplateItemInput(1, bench.getExerciseId(), 3, 5, 8, new BigDecimal("80.00")),
                new TemplateItemInput(2, squat.getExerciseId(), 3, 5, 8, new BigDecimal("100.00"))));

        WorkoutSession session = startSession(tpl.getTemplateId(), "Bench Only");
        logSets(session.getSessionId(), bench.getExerciseId(), 3, "80.00", 5, "7.5");

        SessionCompletionResult result = sessionService.completeSession(session.getSessionId());
        WorkoutTemplate updated = templateService.getTemplate(tpl.getTemplateId());

        assertKg("82.50", updated.getExercises().get(0).getWorkingWeightKg());
        assertKg("100.00", updated.getExercises().get(1).getWorkingWeightKg());
        assertEquals(false, hasMilestone(result.milestones(), squat.getExerciseId(), MilestoneType.DELOAD_TRIGGERED));
    }

    @Test
    void completeSession_zeroKgBodyweightOrMinimumPlateDeload_skipsPrAndNoOpDeloadMilestone() {
        WorkoutTemplate tpl = templateService.createTemplate("Min Weights", ProgressionType.RPE_DELOAD, List.of(
                new TemplateItemInput(1, pullUp.getExerciseId(), 3, 5, 10, new BigDecimal("0.00")),
                new TemplateItemInput(2, bench.getExerciseId(), 3, 5, 10, new BigDecimal("2.50"))));

        WorkoutSession session = startSession(tpl.getTemplateId(), "Light");
        logSets(session.getSessionId(), pullUp.getExerciseId(), 3, "0.00", 8, "10.0");
        logSets(session.getSessionId(), bench.getExerciseId(), 3, "2.50", 5, "10.0");

        SessionCompletionResult result = sessionService.completeSession(session.getSessionId());

        assertEquals(false, hasMilestone(result.milestones(), pullUp.getExerciseId(), MilestoneType.NEW_EST_1RM_PR));
        assertEquals(false, hasMilestone(result.milestones(), pullUp.getExerciseId(), MilestoneType.DELOAD_TRIGGERED));
        assertEquals(false, hasMilestone(result.milestones(), bench.getExerciseId(), MilestoneType.DELOAD_TRIGGERED));
        assertTrue(hasMilestone(result.milestones(), bench.getExerciseId(), MilestoneType.NEW_EST_1RM_PR));
    }

    @Test
    void logOrDeleteSet_whenSessionCompletedOrCancelled_throwsInvalidSessionStateException() {
        WorkoutSession completed = startSession(null, "Done");
        SetLog logged = sessionService.logSet(completed.getSessionId(), bench.getExerciseId(), new BigDecimal("80.00"), 5, new BigDecimal("8.0"));
        sessionService.completeSession(completed.getSessionId());

        assertThrows(InvalidSessionStateException.class,
                () -> sessionService.logSet(completed.getSessionId(), bench.getExerciseId(), new BigDecimal("80.00"), 5, new BigDecimal("8.0")));
        assertThrows(InvalidSessionStateException.class,
                () -> sessionService.deleteSet(completed.getSessionId(), logged.getSetId()));

        WorkoutSession cancelled = sessionService.createSession(null, "Skipped");
        sessionService.cancelSession(cancelled.getSessionId());

        assertThrows(InvalidSessionStateException.class,
                () -> sessionService.logSet(cancelled.getSessionId(), bench.getExerciseId(), new BigDecimal("80.00"), 5, new BigDecimal("8.0")));
        assertThrows(InvalidSessionStateException.class,
                () -> sessionService.deleteSet(cancelled.getSessionId(), 1));
    }

    @Test
    void completeSession_whenAlreadyCompletedOrCancelled_throwsInvalidSessionStateException() {
        WorkoutSession completed = startSession(null, "Done");
        sessionService.completeSession(completed.getSessionId());
        assertThrows(InvalidSessionStateException.class, () -> sessionService.completeSession(completed.getSessionId()));

        WorkoutSession cancelled = sessionService.createSession(null, "Cancelled");
        sessionService.cancelSession(cancelled.getSessionId());
        assertThrows(InvalidSessionStateException.class, () -> sessionService.completeSession(cancelled.getSessionId()));
    }

    @Test
    void logSet_withNegativeWeightOrOutOfRangeRpe_throwsIllegalArgumentException() {
        WorkoutSession session = startSession(null, "Validation");

        assertThrows(IllegalArgumentException.class,
                () -> sessionService.logSet(session.getSessionId(), bench.getExerciseId(), new BigDecimal("-0.01"), 5, new BigDecimal("8.0")));
        assertThrows(IllegalArgumentException.class,
                () -> sessionService.logSet(session.getSessionId(), bench.getExerciseId(), new BigDecimal("80.00"), 5, new BigDecimal("0.9")));
        assertThrows(IllegalArgumentException.class,
                () -> sessionService.logSet(session.getSessionId(), bench.getExerciseId(), new BigDecimal("80.00"), 5, new BigDecimal("10.1")));
        assertThrows(IllegalArgumentException.class,
                () -> sessionService.logSet(session.getSessionId(), bench.getExerciseId(), new BigDecimal("80.00"), 0, new BigDecimal("8.0")));
    }

    @Test
    void deleteSet_belongingToDifferentSession_throwsNotFoundException() {
        WorkoutSession s1 = startSession(null, "S1");
        WorkoutSession s2 = startSession(null, "S2");
        SetLog setInS1 = sessionService.logSet(s1.getSessionId(), bench.getExerciseId(), new BigDecimal("80.00"), 5, new BigDecimal("8.0"));

        assertThrows(NotFoundException.class, () -> sessionService.deleteSet(s2.getSessionId(), setInS1.getSetId()));
        assertEquals(1, sessionService.getSessionDetails(s1.getSessionId()).session().getSets().size());
    }

    @Test
    void deleteSet_thenLogNewSet_usesMaxSetNumberPlusOneWithoutCollision() {
        WorkoutSession session = startSession(null, "Numbering");
        SetLog first = sessionService.logSet(session.getSessionId(), bench.getExerciseId(), new BigDecimal("80.00"), 5, new BigDecimal("8.0"));
        SetLog second = sessionService.logSet(session.getSessionId(), bench.getExerciseId(), new BigDecimal("80.00"), 5, new BigDecimal("8.0"));
        sessionService.deleteSet(session.getSessionId(), first.getSetId());
        SetLog third = sessionService.logSet(session.getSessionId(), bench.getExerciseId(), new BigDecimal("80.00"), 5, new BigDecimal("8.5"));

        assertEquals(2, second.getSetNumber());
        assertEquals(3, third.getSetNumber());
    }

    @Test
    void completeSession_multipleBeatingSetsInSameSession_createsSingleBestPrMilestone() {
        WorkoutSession session = startSession(null, "Big Day");
        sessionService.logSet(session.getSessionId(), bench.getExerciseId(), new BigDecimal("100.00"), 5, new BigDecimal("8.0"));
        sessionService.logSet(session.getSessionId(), bench.getExerciseId(), new BigDecimal("110.00"), 5, new BigDecimal("9.0"));
        sessionService.logSet(session.getSessionId(), bench.getExerciseId(), new BigDecimal("105.00"), 5, new BigDecimal("8.5"));

        SessionCompletionResult result = sessionService.completeSession(session.getSessionId());
        List<SessionMilestone> prMilestones = result.milestones().stream()
                .filter(m -> m.getType() == MilestoneType.NEW_EST_1RM_PR)
                .toList();

        assertEquals(1, prMilestones.size());
        assertTrue(prMilestones.getFirst().getMessage().contains("128.33"));
    }

    @Test
    void completeSession_outOfOrderSessionIds_comparesAgainstCompletedSessionsExcludingCurrent() {
        WorkoutSession earlierCreated = sessionService.createSession(null, "Created First");
        WorkoutSession laterCreated = startSession(null, "Created Second");

        sessionService.logSet(laterCreated.getSessionId(), bench.getExerciseId(), new BigDecimal("100.00"), 5, new BigDecimal("8.0"));
        SessionCompletionResult rLater = sessionService.completeSession(laterCreated.getSessionId());
        assertTrue(hasMilestone(rLater.milestones(), bench.getExerciseId(), MilestoneType.NEW_EST_1RM_PR));

        sessionService.startSession(earlierCreated.getSessionId());
        sessionService.logSet(earlierCreated.getSessionId(), bench.getExerciseId(), new BigDecimal("90.00"), 5, new BigDecimal("8.0"));
        SessionCompletionResult rEarlier = sessionService.completeSession(earlierCreated.getSessionId());
        assertEquals(false, hasMilestone(rEarlier.milestones(), bench.getExerciseId(), MilestoneType.NEW_EST_1RM_PR));
    }

    private WorkoutSession startSession(Integer templateId, String name) {
        WorkoutSession s = sessionService.createSession(templateId, name);
        return sessionService.startSession(s.getSessionId());
    }

    private void logSets(int sessionId, int exerciseId, int count, String weight, int reps, String rpe) {
        for (int i = 0; i < count; i++) {
            sessionService.logSet(sessionId, exerciseId, new BigDecimal(weight), reps, new BigDecimal(rpe));
        }
    }

    private static boolean hasMilestone(List<SessionMilestone> list, int exerciseId, MilestoneType type) {
        return list.stream().anyMatch(m -> m.getExerciseId() == exerciseId && m.getType() == type);
    }

    private static void assertKg(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual),
                "Expected " + expected + " kg but got " + actual + " kg");
    }
}