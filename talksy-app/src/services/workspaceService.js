import { apiRequest } from './apiClient';

/**
 * Service for workspace-level API operations.
 */

/**
 * Retrieves the list of members for a workspace.
 * @param {number|string} workspaceId
 * @returns {Promise<Array>}
 */
export async function getWorkspaceMembers(workspaceId) {
  return apiRequest(`/api/workspaces/${workspaceId}/members`, {
    method: 'GET',
  });
}

/**
 * Retrieves the current online presence snapshot for all members in a workspace.
 * @param {number|string} workspaceId
 * @returns {Promise<Array<{userId: number, email: string, fullName: string, displayName: string, initials: string, avatarColor: string, role: string, status: 'ONLINE'|'OFFLINE', timestamp: string}>>}
 */
export async function getWorkspacePresence(workspaceId) {
  return apiRequest(`/api/workspaces/${workspaceId}/presence`, {
    method: 'GET',
  });
}

/**
 * Searches registered Talksy users who are NOT yet members of the specified workspace.
 */
export async function searchUsersToAdd(workspaceId, query = '') {
  return apiRequest(`/api/workspaces/${workspaceId}/users/search?query=${encodeURIComponent(query)}`, {
    method: 'GET',
  });
}

/**
 * Adds an existing registered user to the workspace.
 */
export async function addWorkspaceMember(workspaceId, userId, role = 'MEMBER') {
  return apiRequest(`/api/workspaces/${workspaceId}/members`, {
    method: 'POST',
    body: JSON.stringify({ userId, role }),
  });
}

/**
 * Removes a member from the workspace.
 */
export async function removeWorkspaceMember(workspaceId, userId) {
  return apiRequest(`/api/workspaces/${workspaceId}/members/${userId}`, {
    method: 'DELETE',
  });
}

/**
 * Creates a new workspace invitation code/link.
 */
export async function createInvitation(workspaceId, options = {}) {
  return apiRequest(`/api/workspaces/${workspaceId}/invitations`, {
    method: 'POST',
    body: JSON.stringify(options),
  });
}

/**
 * Lists all active invitations for a workspace.
 */
export async function listInvitations(workspaceId) {
  return apiRequest(`/api/workspaces/${workspaceId}/invitations`, {
    method: 'GET',
  });
}

/**
 * Validates and retrieves an invitation anonymously by code.
 */
export async function getInvitationByCode(code) {
  return apiRequest(`/api/auth/invitations/${encodeURIComponent(code)}`, {
    method: 'GET',
  });
}

/**
 * Lists all workspaces the authenticated user is a member of.
 */
export async function listMyWorkspaces() {
  return apiRequest('/api/workspaces', {
    method: 'GET',
  });
}

/**
 * Validates membership and activates the selected workspace for the current user.
 */
export async function selectWorkspace(workspaceId) {
  return apiRequest(`/api/workspaces/${workspaceId}/select`, {
    method: 'POST',
  });
}

/**
 * Creates a new workspace for the already-authenticated user.
 */
export async function createWorkspace({ name, slug }) {
  return apiRequest('/api/workspaces', {
    method: 'POST',
    body: JSON.stringify({ name, slug }),
  });
}

/**
 * Joins an existing workspace using an invitation code for the authenticated user.
 */
export async function joinWorkspaceByCode(inviteCode) {
  return apiRequest('/api/workspaces/join', {
    method: 'POST',
    body: JSON.stringify({ inviteCode }),
  });
}
