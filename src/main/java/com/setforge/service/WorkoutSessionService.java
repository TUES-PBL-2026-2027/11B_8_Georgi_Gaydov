package com.setforge.service;

import com.setforge.domain.exception.NotFoundException;
import com.setforge.domain.model.SessionMilestone;
import com.setforge.domain.model.SessionStatus;
import com.setforge.domain.model.SetLog;
import com.setforge.domain.model.TemplateExercise;
import com.setforge.domain.model.WorkoutSession;
import com.setforge.domain.model.WorkoutTemplate;
import com.setforge.domain.observer.SessionCompletedObserver;
import com.setforge.domain.repository.ExerciseRepository;
import com.setforge.domain.repository.MilestoneRepository;
import com.setforge.domain.repository.SessionRepository;
import com.setforge.domain.repository.TemplateRepository;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;

public class WorkoutSessionService {
    private final SessionRepository sessionRepository;
    private final TemplateRepository templateRepository;
    private final ExerciseRepository exerciseRepository;
    private final MilestoneRepository milestoneRepository;
    private final TransactionRunner transactionRunner;
    private final List<SessionCompletedObserver> observers;

    public WorkoutSessionService(
            SessionRepository sessionRepository,
            TemplateRepository templateRepository,
            ExerciseRepository exerciseRepository,
            MilestoneRepository milestoneRepository,
            TransactionRunner transactionRunner,
            List<SessionCompletedObserver> observers) {
        this.sessionRepository = Objects.requireNonNull(sessionRepository, "sessionRepository is required.");
        this.templateRepository = Objects.requireNonNull(templateRepository, "templateRepository is required.");
        this.exerciseRepository = Objects.requireNonNull(exerciseRepository, "exerciseRepository is required.");
        this.milestoneRepository = Objects.requireNonNull(milestoneRepository, "milestoneRepository is required.");
        this.transactionRunner = Objects.requireNonNull(transactionRunner, "transactionRunner is required.");
        this.observers = List.copyOf(Objects.requireNonNull(observers, "observers list is required."));
    }

    public WorkoutSession createSession(Integer templateId, String sessionName) {
        if (templateId != null && templateRepository.findById(templateId).isEmpty()) {
            throw new NotFoundException("Template not found: " + templateId);
        }
        WorkoutSession session = new WorkoutSession(
                0,
                templateId,
                sessionName,
                SessionStatus.PLANNED,
                OffsetDateTime.now(),
                null,
                null,
                List.of());
        return sessionRepository.save(session);
    }

    public List<WorkoutSession> listSessions() {
        return sessionRepository.findAll();
    }

    public SessionDetails getSessionDetails(int sessionId) {
        WorkoutSession session = requireSession(sessionId);
        List<TemplateExercise> targets = List.of();
        if (session.getTemplateId() != null) {
            targets = templateRepository.findById(session.getTemplateId())
                    .map(WorkoutTemplate::getExercises)
                    .orElse(List.of());
        }
        List<SessionMilestone> milestones = milestoneRepository.findBySessionId(sessionId);
        return new SessionDetails(session, targets, milestones);
    }

    public WorkoutSession startSession(int sessionId) {
        WorkoutSession session = requireSession(sessionId);
        session.start();
        return sessionRepository.save(session);
    }

    public WorkoutSession cancelSession(int sessionId) {
        WorkoutSession session = requireSession(sessionId);
        session.cancel();
        return sessionRepository.save(session);
    }

    public SetLog logSet(int sessionId, int exerciseId, BigDecimal weightKg, int reps, BigDecimal rpe) {
        return transactionRunner.runInTransaction(() -> {
            WorkoutSession session = requireSession(sessionId);
            session.ensureCanModifySets();
            if (exerciseRepository.findById(exerciseId).isEmpty()) {
                throw new NotFoundException("Exercise not found: " + exerciseId);
            }
            int nextSetNumber = sessionRepository.findMaxSetNumber(sessionId, exerciseId) + 1;
            SetLog setLog = new SetLog(0, sessionId, exerciseId, nextSetNumber, weightKg, reps, rpe, OffsetDateTime.now());
            return sessionRepository.saveSet(setLog);
        });
    }

    public void deleteSet(int sessionId, int setId) {
        transactionRunner.runInTransaction(() -> {
            WorkoutSession session = requireSession(sessionId);
            session.ensureCanModifySets();
            boolean deleted = sessionRepository.deleteSetById(sessionId, setId);
            if (!deleted) {
                throw new NotFoundException("Set " + setId + " not found in session " + sessionId + ".");
            }
            return null;
        });
    }

    public SessionCompletionResult completeSession(int sessionId) {
        return transactionRunner.runInTransaction(() -> {
            WorkoutSession session = requireSession(sessionId);
            session.complete();
            WorkoutSession saved = sessionRepository.save(session);
            for (SessionCompletedObserver observer : observers) {
                observer.onSessionCompleted(saved);
            }
            List<SessionMilestone> milestones = milestoneRepository.findBySessionId(saved.getSessionId());
            return new SessionCompletionResult(saved, milestones);
        });
    }

    private WorkoutSession requireSession(int sessionId) {
        return sessionRepository.findByIdWithSets(sessionId)
                .orElseThrow(() -> new NotFoundException("Session not found: " + sessionId));
    }

    public record SessionDetails(
            WorkoutSession session,
            List<TemplateExercise> templateTargets,
            List<SessionMilestone> milestones) {
    }

    public record SessionCompletionResult(
            WorkoutSession session,
            List<SessionMilestone> milestones) {
    }
}