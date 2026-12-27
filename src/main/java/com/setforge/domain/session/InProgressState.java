package com.setforge.domain.session;

import com.setforge.domain.model.SessionStatus;
import com.setforge.domain.model.WorkoutSession;
import java.time.OffsetDateTime;

public final class InProgressState implements SessionState {
    @Override
    public SessionStatus getStatus() {
        return SessionStatus.IN_PROGRESS;
    }

    @Override
    public void ensureCanModifySets() {
        // Allowed only while IN_PROGRESS.
    }

    @Override
    public void complete(WorkoutSession session) {
        session.transitionToCompleted(this, OffsetDateTime.now());
    }

    @Override
    public void cancel(WorkoutSession session) {
        session.transitionToCancelled(this);
    }
}
