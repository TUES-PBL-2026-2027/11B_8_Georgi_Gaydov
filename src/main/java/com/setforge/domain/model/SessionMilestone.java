package com.setforge.domain.model;

import java.time.OffsetDateTime;
import java.util.Objects;

public class SessionMilestone {
    private final int milestoneId;
    private final int sessionId;
    private final int exerciseId;
    private final MilestoneType type;
    private final String message;
    private final OffsetDateTime createdAt;

    public SessionMilestone(
            int milestoneId,
            int sessionId,
            int exerciseId,
            MilestoneType type,
            String message,
            OffsetDateTime createdAt) {
        this.milestoneId = DomainValidation.requireNonNegative(milestoneId, "milestoneId");
        this.sessionId = DomainValidation.requirePositive(sessionId, "sessionId");
        this.exerciseId = DomainValidation.requirePositive(exerciseId, "exerciseId");
        this.type = Objects.requireNonNull(type, "milestone type is required.");
        this.message = DomainValidation.requireText(message, "Milestone message", DomainValidation.MAX_MESSAGE_LENGTH);
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt is required.");
    }

    public SessionMilestone withId(int id) {
        return new SessionMilestone(id, sessionId, exerciseId, type, message, createdAt);
    }

    public int getMilestoneId() {
        return milestoneId;
    }

    public int getSessionId() {
        return sessionId;
    }

    public int getExerciseId() {
        return exerciseId;
    }

    public MilestoneType getType() {
        return type;
    }

    public String getMessage() {
        return message;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }
}