import { apiRequest } from './apiClient';

/**
 * Service for workspace channels and channel messages.
 */
export const channelService = {
  /**
   * Lists channels accessible to the current user in the specified workspace.
   */
  async listChannels(workspaceId) {
    if (!workspaceId) {
      throw new Error('Workspace ID is required to list channels');
    }
    return apiRequest(`/api/workspaces/${workspaceId}/channels`, {
      method: 'GET',
    });
  },

  /**
   * Lists all members of a specific channel.
   */
  async listMembers(workspaceId, channelId) {
    if (!workspaceId || !channelId) {
      throw new Error('Workspace ID and Channel ID are required');
    }
    return apiRequest(`/api/workspaces/${workspaceId}/channels/${channelId}/members`, {
      method: 'GET',
    });
  },

  /**
   * Fetches details of a specific channel in the workspace.
   */
  async getChannel(workspaceId, channelId) {
    if (!workspaceId || !channelId) {
      throw new Error('Workspace ID and Channel ID are required');
    }
    return apiRequest(`/api/workspaces/${workspaceId}/channels/${channelId}`, {
      method: 'GET',
    });
  },

  /**
   * Creates a new channel in the workspace.
   * Requires OWNER or ADMIN role in the workspace.
   */
  async createChannel(workspaceId, { name, topic, isPrivate = false, memberIds = [] }) {
    if (!workspaceId) {
      throw new Error('Workspace ID is required to create a channel');
    }
    return apiRequest(`/api/workspaces/${workspaceId}/channels`, {
      method: 'POST',
      body: JSON.stringify({
        name,
        topic,
        isPrivate,
        memberIds,
      }),
    });
  },

  /**
   * Adds a workspace member to a private or public channel.
   */
  async addMember(workspaceId, channelId, userId) {
    if (!workspaceId || !channelId || !userId) {
      throw new Error('Workspace ID, Channel ID, and User ID are required');
    }
    return apiRequest(`/api/workspaces/${workspaceId}/channels/${channelId}/members`, {
      method: 'POST',
      body: JSON.stringify({ userId }),
    });
  },

  /**
   * Removes a member from a channel.
   */
  async removeMember(workspaceId, channelId, userId) {
    if (!workspaceId || !channelId || !userId) {
      throw new Error('Workspace ID, Channel ID, and User ID are required');
    }
    return apiRequest(`/api/workspaces/${workspaceId}/channels/${channelId}/members/${userId}`, {
      method: 'DELETE',
    });
  },

  /**
   * Retrieves paginated messages for a channel (oldest-first order).
   */
  async getMessages(workspaceId, channelId, page = 0, size = 50) {
    if (!workspaceId || !channelId) {
      throw new Error('Workspace ID and Channel ID are required to fetch messages');
    }
    return apiRequest(`/api/workspaces/${workspaceId}/channels/${channelId}/messages?page=${page}&size=${size}`, {
      method: 'GET',
    });
  },

  /**
   * Sends a message to a channel.
   */
  async sendMessage(workspaceId, channelId, content) {
    if (!workspaceId || !channelId) {
      throw new Error('Workspace ID and Channel ID are required to send a message');
    }
    return apiRequest(`/api/workspaces/${workspaceId}/channels/${channelId}/messages`, {
      method: 'POST',
      body: JSON.stringify({ content }),
    });
  },
};
