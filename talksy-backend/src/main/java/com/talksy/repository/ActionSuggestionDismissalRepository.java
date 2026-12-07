package com.talksy.repository;

import com.talksy.entity.ActionSuggestionDismissal;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface ActionSuggestionDismissalRepository extends JpaRepository<ActionSuggestionDismissal, Long> {

    boolean existsBySuggestionIdAndUserId(Long suggestionId, Long userId);
}

