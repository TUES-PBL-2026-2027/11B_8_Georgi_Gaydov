package com.setforge.data.postgres;

import com.setforge.domain.model.ExercisePrRow;
import com.setforge.domain.model.MuscleGroup;
import com.setforge.domain.model.WeeklyVolumeRow;
import com.setforge.domain.repository.AnalyticsRepository;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public class PostgresAnalyticsRepository implements AnalyticsRepository {
    private final ConnectionProvider connectionProvider;

    public PostgresAnalyticsRepository(ConnectionProvider connectionProvider) {
        this.connectionProvider = Objects.requireNonNull(connectionProvider, "connectionProvider is required.");
    }

    @Override
    public List<ExercisePrRow> findExercisePrLeaderboard() {
        String sql = """
                SELECT pr_rank, exercise_id, exercise_name, muscle_group, session_id, session_name,
                       weight_kg, reps, rpe, est_1rm, logged_at
                FROM v_exercise_pr_leaderboard
                ORDER BY exercise_id ASC, pr_rank ASC, session_id ASC
                """;
        return connectionProvider.execute(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(sql);
                 ResultSet rs = ps.executeQuery()) {
                List<ExercisePrRow> rows = new ArrayList<>();
                while (rs.next()) {
                    rows.add(new ExercisePrRow(
                            rs.getInt("pr_rank"),
                            rs.getInt("exercise_id"),
                            rs.getString("exercise_name"),
                            MuscleGroup.valueOf(rs.getString("muscle_group")),
                            rs.getInt("session_id"),
                            rs.getString("session_name"),
                            rs.getBigDecimal("weight_kg"),
                            rs.getInt("reps"),
                            rs.getBigDecimal("rpe"),
                            rs.getBigDecimal("est_1rm"),
                            rs.getObject("logged_at", OffsetDateTime.class)));
                }
                return List.copyOf(rows);
            }
        });
    }

    @Override
    public List<WeeklyVolumeRow> findWeeklyMuscleVolume() {
        String sql = """
                SELECT week_start, muscle_group, working_sets, total_volume_kg
                FROM v_weekly_muscle_volume
                ORDER BY week_start DESC, muscle_group ASC
                """;
        return connectionProvider.execute(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(sql);
                 ResultSet rs = ps.executeQuery()) {
                List<WeeklyVolumeRow> rows = new ArrayList<>();
                while (rs.next()) {
                    rows.add(new WeeklyVolumeRow(
                            rs.getObject("week_start", OffsetDateTime.class),
                            MuscleGroup.valueOf(rs.getString("muscle_group")),
                            rs.getLong("working_sets"),
                            rs.getBigDecimal("total_volume_kg")));
                }
                return List.copyOf(rows);
            }
        });
    }
}