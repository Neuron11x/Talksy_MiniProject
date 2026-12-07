import { apiRequest } from './apiClient';

/**
 * Service for 1-to-1 direct conversations and direct messages.
 */
export const directMessageService = {
  /**
   * Lists all direct conversations for the current authenticated user.
   */
  async listConversations() {
    return apiRequest('/api/dm/conversations', {
      method: 'GET',
    });
  },

  /**
   * Retrieves an existing conversation or creates a new one with a teammate.
   * participantId must be a user in the same workspace.
   */
  async getOrCreateConversation(participantId) {
    if (!participantId) {
      throw new Error('Participant ID is required to start a conversation');
    }
    return apiRequest('/api/dm/conversations', {
      method: 'POST',
      body: JSON.stringify({ participantId: Number(participantId) }),
    });
  },

  /**
   * Fetches details of a specific direct conversation by ID.
   */
  async getConversation(conversationId) {
    if (!conversationId) {
      throw new Error('Conversation ID is required');
    }
    return apiRequest(`/api/dm/conversations/${conversationId}`, {
      method: 'GET',
    });
  },

  /**
   * Retrieves paginated messages for a direct conversation (oldest-first order).
   */
  async getMessages(conversationId, page = 0, size = 50) {
    if (!conversationId) {
      throw new Error('Conversation ID is required to fetch messages');
    }
    return apiRequest(`/api/dm/conversations/${conversationId}/messages?page=${page}&size=${size}`, {
      method: 'GET',
    });
  },

  /**
   * Sends a direct message in a conversation.
   */
  async sendMessage(conversationId, content) {
    if (!conversationId) {
      throw new Error('Conversation ID is required to send a message');
    }
    return apiRequest(`/api/dm/conversations/${conversationId}/messages`, {
      method: 'POST',
      body: JSON.stringify({ content }),
    });
  },

  /**
   * Marks a received message as read.
   * Only the recipient (non-sender) may mark a message as read.
   */
  async markAsRead(conversationId, messageId) {
    if (!conversationId || !messageId) {
      throw new Error('Conversation ID and Message ID are required to mark as read');
    }
    return apiRequest(`/api/dm/conversations/${conversationId}/messages/${messageId}/read`, {
      method: 'PATCH',
    });
  },

  /**
   * Fetches eligible workspace members for starting new direct conversations.
   */
  async getWorkspaceMembers(workspaceId) {
    if (!workspaceId) {
      throw new Error('Workspace ID is required to fetch workspace members');
    }
    return apiRequest(`/api/workspaces/${workspaceId}/members`, {
      method: 'GET',
    });
  },
};
