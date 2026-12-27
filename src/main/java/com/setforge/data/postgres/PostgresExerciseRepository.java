package com.setforge.data.postgres;

import com.setforge.domain.exception.NotFoundException;
import com.setforge.domain.model.Equipment;
import com.setforge.domain.model.Exercise;
import com.setforge.domain.model.MuscleGroup;
import com.setforge.domain.repository.ExerciseRepository;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public class PostgresExerciseRepository implements ExerciseRepository {
    private final ConnectionProvider connectionProvider;

    public PostgresExerciseRepository(ConnectionProvider connectionProvider) {
        this.connectionProvider = Objects.requireNonNull(connectionProvider, "connectionProvider is required.");
    }

    @Override
    public Exercise save(Exercise exercise) {
        String sql = """
                INSERT INTO exercises (name, muscle_group, equipment, created_at)
                VALUES (?, ?, ?, ?)
                RETURNING exercise_id
                """;
        return connectionProvider.execute(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, exercise.getName());
                ps.setString(2, exercise.getMuscleGroup().name());
                ps.setString(3, exercise.getEquipment().name());
                ps.setObject(4, exercise.getCreatedAt());
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    return exercise.withId(rs.getInt("exercise_id"));
                }
            }
        });
    }

    @Override
    public Exercise update(Exercise exercise) {
        String sql = """
                UPDATE exercises
                SET name = ?, muscle_group = ?, equipment = ?
                WHERE exercise_id = ?
                """;
        return connectionProvider.execute(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, exercise.getName());
                ps.setString(2, exercise.getMuscleGroup().name());
                ps.setString(3, exercise.getEquipment().name());
                ps.setInt(4, exercise.getExerciseId());
                if (ps.executeUpdate() == 0) {
                    throw new NotFoundException("Exercise not found: " + exercise.getExerciseId());
                }
                return exercise.copy();
            }
        });
    }

    @Override
    public Optional<Exercise> findById(int exerciseId) {
        String sql = """
                SELECT exercise_id, name, muscle_group, equipment, created_at
                FROM exercises
                WHERE exercise_id = ?
                """;
        return connectionProvider.execute(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, exerciseId);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
                }
            }
        });
    }

    @Override
    public List<Exercise> findAll() {
        String sql = """
                SELECT exercise_id, name, muscle_group, equipment, created_at
                FROM exercises
                ORDER BY exercise_id ASC
                """;
        return connectionProvider.execute(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(sql);
                 ResultSet rs = ps.executeQuery()) {
                List<Exercise> results = new ArrayList<>();
                while (rs.next()) {
                    results.add(mapRow(rs));
                }
                return List.copyOf(results);
            }
        });
    }

    @Override
    public boolean deleteById(int exerciseId) {
        String sql = "DELETE FROM exercises WHERE exercise_id = ?";
        return connectionProvider.execute(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, exerciseId);
                return ps.executeUpdate() > 0;
            }
        });
    }

    private static Exercise mapRow(ResultSet rs) throws SQLException {
        return new Exercise(
                rs.getInt("exercise_id"),
                rs.getString("name"),
                MuscleGroup.valueOf(rs.getString("muscle_group")),
                Equipment.valueOf(rs.getString("equipment")),
                rs.getObject("created_at", OffsetDateTime.class));
    }
}