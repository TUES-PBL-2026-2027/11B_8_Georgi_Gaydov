package com.setforge.domain.model;

import com.setforge.domain.exception.InvalidSessionStateException;
import com.setforge.domain.session.SessionState;
import com.setforge.domain.session.SessionStateFactory;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public class WorkoutSession {
    private final int sessionId;
    private final Integer templateId;
    private final String sessionName;
    private SessionState state;
    private final OffsetDateTime createdAt;
    private OffsetDateTime startedAt;
    private OffsetDateTime completedAt;
    private final List<SetLog> sets;

    public WorkoutSession(
            int sessionId,
            Integer templateId,
            String sessionName,
            SessionStatus status,
            OffsetDateTime createdAt,
            OffsetDateTime startedAt,
            OffsetDateTime completedAt,
            List<SetLog> sets) {
        this.sessionId = DomainValidation.requireNonNegative(sessionId, "sessionId");
        if (templateId != null && templateId <= 0) {
            throw new IllegalArgumentException("templateId must be positive when provided.");
        }
        this.templateId = templateId;
        this.sessionName = DomainValidation.requireText(sessionName, "Session name", DomainValidation.MAX_NAME_LENGTH);
        this.state = SessionStateFactory.fromStatus(Objects.requireNonNull(status, "status is required."));
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt is required.");
        validateLifecycleTimestamps(status, startedAt, completedAt);
        this.startedAt = startedAt;
        this.completedAt = completedAt;
        this.sets = validateAndCopySets(sets);
    }

    public SessionStatus getStatus() {
        return state.getStatus();
    }

    public void start() {
        state.start(this);
    }

    public void ensureCanModifySets() {
        state.ensureCanModifySets();
    }

    public void logSet(SetLog set) {
        state.ensureCanModifySets();
        Objects.requireNonNull(set, "set is required.");
        if (sessionId > 0 && set.getSessionId() != sessionId) {
            throw new IllegalArgumentException("Set sessionId does not match this session.");
        }
        String key = setKey(set.getExerciseId(), set.getSetNumber());
        for (SetLog existing : sets) {
            if (setKey(existing.getExerciseId(), existing.getSetNumber()).equals(key)) {
                throw new IllegalArgumentException("Duplicate setNumber for exercise " + set.getExerciseId() + ".");
            }
        }
        sets.add(set);
    }

    public boolean removeSet(int setId) {
        state.ensureCanModifySets();
        return sets.removeIf(s -> s.getSetId() == setId);
    }

    public void complete() {
        state.complete(this);
    }

    public void cancel() {
        state.cancel(this);
    }

    public void transitionToInProgress(SessionState caller, OffsetDateTime timestamp) {
        requireActiveState(caller);
        this.startedAt = Objects.requireNonNull(timestamp, "startedAt is required.");
        this.state = SessionStateFactory.fromStatus(SessionStatus.IN_PROGRESS);
    }

    public void transitionToCompleted(SessionState caller, OffsetDateTime timestamp) {
        requireActiveState(caller);
        Objects.requireNonNull(timestamp, "completedAt is required.");
        // Guard against clock skew so completed_at >= started_at always holds.
        this.completedAt = timestamp.isBefore(startedAt) ? startedAt : timestamp;
        this.state = SessionStateFactory.fromStatus(SessionStatus.COMPLETED);
    }

    public void transitionToCancelled(SessionState caller) {
        requireActiveState(caller);
        this.state = SessionStateFactory.fromStatus(SessionStatus.CANCELLED);
    }

    public WorkoutSession withId(int id) {
        return new WorkoutSession(id, templateId, sessionName, getStatus(), createdAt, startedAt, completedAt, sets);
    }

    public WorkoutSession copy() {
        return new WorkoutSession(sessionId, templateId, sessionName, getStatus(), createdAt, startedAt, completedAt, sets);
    }

    private void requireActiveState(SessionState caller) {
        if (this.state != caller) {
            throw new InvalidSessionStateException("State transition rejected while session is " + getStatus() + ".");
        }
    }

    private static void validateLifecycleTimestamps(
            SessionStatus status,
            OffsetDateTime startedAt,
            OffsetDateTime completedAt) {
        boolean valid = switch (status) {
            case PLANNED -> startedAt == null && completedAt == null;
            case IN_PROGRESS -> startedAt != null && completedAt == null;
            case COMPLETED -> startedAt != null && completedAt != null && !completedAt.isBefore(startedAt);
            case CANCELLED -> completedAt == null;
        };
        if (!valid) {
            throw new IllegalArgumentException("Timestamps do not match session status " + status + ".");
        }
    }

    private static List<SetLog> validateAndCopySets(List<SetLog> items) {
        Objects.requireNonNull(items, "sets list is required.");
        List<SetLog> copy = new ArrayList<>(items.size());
        Set<String> seenKeys = new HashSet<>();
        for (SetLog set : items) {
            if (set == null) {
                throw new IllegalArgumentException("Set entry cannot be null.");
            }
            if (!seenKeys.add(setKey(set.getExerciseId(), set.getSetNumber()))) {
                throw new IllegalArgumentException("Duplicate (exerciseId, setNumber) in session.");
            }
            copy.add(set);
        }
        return copy;
    }

    private static String setKey(int exerciseId, int setNumber) {
        return exerciseId + ":" + setNumber;
    }

    public int getSessionId() {
        return sessionId;
    }

    public Integer getTemplateId() {
        return templateId;
    }

    public String getSessionName() {
        return sessionName;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getStartedAt() {
        return startedAt;
    }

    public OffsetDateTime getCompletedAt() {
        return completedAt;
    }

    public List<SetLog> getSets() {
        return List.copyOf(sets);
    }
}
