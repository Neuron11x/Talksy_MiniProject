import { apiRequest } from './apiClient';

/**
 * Service for Smart Action Extraction suggestion endpoints.
 */
export const actionSuggestionService = {
  async getChannelSuggestions(workspaceId, channelId) {
    if (!workspaceId || !channelId) throw new Error('workspaceId and channelId are required');
    return apiRequest(`/api/workspaces/${workspaceId}/channels/${channelId}/action-suggestions`);
  },

  async getDmSuggestions(conversationId) {
    if (!conversationId) throw new Error('conversationId are required');
    return apiRequest(`/api/dm/conversations/${conversationId}/action-suggestions`);
  },

  async getWorkspaceSuggestions(workspaceId) {
    if (!workspaceId) throw new Error('workspaceId is required');
    return apiRequest(`/api/workspaces/${workspaceId}/action-suggestions`);
  },

  async updateSuggestion(suggestionId, payload) {
    if (!suggestionId) throw new Error('suggestionId is required');
    return apiRequest(`/api/action-suggestions/${suggestionId}`, {
      method: 'PATCH',
      body: JSON.stringify(payload || {}),
    });
  },

  async acceptSuggestion(suggestionId, payload = null) {
    if (!suggestionId) throw new Error('suggestionId is required');
    return apiRequest(`/api/action-suggestions/${suggestionId}/accept`, {
      method: 'POST',
      body: JSON.stringify(payload || {}),
    });
  },

  async rejectSuggestion(suggestionId, globalReject = false) {
    if (!suggestionId) throw new Error('suggestionId is required');
    return apiRequest(`/api/action-suggestions/${suggestionId}/reject`, {
      method: 'POST',
      body: JSON.stringify({ globalReject: Boolean(globalReject) }),
    });
  },
};

