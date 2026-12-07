package com.talksy.dto;

/**
 * Request to update the review status of a ConversationInsight.
 * Accepted values: ACCEPTED, DISMISSED.
 */
public class UpdateInsightStatusRequest {

    /** ACCEPTED or DISMISSED */
    private String reviewStatus;

    /**
     * Optional: when ACCEPTED and a task does not yet exist,
     * link this insight to an existing task rather than auto-creating one.
     */
    private Long existingTaskId;

    public String getReviewStatus() { return reviewStatus; }
    public void setReviewStatus(String reviewStatus) { this.reviewStatus = reviewStatus; }

    public Long getExistingTaskId() { return existingTaskId; }
    public void setExistingTaskId(Long existingTaskId) { this.existingTaskId = existingTaskId; }
}
