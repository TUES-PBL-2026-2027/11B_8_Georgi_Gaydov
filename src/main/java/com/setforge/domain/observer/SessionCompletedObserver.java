package com.setforge.domain.observer;

import com.setforge.domain.model.WorkoutSession;

public interface SessionCompletedObserver {
    void onSessionCompleted(WorkoutSession session);
}
