package com.setforge.domain.session;

import com.setforge.domain.model.SessionStatus;
import com.setforge.domain.model.WorkoutSession;
import java.time.OffsetDateTime;

public final class PlannedState implements SessionState {
    @Override
    public SessionStatus getStatus() {
        return SessionStatus.PLANNED;
    }

    @Override
    public void start(WorkoutSession session) {
        session.transitionToInProgress(this, OffsetDateTime.now());
    }

    @Override
    public void cancel(WorkoutSession session) {
        session.transitionToCancelled(this);
    }
}
