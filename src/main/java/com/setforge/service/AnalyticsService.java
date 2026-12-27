package com.setforge.service;

import com.setforge.domain.model.ExercisePrRow;
import com.setforge.domain.model.WeeklyVolumeRow;
import com.setforge.domain.repository.AnalyticsRepository;
import java.util.List;
import java.util.Objects;

public class AnalyticsService {
    private final AnalyticsRepository analyticsRepository;

    public AnalyticsService(AnalyticsRepository analyticsRepository) {
        this.analyticsRepository = Objects.requireNonNull(analyticsRepository, "analyticsRepository is required.");
    }

    public List<ExercisePrRow> getExercisePrLeaderboard() {
        return analyticsRepository.findExercisePrLeaderboard();
    }

    public List<WeeklyVolumeRow> getWeeklyMuscleVolume() {
        return analyticsRepository.findWeeklyMuscleVolume();
    }
}