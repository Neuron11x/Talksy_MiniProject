import { apiRequest, setCsrfToken } from './apiClient';

/**
 * Authentication API Service.
 * Connects frontend flows to the Spring Boot /api/auth endpoints.
 */
export const authService = {
  /**
   * Initializes CSRF protection by requesting a token from the server.
   * Spring Security sets the XSRF-TOKEN cookie and returns token details.
   */
  async initCsrf() {
    try {
      const data = await apiRequest('/api/auth/csrf', { method: 'GET' });
      if (data?.token) {
        setCsrfToken(data.token);
      }
      return data;
    } catch {
      // If CSRF endpoint fails, return null gracefully; mutating requests will fallback to cookie
      return null;
    }
  },

  /**
   * Registers a new user and creates their primary workspace.
   * Returns { accessToken, tokenType, expiresIn, user }.
   */
  async register({ fullName, email, password, workspaceName, workspaceSlug, inviteCode }) {
    await this.initCsrf();
    return apiRequest('/api/auth/register', {
      method: 'POST',
      body: JSON.stringify({
        fullName,
        email,
        password,
        workspaceName,
        workspaceSlug,
        inviteCode,
      }),
    });
  },

  /**
   * Authenticates user with email and password.
   * Returns { accessToken, tokenType, expiresIn, user }.
   */
  async login({ email, password }) {
    await this.initCsrf();
    return apiRequest('/api/auth/login', {
      method: 'POST',
      body: JSON.stringify({ email, password }),
    });
  },

  /**
   * Restores session or rotates access token using HttpOnly refresh cookie.
   * Requires CSRF token header for cookie-authenticated mutation.
   */
  async refresh() {
    await this.initCsrf();
    return apiRequest('/api/auth/refresh', {
      method: 'POST',
    });
  },

  /**
   * Revokes refresh token on the server and clears session.
   */
  async logout() {
    try {
      await this.initCsrf();
      return await apiRequest('/api/auth/logout', {
        method: 'POST',
      });
    } catch {
      // Even if network or server revocation fails, local state will still be cleared
      return { message: 'Logged out locally' };
    }
  },

  /**
   * Retrieves profile of currently authenticated user using Bearer token.
   */
  async getMe() {
    return apiRequest('/api/auth/me', {
      method: 'GET',
    });
  },

  /**
   * Validates and retrieves an invitation anonymously by code.
   */
  async getInvitation(code) {
    return apiRequest(`/api/auth/invitations/${encodeURIComponent(code)}`, {
      method: 'GET',
    });
  },
};
