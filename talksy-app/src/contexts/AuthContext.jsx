import { createContext, useState, useCallback, useMemo, useEffect, useRef } from 'react';
import { authService } from '../services/authService';
import {
  selectWorkspace as apiSelectWorkspace,
  createWorkspace as apiCreateWorkspace,
  joinWorkspaceByCode as apiJoinWorkspaceByCode,
} from '../services/workspaceService';
import { setAccessToken, clearAccessToken, setOnSessionExpired, setRefreshTokenHandler, apiRequest } from '../services/apiClient';

// eslint-disable-next-line react/only-export-components -- AuthContext and AuthProvider are intentionally co-located (standard React pattern)
export const AuthContext = createContext(null);

function formatUser(dto) {
  if (!dto) return null;
  const workspaces = Array.isArray(dto.workspaces)
    ? dto.workspaces
    : dto.workspace
    ? [dto.workspace]
    : [];
  return {
    ...dto,
    workspaces,
    name: dto.fullName || dto.displayName || dto.email || 'Talksy User',
    initials: dto.initials || 'U',
    role: dto.role || dto.workspace?.role || 'Member',
  };
}

function getLastWorkspaceKey(userId) {
  return userId ? `talksy_last_workspace_${userId}` : null;
}

function readSavedWorkspaceId(userId) {
  const key = getLastWorkspaceKey(userId);
  if (!key || typeof window === 'undefined') return null;
  try {
    const raw = window.localStorage.getItem(key);
    return raw ? Number(raw) : null;
  } catch {
    return null;
  }
}

function saveWorkspaceId(userId, workspaceId) {
  const key = getLastWorkspaceKey(userId);
  if (!key || typeof window === 'undefined') return;
  try {
    if (workspaceId != null) {
      window.localStorage.setItem(key, String(workspaceId));
    } else {
      window.localStorage.removeItem(key);
    }
  } catch {
    // Ignore storage quota/access errors
  }
}

