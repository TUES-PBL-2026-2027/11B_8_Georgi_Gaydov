package com.setforge.data.postgres;

import com.setforge.domain.exception.NotFoundException;
import com.setforge.domain.model.ProgressionType;
import com.setforge.domain.model.TemplateExercise;
import com.setforge.domain.model.WorkoutTemplate;
import com.setforge.domain.repository.TemplateRepository;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public class PostgresTemplateRepository implements TemplateRepository {
    private final ConnectionProvider connectionProvider;

    public PostgresTemplateRepository(ConnectionProvider connectionProvider) {
        this.connectionProvider = Objects.requireNonNull(connectionProvider, "connectionProvider is required.");
    }

    @Override
    public WorkoutTemplate save(WorkoutTemplate template) {
        String sql = """
                INSERT INTO workout_templates (name, progression_type, created_at)
                VALUES (?, ?, ?)
                RETURNING template_id
                """;
        return connectionProvider.runInTransaction(() -> connectionProvider.execute(conn -> {
            int templateId;
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, template.getName());
                ps.setString(2, template.getProgressionType().name());
                ps.setObject(3, template.getCreatedAt());
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    templateId = rs.getInt("template_id");
                }
            }
            insertItems(conn, templateId, template.getExercises());
            return template.withId(templateId);
        }));
    }

    @Override
    public WorkoutTemplate update(WorkoutTemplate template) {
        String updateSql = """
                UPDATE workout_templates
                SET name = ?, progression_type = ?
                WHERE template_id = ?
                """;
        String deleteItemsSql = "DELETE FROM template_exercises WHERE template_id = ?";
        return connectionProvider.runInTransaction(() -> connectionProvider.execute(conn -> {
            int templateId = template.getTemplateId();
            try (PreparedStatement ps = conn.prepareStatement(updateSql)) {
                ps.setString(1, template.getName());
                ps.setString(2, template.getProgressionType().name());
                ps.setInt(3, templateId);
                if (ps.executeUpdate() == 0) {
                    throw new NotFoundException("Template not found: " + templateId);
                }
            }
            try (PreparedStatement ps = conn.prepareStatement(deleteItemsSql)) {
                ps.setInt(1, templateId);
                ps.executeUpdate();
            }
            insertItems(conn, templateId, template.getExercises());
            return template.withId(templateId);
        }));
    }

    @Override
    public Optional<WorkoutTemplate> findById(int templateId) {
        String headerSql = """
                SELECT template_id, name, progression_type, created_at
                FROM workout_templates
                WHERE template_id = ?
                """;
        String itemsSql = """
                SELECT template_id, exercise_id, sort_order, target_sets, min_reps, max_reps, working_weight_kg
                FROM template_exercises
                WHERE template_id = ?
                ORDER BY sort_order ASC
                """;
        return connectionProvider.execute(conn -> {
            int id;
            String name;
            ProgressionType type;
            OffsetDateTime createdAt;
            try (PreparedStatement ps = conn.prepareStatement(headerSql)) {
                ps.setInt(1, templateId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Optional.empty();
                    }
                    id = rs.getInt("template_id");
                    name = rs.getString("name");
                    type = ProgressionType.valueOf(rs.getString("progression_type"));
                    createdAt = rs.getObject("created_at", OffsetDateTime.class);
                }
            }
            List<TemplateExercise> items = new ArrayList<>();
            try (PreparedStatement ps = conn.prepareStatement(itemsSql)) {
                ps.setInt(1, templateId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        items.add(mapItem(rs));
                    }
                }
            }
            return Optional.of(new WorkoutTemplate(id, name, type, createdAt, items));
        });
    }

    @Override
    public List<WorkoutTemplate> findAll() {
        String headerSql = """
                SELECT template_id, name, progression_type, created_at
                FROM workout_templates
                ORDER BY template_id ASC
                """;
        String itemsSql = """
                SELECT template_id, exercise_id, sort_order, target_sets, min_reps, max_reps, working_weight_kg
                FROM template_exercises
                ORDER BY template_id ASC, sort_order ASC
                """;
        return connectionProvider.execute(conn -> {
            Map<Integer, List<TemplateExercise>> itemsByTemplate = new HashMap<>();
            try (PreparedStatement ps = conn.prepareStatement(itemsSql);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    TemplateExercise item = mapItem(rs);
                    itemsByTemplate.computeIfAbsent(item.getTemplateId(), k -> new ArrayList<>()).add(item);
                }
            }
            List<WorkoutTemplate> templates = new ArrayList<>();
            try (PreparedStatement ps = conn.prepareStatement(headerSql);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int id = rs.getInt("template_id");
                    templates.add(new WorkoutTemplate(
                            id,
                            rs.getString("name"),
                            ProgressionType.valueOf(rs.getString("progression_type")),
                            rs.getObject("created_at", OffsetDateTime.class),
                            itemsByTemplate.getOrDefault(id, List.of())));
                }
            }
            return List.copyOf(templates);
        });
    }

    @Override
    public boolean deleteById(int templateId) {
        String sql = "DELETE FROM workout_templates WHERE template_id = ?";
        return connectionProvider.execute(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, templateId);
                return ps.executeUpdate() > 0;
            }
        });
    }

    @Override
    public void updateTargetWeight(int templateId, int exerciseId, BigDecimal newWeightKg) {
        String sql = """
                UPDATE template_exercises
                SET working_weight_kg = ?
                WHERE template_id = ? AND exercise_id = ?
                """;
        connectionProvider.execute(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setBigDecimal(1, newWeightKg);
                ps.setInt(2, templateId);
                ps.setInt(3, exerciseId);
                if (ps.executeUpdate() == 0) {
                    throw new NotFoundException("Exercise " + exerciseId + " not found in template " + templateId);
                }
                return null;
            }
        });
    }

    @Override
    public boolean existsByExerciseId(int exerciseId) {
        String sql = "SELECT 1 FROM template_exercises WHERE exercise_id = ? LIMIT 1";
        return connectionProvider.execute(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, exerciseId);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next();
                }
            }
        });
    }

    private static void insertItems(Connection conn, int templateId, List<TemplateExercise> items) throws SQLException {
        if (items.isEmpty()) {
            return;
        }
        String sql = """
                INSERT INTO template_exercises
                    (template_id, exercise_id, sort_order, target_sets, min_reps, max_reps, working_weight_kg)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (TemplateExercise item : items) {
                ps.setInt(1, templateId);
                ps.setInt(2, item.getExerciseId());
                ps.setInt(3, item.getSortOrder());
                ps.setInt(4, item.getTargetSets());
                ps.setInt(5, item.getMinReps());
                ps.setInt(6, item.getMaxReps());
                ps.setBigDecimal(7, item.getWorkingWeightKg());
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    private static TemplateExercise mapItem(ResultSet rs) throws SQLException {
        return new TemplateExercise(
                rs.getInt("template_id"),
                rs.getInt("exercise_id"),
                rs.getInt("sort_order"),
                rs.getInt("target_sets"),
                rs.getInt("min_reps"),
                rs.getInt("max_reps"),
                rs.getBigDecimal("working_weight_kg"));
    }
}