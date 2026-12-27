package com.setforge.domain.session;

import com.setforge.domain.exception.InvalidSessionStateException;
import com.setforge.domain.model.SessionStatus;
import com.setforge.domain.model.WorkoutSession;

public interface SessionState {
    SessionStatus getStatus();

    default void start(WorkoutSession session) {
        throw new InvalidSessionStateException("Cannot start a session in status " + getStatus() + ".");
    }

    default void ensureCanModifySets() {
        throw new InvalidSessionStateException("Cannot modify sets while session is in status " + getStatus() + ".");
    }

    default void complete(WorkoutSession session) {
        throw new InvalidSessionStateException("Cannot complete a session in status " + getStatus() + ".");
    }

    default void cancel(WorkoutSession session) {
        throw new InvalidSessionStateException("Cannot cancel a session in status " + getStatus() + ".");
    }
}
