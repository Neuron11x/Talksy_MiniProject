import { apiRequest } from './apiClient';

export const preferenceService = {
  /**
   * Fetch current user's appearance preferences from the backend.
   * @returns {Promise<{ theme: string, messageDensity: string, fontSize: string }>}
   */
  async getPreferences() {
    return apiRequest('/api/users/preferences');
  },

  /**
   * Update current user's appearance preferences in the backend.
   * @param {{ theme?: string, messageDensity?: string, fontSize?: string }} updates
   * @returns {Promise<{ theme: string, messageDensity: string, fontSize: string }>}
   */
  async updatePreferences(updates) {
    return apiRequest('/api/users/preferences', {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(updates),
    });
  },
};

