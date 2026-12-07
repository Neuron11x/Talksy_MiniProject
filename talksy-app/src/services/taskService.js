import { apiRequest } from './apiClient';

/**
 * Tasks API service connecting to Spring Boot workspace-scoped tasks endpoints.
 */
export const taskService = {
  /**
   * Fetches tasks for the specified workspace with optional filtering.
   */
  async getTasks(workspaceId, filters = {}) {
    if (!workspaceId) {
      throw new Error('Workspace ID is required to fetch tasks');
    }
    const params = new URLSearchParams();
    if (filters.status) params.append('status', filters.status);
    if (filters.assigneeId) params.append('assigneeId', filters.assigneeId);
    if (filters.source) params.append('source', filters.source);
    if (filters.search) params.append('search', filters.search);

    const queryString = params.toString() ? `?${params.toString()}` : '';
    return apiRequest(`/api/workspaces/${workspaceId}/tasks${queryString}`, {
      method: 'GET',
    });
  },

  /**
   * Fetches a single task by ID.
   */
  async getTaskById(workspaceId, taskId) {
    return apiRequest(`/api/workspaces/${workspaceId}/tasks/${taskId}`, {
      method: 'GET',
    });
  },

  /**
   * Creates a new task in the workspace.
   */
  async createTask(workspaceId, taskData) {
    return apiRequest(`/api/workspaces/${workspaceId}/tasks`, {
      method: 'POST',
      body: JSON.stringify(taskData),
    });
  },

  /**
   * Updates an existing task.
   */
  async updateTask(workspaceId, taskId, updateData) {
    return apiRequest(`/api/workspaces/${workspaceId}/tasks/${taskId}`, {
      method: 'PUT',
      body: JSON.stringify(updateData),
    });
  },

  /**
   * Updates task status (e.g., PENDING, COMPLETED, IN_PROGRESS).
   */
  async updateTaskStatus(workspaceId, taskId, status) {
    return apiRequest(`/api/workspaces/${workspaceId}/tasks/${taskId}/status`, {
      method: 'PATCH',
      body: JSON.stringify({ status }),
    });
  },

  /**
   * Deletes a task from the workspace.
   */
  async deleteTask(workspaceId, taskId) {
    return apiRequest(`/api/workspaces/${workspaceId}/tasks/${taskId}`, {
      method: 'DELETE',
    });
  },

  /**
   * Fetches eligible workspace members for task assignments.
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
