import { apiRequest } from './apiClient';

/**
 * Reminders API service connecting to Spring Boot personal reminders endpoints.
 */
export const reminderService = {
  /**
   * Fetches reminders for the authenticated user, optionally filtered by completion.
   */
  async getReminders(isCompleted = null) {
    let query = '';
    if (typeof isCompleted === 'boolean') {
      query = `?completed=${isCompleted}`;
    }
    return apiRequest(`/api/reminders${query}`, {
      method: 'GET',
    });
  },

  /**
   * Fetches a single reminder by ID.
   */
  async getReminderById(id) {
    return apiRequest(`/api/reminders/${id}`, {
      method: 'GET',
    });
  },

  /**
   * Creates a new reminder.
   * payload: { title, remindAt, taskId }
   */
  async createReminder(reminderData) {
    return apiRequest('/api/reminders', {
      method: 'POST',
      body: JSON.stringify(reminderData),
    });
  },

  /**
   * Updates an existing reminder.
   */
  async updateReminder(id, updateData) {
    return apiRequest(`/api/reminders/${id}`, {
      method: 'PUT',
      body: JSON.stringify(updateData),
    });
  },

  /**
   * Toggles completion status of a reminder.
   */
  async toggleReminder(id) {
    return apiRequest(`/api/reminders/${id}/toggle`, {
      method: 'PATCH',
    });
  },

  /**
   * Deletes a reminder.
   */
  async deleteReminder(id) {
    return apiRequest(`/api/reminders/${id}`, {
      method: 'DELETE',
    });
  },
};
