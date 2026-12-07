import { apiRequest } from './apiClient';

/**
 * Service for persistent Notification endpoints.
 */
export const notificationService = {
  async list(unreadOnly = false) {
    return apiRequest(`/api/notifications?unreadOnly=${Boolean(unreadOnly)}`);
  },

  async getUnreadCount() {
    return apiRequest('/api/notifications/unread-count');
  },

  async markAsRead(notificationId) {
    if (!notificationId) throw new Error('notificationId is required');
    return apiRequest(`/api/notifications/${notificationId}/read`, {
      method: 'PATCH',
    });
  },

  async markAllAsRead() {
    return apiRequest('/api/notifications/read-all', {
      method: 'POST',
    });
  },

  async deleteNotification(notificationId) {
    if (!notificationId) throw new Error('notificationId is required');
    return apiRequest(`/api/notifications/${notificationId}`, {
      method: 'DELETE',
    });
  },
};

