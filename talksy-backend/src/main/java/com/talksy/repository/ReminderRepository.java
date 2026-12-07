package com.talksy.repository;

import com.talksy.entity.Reminder;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ReminderRepository extends JpaRepository<Reminder, Long> {

    List<Reminder> findByUserId(Long userId);

    List<Reminder> findByUserIdAndIsCompleted(Long userId, Boolean isCompleted);

    Optional<Reminder> findByIdAndUserId(Long id, Long userId);

    @Query("SELECT r FROM Reminder r LEFT JOIN FETCH r.task WHERE r.user.id = :userId ORDER BY r.remindAt ASC")
    List<Reminder> findByUserIdWithTaskOrderByRemindAtAsc(@Param("userId") Long userId);

    @Query("SELECT r FROM Reminder r LEFT JOIN FETCH r.task WHERE r.user.id = :userId AND r.isCompleted = :isCompleted ORDER BY r.remindAt ASC")
    List<Reminder> findByUserIdAndIsCompletedWithTaskOrderByRemindAtAsc(@Param("userId") Long userId, @Param("isCompleted") Boolean isCompleted);

    @Query("SELECT r FROM Reminder r LEFT JOIN FETCH r.task WHERE r.id = :id AND r.user.id = :userId")
    Optional<Reminder> findByIdAndUserIdWithTask(@Param("id") Long id, @Param("userId") Long userId);
}
