package com.talksy.dto;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public class ConversationSummaryDto {

    private String conversationType;
    private Long workspaceId;
    private Long conversationId;
    private String conversationName;
    private boolean empty;

    private String discussionOverview;
    private List<String> keyPoints = new ArrayList<>();
    private List<String> decisions = new ArrayList<>();
    private List<ActionItemDto> actionItems = new ArrayList<>();
    private List<String> deadlines = new ArrayList<>();
    private List<String> pendingDiscussions = new ArrayList<>();

    private long totalMessageCount;
    private int summarizedMessageCount;
    private boolean chunked;
    private boolean partialHistory;
    private String rangeDescription;
    private Instant fromTimestamp;
    private Instant toTimestamp;

    private String aiProvider;
    private String aiModel;
    private Instant generatedAt;

    public static class ActionItemDto {
        private String description;
        private String assignee;
        private String status; // CONFIRMED or PROPOSED

        public ActionItemDto() {}

        public ActionItemDto(String description, String assignee, String status) {
            this.description = description;
            this.assignee = assignee;
            this.status = status;
        }

        public String getDescription() { return description; }
        public void setDescription(String description) { this.description = description; }
        public String getAssignee() { return assignee; }
        public void setAssignee(String assignee) { this.assignee = assignee; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
    }

    public String getConversationType() { return conversationType; }
    public void setConversationType(String conversationType) { this.conversationType = conversationType; }

    public Long getWorkspaceId() { return workspaceId; }
    public void setWorkspaceId(Long workspaceId) { this.workspaceId = workspaceId; }

    public Long getConversationId() { return conversationId; }
    public void setConversationId(Long conversationId) { this.conversationId = conversationId; }

    public String getConversationName() { return conversationName; }
    public void setConversationName(String conversationName) { this.conversationName = conversationName; }

    public boolean isEmpty() { return empty; }
    public void setEmpty(boolean empty) { this.empty = empty; }

    public String getDiscussionOverview() { return discussionOverview; }
    public void setDiscussionOverview(String discussionOverview) { this.discussionOverview = discussionOverview; }

    public List<String> getKeyPoints() { return keyPoints; }
    public void setKeyPoints(List<String> keyPoints) { this.keyPoints = keyPoints != null ? keyPoints : new ArrayList<>(); }

    public List<String> getDecisions() { return decisions; }
    public void setDecisions(List<String> decisions) { this.decisions = decisions != null ? decisions : new ArrayList<>(); }

    public List<ActionItemDto> getActionItems() { return actionItems; }
    public void setActionItems(List<ActionItemDto> actionItems) { this.actionItems = actionItems != null ? actionItems : new ArrayList<>(); }

    public List<String> getDeadlines() { return deadlines; }
    public void setDeadlines(List<String> deadlines) { this.deadlines = deadlines != null ? deadlines : new ArrayList<>(); }

    public List<String> getPendingDiscussions() { return pendingDiscussions; }
    public void setPendingDiscussions(List<String> pendingDiscussions) { this.pendingDiscussions = pendingDiscussions != null ? pendingDiscussions : new ArrayList<>(); }

    public long getTotalMessageCount() { return totalMessageCount; }
    public void setTotalMessageCount(long totalMessageCount) { this.totalMessageCount = totalMessageCount; }

    public int getSummarizedMessageCount() { return summarizedMessageCount; }
    public void setSummarizedMessageCount(int summarizedMessageCount) { this.summarizedMessageCount = summarizedMessageCount; }

    public boolean isChunked() { return chunked; }
    public void setChunked(boolean chunked) { this.chunked = chunked; }

    public boolean isPartialHistory() { return partialHistory; }
    public void setPartialHistory(boolean partialHistory) { this.partialHistory = partialHistory; }

    public String getRangeDescription() { return rangeDescription; }
    public void setRangeDescription(String rangeDescription) { this.rangeDescription = rangeDescription; }

    public Instant getFromTimestamp() { return fromTimestamp; }
    public void setFromTimestamp(Instant fromTimestamp) { this.fromTimestamp = fromTimestamp; }

    public Instant getToTimestamp() { return toTimestamp; }
    public void setToTimestamp(Instant toTimestamp) { this.toTimestamp = toTimestamp; }

    public String getAiProvider() { return aiProvider; }
    public void setAiProvider(String aiProvider) { this.aiProvider = aiProvider; }

    public String getAiModel() { return aiModel; }
    public void setAiModel(String aiModel) { this.aiModel = aiModel; }

    public Instant getGeneratedAt() { return generatedAt; }
    public void setGeneratedAt(Instant generatedAt) { this.generatedAt = generatedAt; }
}
