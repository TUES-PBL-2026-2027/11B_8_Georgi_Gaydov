package com.setforge.service.observer;

import com.setforge.domain.model.MilestoneType;
import com.setforge.domain.model.SessionMilestone;
import com.setforge.domain.model.SetLog;
import com.setforge.domain.model.WorkoutSession;
import com.setforge.domain.observer.SessionCompletedObserver;
import com.setforge.domain.repository.MilestoneRepository;
import com.setforge.domain.repository.SessionRepository;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public class MilestoneDetectionObserver implements SessionCompletedObserver {
    private final SessionRepository sessionRepository;
    private final MilestoneRepository milestoneRepository;

    public MilestoneDetectionObserver(SessionRepository sessionRepository, MilestoneRepository milestoneRepository) {
        this.sessionRepository = Objects.requireNonNull(sessionRepository, "sessionRepository is required.");
        this.milestoneRepository = Objects.requireNonNull(milestoneRepository, "milestoneRepository is required.");
    }

    @Override
    public void onSessionCompleted(WorkoutSession session) {
        Map<Integer, BigDecimal> bestInSession = new LinkedHashMap<>();
        for (SetLog set : session.getSets()) {
            if (set.getWeightKg().compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            BigDecimal est = set.estimateOneRepMax();
            bestInSession.merge(set.getExerciseId(), est, (a, b) -> b.compareTo(a) > 0 ? b : a);
        }

        for (Map.Entry<Integer, BigDecimal> entry : bestInSession.entrySet()) {
            int exerciseId = entry.getKey();
            BigDecimal sessionBest = entry.getValue();
            Optional<BigDecimal> priorBest = sessionRepository.findBestCompletedEst1RmExcludingSession(
                    exerciseId,
                    session.getSessionId());

            if (priorBest.isEmpty() || sessionBest.compareTo(priorBest.get()) > 0) {
                String message = priorBest.isEmpty()
                        ? "First estimated 1RM baseline: " + sessionBest.toPlainString() + " kg."
                        : "New estimated 1RM PR: " + sessionBest.toPlainString()
                                + " kg (previous: " + priorBest.get().toPlainString() + " kg).";
                milestoneRepository.save(new SessionMilestone(
                        0,
                        session.getSessionId(),
                        exerciseId,
                        MilestoneType.NEW_EST_1RM_PR,
                        message,
                        OffsetDateTime.now()));
            }
        }
    }
}