package com.setforge.domain;

import com.setforge.domain.model.SetLog;
import com.setforge.domain.model.TemplateExercise;
import com.setforge.domain.progression.DoubleProgressionStrategy;
import com.setforge.domain.progression.LinearProgressionStrategy;
import com.setforge.domain.progression.ProgressionStrategy;
import com.setforge.domain.progression.RpeDeloadStrategy;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ProgressionStrategyTest {
    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-12-23T10:00:00Z");

    private final ProgressionStrategy linear = new LinearProgressionStrategy();
    private final ProgressionStrategy doubleProgression = new DoubleProgressionStrategy();
    private final ProgressionStrategy rpeDeload = new RpeDeloadStrategy();

    @Test
    void linear_boundaryAvgRpe9_0IncreasesAnd9_1Holds() {
        TemplateExercise target = new TemplateExercise(1, 1, 1, 3, 5, 5, new BigDecimal("80.00"));

        List<SetLog> atBoundary = List.of(set(1, "80.00", 5, "9.0"), set(2, "80.00", 5, "9.0"), set(3, "80.00", 5, "9.0"));
        List<SetLog> aboveBoundary = List.of(set(1, "80.00", 5, "9.1"), set(2, "80.00", 5, "9.1"), set(3, "80.00", 5, "9.1"));

        assertKg("82.50", linear.calculateNextWeight(target, atBoundary));
        assertKg("80.00", linear.calculateNextWeight(target, aboveBoundary));
    }

    @Test
    void doubleProgression_allSetsAtMaxRepsIncreasesAndOneBelowHolds() {
        TemplateExercise target = new TemplateExercise(1, 1, 1, 3, 8, 12, new BigDecimal("50.00"));

        List<SetLog> allMax = List.of(set(1, "50.00", 12, "8.5"), set(2, "50.00", 12, "8.5"), set(3, "50.00", 12, "8.5"));
        List<SetLog> oneShort = List.of(set(1, "50.00", 12, "8.5"), set(2, "50.00", 12, "8.5"), set(3, "50.00", 11, "8.5"));

        assertKg("52.50", doubleProgression.calculateNextWeight(target, allMax));
        assertKg("50.00", doubleProgression.calculateNextWeight(target, oneShort));
    }

    @Test
    void rpeDeload_checksAllRpeBoundariesAndPlateRounding() {
        TemplateExercise target = new TemplateExercise(1, 1, 1, 3, 5, 8, new BigDecimal("62.50"));

        // 8.0 -> +2.5 kg, 8.1 and 9.4 -> hold, 9.5 -> 62.5 * 0.90 = 56.25 -> rounds to 57.50
        assertKg("65.00", rpeDeload.calculateNextWeight(target, threeSetsAt(5, "8.0")));
        assertKg("62.50", rpeDeload.calculateNextWeight(target, threeSetsAt(5, "8.1")));
        assertKg("62.50", rpeDeload.calculateNextWeight(target, threeSetsAt(5, "9.4")));
        assertKg("57.50", rpeDeload.calculateNextWeight(target, threeSetsAt(5, "9.5")));
    }

    @Test
    void rpeDeload_partialSetsOrMissedMinRepsDeloads() {
        TemplateExercise target = new TemplateExercise(1, 1, 1, 3, 5, 8, new BigDecimal("62.50"));

        List<SetLog> partialSets = List.of(set(1, "62.50", 5, "7.0"), set(2, "62.50", 5, "7.0"));
        List<SetLog> missedRep = List.of(set(1, "62.50", 5, "7.0"), set(2, "62.50", 4, "7.0"), set(3, "62.50", 5, "7.0"));

        assertKg("57.50", rpeDeload.calculateNextWeight(target, partialSets));
        assertKg("57.50", rpeDeload.calculateNextWeight(target, missedRep));
    }

    @Test
    void rpeDeload_minimumPlateAndZeroKgStayUnchanged() {
        TemplateExercise minPlate = new TemplateExercise(1, 1, 1, 3, 5, 8, new BigDecimal("2.50"));
        TemplateExercise bodyweight = new TemplateExercise(1, 1, 1, 3, 5, 8, new BigDecimal("0.00"));

        assertKg("2.50", rpeDeload.calculateNextWeight(minPlate, threeSetsAt(5, "9.5")));
        assertKg("0.00", rpeDeload.calculateNextWeight(bodyweight, threeSetsAt(5, "9.5")));
    }

    @Test
    void strategies_rejectEmptyPerformedSets() {
        TemplateExercise target = new TemplateExercise(1, 1, 1, 3, 5, 5, new BigDecimal("60.00"));
        assertThrows(IllegalArgumentException.class, () -> linear.calculateNextWeight(target, List.of()));
        assertThrows(IllegalArgumentException.class, () -> doubleProgression.calculateNextWeight(target, List.of()));
        assertThrows(IllegalArgumentException.class, () -> rpeDeload.calculateNextWeight(target, List.of()));
    }

    @Test
    void estimateOneRepMax_matchesEpleyRulesAndBoundaries() {
        assertKg("100.00", set(1, "100.00", 1, "9.0").estimateOneRepMax());
        assertKg("116.67", set(1, "100.00", 5, "8.0").estimateOneRepMax());
        assertKg("0.00", set(1, "0.00", 10, "7.5").estimateOneRepMax());
    }

    private static List<SetLog> threeSetsAt(int reps, String rpe) {
        return List.of(set(1, "62.50", reps, rpe), set(2, "62.50", reps, rpe), set(3, "62.50", reps, rpe));
    }

    private static SetLog set(int num, String weight, int reps, String rpe) {
        return new SetLog(num, 1, 1, num, new BigDecimal(weight), reps, new BigDecimal(rpe), NOW);
    }

    private static void assertKg(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual),
                "Expected " + expected + " kg but got " + actual + " kg");
    }
}