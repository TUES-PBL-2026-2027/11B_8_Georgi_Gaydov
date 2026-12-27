package com.setforge.domain.repository;

import com.setforge.domain.model.ExercisePrRow;
import com.setforge.domain.model.WeeklyVolumeRow;
import java.util.List;

public interface AnalyticsRepository {
    List<ExercisePrRow> findExercisePrLeaderboard();

    List<WeeklyVolumeRow> findWeeklyMuscleVolume();
}
