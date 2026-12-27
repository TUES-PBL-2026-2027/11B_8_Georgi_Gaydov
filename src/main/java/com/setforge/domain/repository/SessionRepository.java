package com.setforge.domain.repository;

import com.setforge.domain.model.SetLog;
import com.setforge.domain.model.WorkoutSession;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

public interface SessionRepository {
    WorkoutSession save(WorkoutSession session);

    Optional<WorkoutSession> findByIdWithSets(int sessionId);

    List<WorkoutSession> findAll();

    SetLog saveSet(SetLog setLog);

    boolean deleteSetById(int sessionId, int setId);

    int findMaxSetNumber(int sessionId, int exerciseId);

    Optional<BigDecimal> findBestCompletedEst1RmExcludingSession(int exerciseId, int excludedSessionId);

    boolean existsByExerciseId(int exerciseId);
}
