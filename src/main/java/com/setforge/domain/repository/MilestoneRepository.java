package com.setforge.domain.repository;

import com.setforge.domain.model.SessionMilestone;
import java.util.List;

public interface MilestoneRepository {
    SessionMilestone save(SessionMilestone milestone);

    List<SessionMilestone> findBySessionId(int sessionId);

    boolean existsByExerciseId(int exerciseId);
}
