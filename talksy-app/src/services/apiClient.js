/**
 * Custom error class for API errors with structured backend feedback.
 */
export class ApiError extends Error {
  constructor(message, status = 0, errors = null, data = null) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.errors = errors;
    this.data = data;
    this.isNetworkError = status === 0;
    this.isAuthError = status === 401;
    this.isForbidden = status === 403;
    this.isValidationError = status === 400 && errors !== null;
  }
}

const BASE_URL = (import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080').replace(/\/+$/, '');

// In-memory access token storage (NEVER in localStorage/sessionStorage/cookies)
let inMemoryAccessToken = null;

// In-memory CSRF token
let inMemoryCsrfToken = null;

// Lock for concurrent refresh requests to prevent token rotation replay conflicts
let refreshPromise = null;

// Callback registered by AuthContext when the session expires and needs to be cleared
let onSessionExpiredCallback = null;

// Callback registered by AuthContext to perform access-token refresh
let refreshTokenHandler = null;

// Listeners for token change events (e.g. STOMP connection)
const tokenListeners = new Set();

export function onAccessTokenChange(listener) {
  tokenListeners.add(listener);
  return () => {
    tokenListeners.delete(listener);
  };
}

function notifyTokenChange(token) {
  tokenListeners.forEach((listener) => {
    try {
      listener(token);
    } catch {
      // quiet fail
    }
  });
}

export function setAccessToken(token) {
  inMemoryAccessToken = token;
  notifyTokenChange(token);
}

export function getAccessToken() {
  return inMemoryAccessToken;
}

export function clearAccessToken() {
  inMemoryAccessToken = null;
  notifyTokenChange(null);
}

export function setCsrfToken(token) {
  inMemoryCsrfToken = token;
}

export function setOnSessionExpired(callback) {
  onSessionExpiredCallback = callback;
}

export function setRefreshTokenHandler(handler) {
  refreshTokenHandler = handler;
}

/**
 * Triggers coordinated token refresh using the existing rotating refresh token handler.
 */
export async function triggerRefreshToken() {
  if (!refreshTokenHandler) {
    throw new Error('No refresh handler registered');
  }
  if (!refreshPromise) {
    refreshPromise = refreshTokenHandler()
      .then((authData) => {
        setAccessToken(authData.accessToken);
        return authData.accessToken;
      })
      .catch((refreshErr) => {
        clearAccessToken();
        if (onSessionExpiredCallback) {
          onSessionExpiredCallback();
        }
        throw refreshErr;
      })
      .finally(() => {
        refreshPromise = null;
      });
  }
  return refreshPromise;
}

/**
 * Reads the XSRF-TOKEN cookie if accessible, otherwise falls back to memory.
 */
function getCookie(name) {
  if (typeof document === 'undefined') return null;
  const match = document.cookie.match(new RegExp('(^|;\\s*)(' + name + ')=([^;]*)'));
  return match ? decodeURIComponent(match[3]) : null;
}

export function resolveCsrfToken() {
  const fromCookie = getCookie('XSRF-TOKEN');
  if (fromCookie) {
    inMemoryCsrfToken = fromCookie;
    return fromCookie;
  }
  return inMemoryCsrfToken;
}

/**
 * Core API request function using native fetch.
 */
export async function apiRequest(endpoint, options = {}) {
  const url = `${BASE_URL}${endpoint.startsWith('/') ? endpoint : `/${endpoint}`}`;

  const headers = {
    Accept: 'application/json',
    ...(options.headers || {}),
  };

  // Only set Content-Type if body is present and not FormData
  if (options.body && !(options.body instanceof FormData) && !headers['Content-Type']) {
    headers['Content-Type'] = 'application/json';
  }

  // Attach in-memory Bearer token to authenticated requests
  if (inMemoryAccessToken && !headers['Authorization']) {
    headers['Authorization'] = `Bearer ${inMemoryAccessToken}`;
  }

  // Attach CSRF token on mutating requests (POST, PUT, PATCH, DELETE)
  const method = (options.method || 'GET').toUpperCase();
  if (['POST', 'PUT', 'PATCH', 'DELETE'].includes(method)) {
    const csrf = resolveCsrfToken();
    if (csrf && !headers['X-XSRF-TOKEN'] && !headers['X-CSRF-TOKEN']) {
      headers['X-XSRF-TOKEN'] = csrf;
    }
  }

  const fetchOptions = {
    ...options,
    method,
    headers,
    credentials: 'include', // Always include HttpOnly cookies (talksy_refresh_token, XSRF-TOKEN)
  };

  let response;
  try {
    response = await fetch(url, fetchOptions);
  } catch {
    throw new ApiError(
      'Unable to connect to the Talksy server. Please check your internet connection or try again later.',
      0
    );
  }

  // Handle 401 Unauthorized for requests that had an access token (token expired renewal flow)
  if (response.status === 401 && !options._isRetry && inMemoryAccessToken && endpoint !== '/api/auth/refresh' && endpoint !== '/api/auth/login') {
    if (refreshTokenHandler) {
      if (!refreshPromise) {
        refreshPromise = refreshTokenHandler()
          .then((authData) => {
            setAccessToken(authData.accessToken);
            return authData.accessToken;
          })
          .catch((refreshErr) => {
            clearAccessToken();
            if (onSessionExpiredCallback) {
              onSessionExpiredCallback();
            }
            throw refreshErr;
          })
          .finally(() => {
            refreshPromise = null;
          });
      }

      try {
        await refreshPromise;
        // Retry original request exactly once with new token
        return apiRequest(endpoint, { ...options, _isRetry: true });
      } catch {
        // Refresh failed, continue to throw original 401 error
      }
    }
  }

  // Safe parsing of response body
  let data = null;
  const contentType = response.headers.get('content-type');
  if (contentType && contentType.includes('application/json')) {
    try {
      data = await response.json();
    } catch {
      data = null;
    }
  } else {
    try {
      const text = await response.text();
      data = text ? { message: text } : null;
    } catch {
      data = null;
    }
  }

  if (!response.ok) {
    const message = data?.message || (response.status === 401
      ? 'Authentication required or invalid credentials.'
      : response.status === 403
      ? 'Access forbidden or CSRF validation failed.'
      : `Request failed with status ${response.status}`);

    const errors = data?.errors || null;
    throw new ApiError(message, response.status, errors, data);
  }

  return data;
}
