package com.setforge.domain.session;

import com.setforge.domain.model.SessionStatus;
import java.util.Objects;

public final class SessionStateFactory {
    // States are stateless, so sharing one instance per status is safe and prevents extra allocations.
    private static final SessionState PLANNED = new PlannedState();
    private static final SessionState IN_PROGRESS = new InProgressState();
    private static final SessionState COMPLETED = new CompletedState();
    private static final SessionState CANCELLED = new CancelledState();

    private SessionStateFactory() {
    }

    public static SessionState fromStatus(SessionStatus status) {
        Objects.requireNonNull(status, "status is required.");
        return switch (status) {
            case PLANNED -> PLANNED;
            case IN_PROGRESS -> IN_PROGRESS;
            case COMPLETED -> COMPLETED;
            case CANCELLED -> CANCELLED;
        };
    }
}
