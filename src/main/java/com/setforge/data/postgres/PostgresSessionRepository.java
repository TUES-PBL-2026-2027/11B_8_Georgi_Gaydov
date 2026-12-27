package com.setforge.data.postgres;

import com.setforge.domain.exception.NotFoundException;
import com.setforge.domain.model.SessionStatus;
import com.setforge.domain.model.SetLog;
import com.setforge.domain.model.WorkoutSession;
import com.setforge.domain.repository.SessionRepository;
import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public class PostgresSessionRepository implements SessionRepository {
    private final ConnectionProvider connectionProvider;

    public PostgresSessionRepository(ConnectionProvider connectionProvider) {
        this.connectionProvider = Objects.requireNonNull(connectionProvider, "connectionProvider is required.");
    }

    @Override
    public WorkoutSession save(WorkoutSession session) {
        if (session.getSessionId() == 0) {
            String insertSql = """
                    INSERT INTO workout_sessions (template_id, session_name, status, created_at, started_at, completed_at)
                    VALUES (?, ?, ?, ?, ?, ?)
                    RETURNING session_id
                    """;
            return connectionProvider.execute(conn -> {
                try (PreparedStatement ps = conn.prepareStatement(insertSql)) {
                    setNullableInt(ps, 1, session.getTemplateId());
                    ps.setString(2, session.getSessionName());
                    ps.setString(3, session.getStatus().name());
                    ps.setObject(4, session.getCreatedAt());
                    setNullableTimestamp(ps, 5, session.getStartedAt());
                    setNullableTimestamp(ps, 6, session.getCompletedAt());
                    try (ResultSet rs = ps.executeQuery()) {
                        rs.next();
                        return session.withId(rs.getInt("session_id"));
                    }
                }
            });
        }

        String updateSql = """
                UPDATE workout_sessions
                SET template_id = ?, session_name = ?, status = ?, started_at = ?, completed_at = ?
                WHERE session_id = ?
                """;
        return connectionProvider.execute(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(updateSql)) {
                setNullableInt(ps, 1, session.getTemplateId());
                ps.setString(2, session.getSessionName());
                ps.setString(3, session.getStatus().name());
                setNullableTimestamp(ps, 4, session.getStartedAt());
                setNullableTimestamp(ps, 5, session.getCompletedAt());
                ps.setInt(6, session.getSessionId());
                if (ps.executeUpdate() == 0) {
                    throw new NotFoundException("Session not found: " + session.getSessionId());
                }
                return session.copy();
            }
        });
    }

    @Override
    public Optional<WorkoutSession> findByIdWithSets(int sessionId) {
        String headerSql = """
                SELECT session_id, template_id, session_name, status, created_at, started_at, completed_at
                FROM workout_sessions
                WHERE session_id = ?
                """;
        String setsSql = """
                SELECT set_id, session_id, exercise_id, set_number, weight_kg, reps, rpe, logged_at
                FROM set_logs
                WHERE session_id = ?
                ORDER BY logged_at ASC, set_id ASC
                """;
        return connectionProvider.execute(conn -> {
            int id;
            Integer templateId;
            String name;
            SessionStatus status;
            OffsetDateTime createdAt;
            OffsetDateTime startedAt;
            OffsetDateTime completedAt;
            try (PreparedStatement ps = conn.prepareStatement(headerSql)) {
                ps.setInt(1, sessionId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Optional.empty();
                    }
                    id = rs.getInt("session_id");
                    templateId = rs.getObject("template_id", Integer.class);
                    name = rs.getString("session_name");
                    status = SessionStatus.valueOf(rs.getString("status"));
                    createdAt = rs.getObject("created_at", OffsetDateTime.class);
                    startedAt = rs.getObject("started_at", OffsetDateTime.class);
                    completedAt = rs.getObject("completed_at", OffsetDateTime.class);
                }
            }
            List<SetLog> sets = new ArrayList<>();
            try (PreparedStatement ps = conn.prepareStatement(setsSql)) {
                ps.setInt(1, sessionId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        sets.add(mapSet(rs));
                    }
                }
            }
            return Optional.of(new WorkoutSession(id, templateId, name, status, createdAt, startedAt, completedAt, sets));
        });
    }

    @Override
    public List<WorkoutSession> findAll() {
        String headerSql = """
                SELECT session_id, template_id, session_name, status, created_at, started_at, completed_at
                FROM workout_sessions
                ORDER BY created_at DESC, session_id DESC
                """;
        String setsSql = """
                SELECT set_id, session_id, exercise_id, set_number, weight_kg, reps, rpe, logged_at
                FROM set_logs
                ORDER BY session_id ASC, logged_at ASC, set_id ASC
                """;
        return connectionProvider.execute(conn -> {
            Map<Integer, List<SetLog>> setsBySession = new HashMap<>();
            try (PreparedStatement ps = conn.prepareStatement(setsSql);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    SetLog set = mapSet(rs);
                    setsBySession.computeIfAbsent(set.getSessionId(), k -> new ArrayList<>()).add(set);
                }
            }
            List<WorkoutSession> sessions = new ArrayList<>();
            try (PreparedStatement ps = conn.prepareStatement(headerSql);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int id = rs.getInt("session_id");
                    sessions.add(new WorkoutSession(
                            id,
                            rs.getObject("template_id", Integer.class),
                            rs.getString("session_name"),
                            SessionStatus.valueOf(rs.getString("status")),
                            rs.getObject("created_at", OffsetDateTime.class),
                            rs.getObject("started_at", OffsetDateTime.class),
                            rs.getObject("completed_at", OffsetDateTime.class),
                            setsBySession.getOrDefault(id, List.of())));
                }
            }
            return List.copyOf(sessions);
        });
    }

    @Override
    public SetLog saveSet(SetLog setLog) {
        String sql = """
                INSERT INTO set_logs (session_id, exercise_id, set_number, weight_kg, reps, rpe, logged_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                RETURNING set_id
                """;
        return connectionProvider.execute(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, setLog.getSessionId());
                ps.setInt(2, setLog.getExerciseId());
                ps.setInt(3, setLog.getSetNumber());
                ps.setBigDecimal(4, setLog.getWeightKg());
                ps.setInt(5, setLog.getReps());
                ps.setBigDecimal(6, setLog.getRpe());
                ps.setObject(7, setLog.getLoggedAt());
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    return setLog.withId(rs.getInt("set_id"));
                }
            }
        });
    }

    @Override
    public boolean deleteSetById(int sessionId, int setId) {
        String sql = "DELETE FROM set_logs WHERE session_id = ? AND set_id = ?";
        return connectionProvider.execute(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, sessionId);
                ps.setInt(2, setId);
                return ps.executeUpdate() > 0;
            }
        });
    }

    @Override
    public int findMaxSetNumber(int sessionId, int exerciseId) {
        String sql = """
                SELECT COALESCE(MAX(set_number), 0) AS max_num
                FROM set_logs
                WHERE session_id = ? AND exercise_id = ?
                """;
        return connectionProvider.execute(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, sessionId);
                ps.setInt(2, exerciseId);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    return rs.getInt("max_num");
                }
            }
        });
    }

    @Override
    public Optional<BigDecimal> findBestCompletedEst1RmExcludingSession(int exerciseId, int excludedSessionId) {
        String sql = """
                SELECT MAX(
                    CASE
                        WHEN s.reps = 1 THEN s.weight_kg
                        ELSE ROUND(s.weight_kg * (30 + s.reps) / 30.0, 2)
                    END
                ) AS best_1rm
                FROM set_logs s
                JOIN workout_sessions ws ON ws.session_id = s.session_id
                WHERE ws.status = 'COMPLETED'
                  AND s.exercise_id = ?
                  AND s.session_id <> ?
                  AND s.weight_kg > 0
                """;
        return connectionProvider.execute(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, exerciseId);
                ps.setInt(2, excludedSessionId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Optional.empty();
                    }
                    return Optional.ofNullable(rs.getBigDecimal("best_1rm"));
                }
            }
        });
    }

    @Override
    public boolean existsByExerciseId(int exerciseId) {
        String sql = "SELECT 1 FROM set_logs WHERE exercise_id = ? LIMIT 1";
        return connectionProvider.execute(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, exerciseId);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next();
                }
            }
        });
    }

    private static SetLog mapSet(ResultSet rs) throws SQLException {
        return new SetLog(
                rs.getInt("set_id"),
                rs.getInt("session_id"),
                rs.getInt("exercise_id"),
                rs.getInt("set_number"),
                rs.getBigDecimal("weight_kg"),
                rs.getInt("reps"),
                rs.getBigDecimal("rpe"),
                rs.getObject("logged_at", OffsetDateTime.class));
    }

    private static void setNullableInt(PreparedStatement ps, int index, Integer value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.INTEGER);
        } else {
            ps.setInt(index, value);
        }
    }

    private static void setNullableTimestamp(PreparedStatement ps, int index, OffsetDateTime value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.TIMESTAMP_WITH_TIMEZONE);
        } else {
            ps.setObject(index, value);
        }
    }
}