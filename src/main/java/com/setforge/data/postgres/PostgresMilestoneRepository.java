package com.setforge.data.postgres;

import com.setforge.domain.model.MilestoneType;
import com.setforge.domain.model.SessionMilestone;
import com.setforge.domain.repository.MilestoneRepository;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public class PostgresMilestoneRepository implements MilestoneRepository {
    private final ConnectionProvider connectionProvider;

    public PostgresMilestoneRepository(ConnectionProvider connectionProvider) {
        this.connectionProvider = Objects.requireNonNull(connectionProvider, "connectionProvider is required.");
    }

    @Override
    public SessionMilestone save(SessionMilestone milestone) {
        String sql = """
                INSERT INTO session_milestones (session_id, exercise_id, milestone_type, message, created_at)
                VALUES (?, ?, ?, ?, ?)
                RETURNING milestone_id
                """;
        return connectionProvider.execute(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, milestone.getSessionId());
                ps.setInt(2, milestone.getExerciseId());
                ps.setString(3, milestone.getType().name());
                ps.setString(4, milestone.getMessage());
                ps.setObject(5, milestone.getCreatedAt());
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    return milestone.withId(rs.getInt("milestone_id"));
                }
            }
        });
    }

    @Override
    public List<SessionMilestone> findBySessionId(int sessionId) {
        String sql = """
                SELECT milestone_id, session_id, exercise_id, milestone_type, message, created_at
                FROM session_milestones
                WHERE session_id = ?
                ORDER BY created_at ASC, milestone_id ASC
                """;
        return connectionProvider.execute(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, sessionId);
                try (ResultSet rs = ps.executeQuery()) {
                    List<SessionMilestone> results = new ArrayList<>();
                    while (rs.next()) {
                        results.add(mapRow(rs));
                    }
                    return List.copyOf(results);
                }
            }
        });
    }

    @Override
    public boolean existsByExerciseId(int exerciseId) {
        String sql = "SELECT 1 FROM session_milestones WHERE exercise_id = ? LIMIT 1";
        return connectionProvider.execute(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, exerciseId);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next();
                }
            }
        });
    }

    private static SessionMilestone mapRow(ResultSet rs) throws SQLException {
        return new SessionMilestone(
                rs.getInt("milestone_id"),
                rs.getInt("session_id"),
                rs.getInt("exercise_id"),
                MilestoneType.valueOf(rs.getString("milestone_type")),
                rs.getString("message"),
                rs.getObject("created_at", OffsetDateTime.class));
    }
}