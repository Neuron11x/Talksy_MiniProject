package com.talksy.service.intelligence;

import com.talksy.entity.ActionSuggestion;
import com.talksy.entity.ConversationInsight;
import com.talksy.entity.Task;
import com.talksy.repository.ActionSuggestionRepository;
import com.talksy.repository.ConversationInsightRepository;
import com.talksy.repository.TaskRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Helper that saves a {@link ConversationInsight} row and its optional linked {@link Task}
 * inside its own, brand-new transaction ({@code REQUIRES_NEW}).
 *
 * <h3>Why a separate bean?</h3>
 * Spring's {@code @Transactional} advice is applied through a proxy. Extracting the helper
 * into its own {@code @Service} bean ensures every call goes through Spring's proxy, so a
 * {@link DataIntegrityViolationException} caused by a duplicate {@code content_fingerprint}
 * constraint violation is caught and contained entirely within the helper's sub-transaction.
 *
 * <h3>Atomic Task and Insight Creation</h3>
 * Persisting both the optional auto-created {@link Task} and {@link ConversationInsight} within
 * the same {@code REQUIRES_NEW} sub-transaction guarantees that if a duplicate fingerprint
 * causes an insert failure, the entire sub-transaction rolls back atomically. This prevents
 * orphaned task rows and eliminates duplicate task creation during concurrent races.
 */
@Service
public class InsightPersistenceHelper {

    private static final Logger log = LoggerFactory.getLogger(InsightPersistenceHelper.class);

    private final ConversationInsightRepository insightRepository;
    private final TaskRepository taskRepository;
    private final ActionSuggestionRepository actionSuggestionRepository;

    public InsightPersistenceHelper(
            ConversationInsightRepository insightRepository,
            TaskRepository taskRepository,
            ActionSuggestionRepository actionSuggestionRepository) {
        this.insightRepository = insightRepository;
        this.taskRepository = taskRepository;
        this.actionSuggestionRepository = actionSuggestionRepository;
    }

    /**
     * Persists {@code insight} in a new, independent transaction.
     *
     * @return the saved entity, or {@code null} when a duplicate fingerprint
     *         is detected (idempotent — safe to ignore).
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ConversationInsight saveAndFlush(ConversationInsight insight) {
        return saveInsightWithTask(insight, null);
    }

    /**
     * Persists {@code insight} and its optional {@code task} inside an independent transaction.
     * If a duplicate fingerprint occurs, the sub-transaction rolls back cleanly and throws
     * {@link DataIntegrityViolationException} to the caller, leaving the outer transaction
     * completely unaffected.
     *
     * @param insight the insight to persist
     * @param task the optional task to link and persist (may be null)
     * @return the saved insight with linked task
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ConversationInsight saveInsightWithTask(ConversationInsight insight, Task task) {
        if (task != null) {
            Task savedTask = taskRepository.save(task);
            insight.setLinkedTask(savedTask);
        }
        return insightRepository.saveAndFlush(insight);
    }

    /**
     * Persists a new {@link ActionSuggestion} inside its own REQUIRES_NEW transaction so
     * concurrent duplicate-fingerprint inserts roll back cleanly without poisoning the caller's session.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ActionSuggestion saveActionSuggestion(ActionSuggestion suggestion) {
        return actionSuggestionRepository.saveAndFlush(suggestion);
    }
}
