package com.setforge.data.memory;

import com.setforge.domain.exception.ConflictException;
import com.setforge.domain.model.SessionMilestone;
import com.setforge.domain.repository.MilestoneRepository;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

public class InMemoryMilestoneRepository implements MilestoneRepository {
    private final List<SessionMilestone> store = new ArrayList<>();
    private int nextId = 1;

    @Override
    public synchronized SessionMilestone save(SessionMilestone milestone) {
        Objects.requireNonNull(milestone, "milestone is required.");
        boolean duplicate = store.stream().anyMatch(m ->
                m.getSessionId() == milestone.getSessionId()
                        && m.getExerciseId() == milestone.getExerciseId()
                        && m.getType() == milestone.getType());
        if (duplicate) {
            throw new ConflictException("Milestone already exists for session " + milestone.getSessionId()
                    + ", exercise " + milestone.getExerciseId() + ", type " + milestone.getType());
        }
        SessionMilestone stored = milestone.getMilestoneId() == 0 ? milestone.withId(nextId++) : milestone;
        store.add(stored);
        return stored;
    }

    @Override
    public synchronized List<SessionMilestone> findBySessionId(int sessionId) {
        return store.stream()
                .filter(m -> m.getSessionId() == sessionId)
                .sorted(Comparator.comparing(SessionMilestone::getCreatedAt)
                        .thenComparingInt(SessionMilestone::getMilestoneId))
                .toList();
    }

    @Override
    public synchronized boolean existsByExerciseId(int exerciseId) {
        return store.stream().anyMatch(m -> m.getExerciseId() == exerciseId);
    }
}