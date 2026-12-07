import { apiRequest } from './apiClient';

/**
 * Service for Conversation Intelligence REST endpoints.
 *
 * Backend routes:
 *   GET  /api/workspaces/{workspaceId}/channels/{channelId}/insights
 *   GET  /api/workspaces/{workspaceId}/channels/{channelId}/summary
 *   GET  /api/dm/conversations/{conversationId}/insights
 *   GET  /api/dm/conversations/{conversationId}/summary
 *   PATCH /api/insights/{insightId}/status
 */
export const insightService = {
  /**
   * Fetch all PENDING insights for a channel (tasks, deadlines, meetings, events, decisions).
   * Excludes SUMMARY-type insights.
   */
  async getChannelInsights(workspaceId, channelId) {
    if (!workspaceId || !channelId) throw new Error('workspaceId and channelId are required');
    return apiRequest(`/api/workspaces/${workspaceId}/channels/${channelId}/insights`);
  },

  /**
   * Fetch the latest extractive summary for a channel.
   * Triggers a fresh summarization run on the backend.
   */
  async getChannelSummary(workspaceId, channelId) {
    if (!workspaceId || !channelId) throw new Error('workspaceId and channelId are required');
    return apiRequest(`/api/workspaces/${workspaceId}/channels/${channelId}/summary`);
  },

  async generateChannelConversationSummary(workspaceId, channelId) {
    if (!workspaceId || !channelId) throw new Error('workspaceId and channelId are required');
    return apiRequest(`/api/workspaces/${workspaceId}/channels/${channelId}/conversation-summary`, {
      method: 'POST',
    });
  },

  /**
   * Fetch all PENDING insights for a direct conversation.
   */
  async getDmInsights(conversationId) {
    if (!conversationId) throw new Error('conversationId is required');
    return apiRequest(`/api/dm/conversations/${conversationId}/insights`);
  },

  /**
   * Fetch the latest extractive summary for a direct conversation.
   */
  async getDmSummary(conversationId) {
    if (!conversationId) throw new Error('conversationId is required');
    return apiRequest(`/api/dm/conversations/${conversationId}/summary`);
  },

  async generateDmConversationSummary(conversationId) {
    if (!conversationId) throw new Error('conversationId is required');
    return apiRequest(`/api/dm/conversations/${conversationId}/conversation-summary`, {
      method: 'POST',
    });
  },

  /**
   * Update review status of a single insight.
   * @param {number} insightId
   * @param {'ACCEPTED'|'DISMISSED'} status
   */
  async updateStatus(insightId, status) {
    if (!insightId || !status) throw new Error('insightId and status are required');
    return apiRequest(`/api/insights/${insightId}/status`, {
      method: 'PATCH',
      body: JSON.stringify({ status }),
    });
  },
};
