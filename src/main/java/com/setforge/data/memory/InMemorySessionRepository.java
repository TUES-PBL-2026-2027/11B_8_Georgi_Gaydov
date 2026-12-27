package com.setforge.data.memory;

import com.setforge.domain.exception.NotFoundException;
import com.setforge.domain.model.SessionStatus;
import com.setforge.domain.model.SetLog;
import com.setforge.domain.model.WorkoutSession;
import com.setforge.domain.repository.SessionRepository;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public class InMemorySessionRepository implements SessionRepository {
    private final Map<Integer, WorkoutSession> store = new HashMap<>();
    private int nextSessionId = 1;
    private int nextSetId = 1;

    @Override
    public synchronized WorkoutSession save(WorkoutSession session) {
        Objects.requireNonNull(session, "session is required.");
        if (session.getSessionId() == 0) {
            WorkoutSession stored = session.withId(nextSessionId++);
            store.put(stored.getSessionId(), stored);
            return stored.copy();
        }
        int id = session.getSessionId();
        if (!store.containsKey(id)) {
            throw new NotFoundException("Session not found: " + id);
        }
        WorkoutSession stored = session.copy();
        store.put(id, stored);
        return stored.copy();
    }

    @Override
    public synchronized Optional<WorkoutSession> findByIdWithSets(int sessionId) {
        return Optional.ofNullable(store.get(sessionId)).map(WorkoutSession::copy);
    }

    @Override
    public synchronized List<WorkoutSession> findAll() {
        return store.values().stream()
                .sorted(Comparator.comparing(WorkoutSession::getCreatedAt).reversed()
                        .thenComparing(Comparator.comparingInt(WorkoutSession::getSessionId).reversed()))
                .map(WorkoutSession::copy)
                .toList();
    }

    @Override
    public synchronized SetLog saveSet(SetLog setLog) {
        Objects.requireNonNull(setLog, "setLog is required.");
        WorkoutSession session = store.get(setLog.getSessionId());
        if (session == null) {
            throw new NotFoundException("Session not found: " + setLog.getSessionId());
        }
        SetLog stored = setLog.getSetId() == 0 ? setLog.withId(nextSetId++) : setLog;
        session.logSet(stored);
        return stored;
    }

    @Override
    public synchronized boolean deleteSetById(int sessionId, int setId) {
        WorkoutSession session = store.get(sessionId);
        if (session == null) {
            return false;
        }
        return session.removeSet(setId);
    }

    @Override
    public synchronized int findMaxSetNumber(int sessionId, int exerciseId) {
        WorkoutSession session = store.get(sessionId);
        if (session == null) {
            throw new NotFoundException("Session not found: " + sessionId);
        }
        return session.getSets().stream()
                .filter(s -> s.getExerciseId() == exerciseId)
                .mapToInt(SetLog::getSetNumber)
                .max()
                .orElse(0);
    }

    @Override
    public synchronized Optional<BigDecimal> findBestCompletedEst1RmExcludingSession(int exerciseId, int excludedSessionId) {
        return store.values().stream()
                .filter(s -> s.getSessionId() != excludedSessionId)
                .filter(s -> s.getStatus() == SessionStatus.COMPLETED)
                .flatMap(s -> s.getSets().stream())
                .filter(set -> set.getExerciseId() == exerciseId)
                .filter(set -> set.getWeightKg().compareTo(BigDecimal.ZERO) > 0)
                .map(SetLog::estimateOneRepMax)
                .max(BigDecimal::compareTo);
    }

    @Override
    public synchronized boolean existsByExerciseId(int exerciseId) {
        return store.values().stream()
                .flatMap(s -> s.getSets().stream())
                .anyMatch(set -> set.getExerciseId() == exerciseId);
    }
}