export function AuthProvider({ children }) {
  const [user, setUser] = useState(null);
  const [token, setToken] = useState(null);
  const [loading, setLoading] = useState(true);
  const [workspaceResolution, setWorkspaceResolution] = useState('ready'); // 'ready' | 'choose' | 'none'

  const isRestoringRef = useRef(false);

  const resolveActiveWorkspace = useCallback(async (rawDto) => {
    const formatted = formatUser(rawDto);
    if (!formatted) {
      setWorkspaceResolution('ready');
      return null;
    }

    const authorized = formatted.workspaces || [];
    if (authorized.length === 0) {
      saveWorkspaceId(formatted.id, null);
      setWorkspaceResolution('none');
      return { ...formatted, workspace: null, workspaces: [] };
    }

    if (authorized.length === 1) {
      const onlyWs = authorized[0];
      saveWorkspaceId(formatted.id, onlyWs.id);
      if (formatted.workspace?.id === onlyWs.id) {
        setWorkspaceResolution('ready');
        return formatted;
      }
      try {
        const selected = await apiSelectWorkspace(onlyWs.id);
        setWorkspaceResolution('ready');
        return formatUser(selected);
      } catch {
        setWorkspaceResolution('ready');
        return formatted;
      }
    }

    // Multiple authorized workspaces: restore last-used ONLY if membership is still valid
    const savedId = readSavedWorkspaceId(formatted.id);
    const matchingSaved = savedId != null ? authorized.find((w) => Number(w.id) === Number(savedId)) : null;

    if (matchingSaved) {
      if (formatted.workspace?.id === matchingSaved.id) {
        setWorkspaceResolution('ready');
        return formatted;
      }
      try {
        const selected = await apiSelectWorkspace(matchingSaved.id);
        setWorkspaceResolution('ready');
        return formatUser(selected);
      } catch {
        saveWorkspaceId(formatted.id, null);
      }
    } else if (savedId != null) {
      // Previously saved workspace membership was removed
      saveWorkspaceId(formatted.id, null);
    }

    // No valid saved workspace among multiple memberships -> prompt user to pick one
    setWorkspaceResolution('choose');
    return formatted;
  }, []);

  // Synchronize apiClient when local session expires or requires token renewal
  useEffect(() => {
    setRefreshTokenHandler(async () => {
      const data = await authService.refresh();
      if (data?.accessToken) {
        setToken(data.accessToken);
        if (data?.user) {
          const resolvedUser = await resolveActiveWorkspace(data.user);
          setUser(resolvedUser);
        }
      }
      return data;
    });
    setOnSessionExpired(() => {
      setToken(null);
      setUser(null);
      setWorkspaceResolution('ready');
    });
  }, [resolveActiveWorkspace]);

  /**
   * Session restoration on application boot:
   * 1. Initialize CSRF token from server
   * 2. Attempt token refresh using HttpOnly cookie
   * 3. Verify bearer token via /api/auth/me and resolve authorized workspace
   * 4. Gracefully conclude loading without redirect loop
   */
  useEffect(() => {
    if (isRestoringRef.current) return;
    isRestoringRef.current = true;

    async function restoreSession() {
      try {
        await authService.initCsrf();
        const data = await authService.refresh();
        if (data?.accessToken) {
          setAccessToken(data.accessToken);
          setToken(data.accessToken);
          let authoritativeUser = data.user;
          try {
            const meData = await authService.getMe();
            if (meData) authoritativeUser = meData;
          } catch {
            // fallback to refresh user payload
          }
          const resolvedUser = await resolveActiveWorkspace(authoritativeUser);
          setUser(resolvedUser);
        }
      } catch {
        clearAccessToken();
        setToken(null);
        setUser(null);
        setWorkspaceResolution('ready');
      } finally {
        setLoading(false);
      }
    }

    restoreSession();
  }, [resolveActiveWorkspace]);

  /**
   * Login with email and password.
   */
  const login = useCallback(
    async (credentials) => {
      const data = await authService.login(credentials);
      if (data?.accessToken && data?.user) {
        setAccessToken(data.accessToken);
        setToken(data.accessToken);
        const resolvedUser = await resolveActiveWorkspace(data.user);
        setUser(resolvedUser);
        return { ...data, user: resolvedUser };
      }
      return data;
    },
    [resolveActiveWorkspace]
  );

  /**
   * Register with full name, email, password, workspace name and slug (or invite code).
   */
  const register = useCallback(async (formData) => {
    const data = await authService.register(formData);
    if (data?.accessToken && data?.user) {
      setAccessToken(data.accessToken);
      setToken(data.accessToken);
      const formatted = formatUser(data.user);
      if (formatted?.workspace?.id) {
        saveWorkspaceId(formatted.id, formatted.workspace.id);
      }
      setWorkspaceResolution(formatted?.workspaces?.length > 0 ? 'ready' : 'none');
      setUser(formatted);
    }
    return data;
  }, []);

  /**
   * Switches active workspace after validating membership with the backend.
   */
  const switchWorkspace = useCallback(async (workspaceId) => {
    const updatedDto = await apiSelectWorkspace(workspaceId);
    const formatted = formatUser(updatedDto);
    if (formatted?.workspace?.id) {
      saveWorkspaceId(formatted.id, formatted.workspace.id);
    }
    setWorkspaceResolution('ready');
    setUser(formatted);
    return formatted;
  }, []);

  /**
   * Creates a new workspace for an already-authenticated user and selects it.
   */
  const createWorkspaceAndSelect = useCallback(async ({ name, slug }) => {
    const updatedDto = await apiCreateWorkspace({ name, slug });
    const formatted = formatUser(updatedDto);
    if (formatted?.workspace?.id) {
      saveWorkspaceId(formatted.id, formatted.workspace.id);
    }
    setWorkspaceResolution('ready');
    setUser(formatted);
    return formatted;
  }, []);

  /**
   * Joins an existing workspace using an invitation code and selects it.
   */
  const joinWorkspaceAndSelect = useCallback(async (inviteCode) => {
    const updatedDto = await apiJoinWorkspaceByCode(inviteCode);
    const formatted = formatUser(updatedDto);
    if (formatted?.workspace?.id) {
      saveWorkspaceId(formatted.id, formatted.workspace.id);
    }
    setWorkspaceResolution('ready');
    setUser(formatted);
    return formatted;
  }, []);

  /**
   * Logout user, revoke refresh token on backend, and clear in-memory state.
   */
  const logout = useCallback(async () => {
    try {
      await authService.logout();
    } finally {
      clearAccessToken();
      setToken(null);
      setUser(null);
      setWorkspaceResolution('ready');
    }
  }, []);

  /**
   * Re-fetch the current user profile from /api/users/profile and preserve active workspace selection.
   */
  const refreshUser = useCallback(async () => {
    try {
      const profileData = await apiRequest('/api/users/profile');
      const resolvedUser = await resolveActiveWorkspace(profileData);
      setUser(resolvedUser);
    } catch {
      // silently ignore — user stays as-is
    }
  }, [resolveActiveWorkspace]);

  const needsWorkspaceSelection = Boolean(
    user && (!user.workspace || workspaceResolution === 'choose' || workspaceResolution === 'none')
  );

  const value = useMemo(
    () => ({
      user,
      token,
      isAuthenticated: Boolean(user),
      loading,
      workspaceResolution,
      needsWorkspaceSelection,
      login,
      register,
      logout,
      refreshUser,
      switchWorkspace,
      createWorkspaceAndSelect,
      joinWorkspaceAndSelect,
    }),
    [
      user,
      token,
      loading,
      workspaceResolution,
      needsWorkspaceSelection,
      login,
      register,
      logout,
      refreshUser,
      switchWorkspace,
      createWorkspaceAndSelect,
      joinWorkspaceAndSelect,
    ]
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}
