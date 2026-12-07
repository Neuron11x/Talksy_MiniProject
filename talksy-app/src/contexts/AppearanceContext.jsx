import { createContext, useState, useEffect, useCallback, useMemo } from 'react';
import { useAuth } from '../hooks/useAuth';
import { preferenceService } from '../services/preferenceService';

// eslint-disable-next-line react/only-export-components -- AppearanceContext and AppearanceProvider are intentionally co-located
export const AppearanceContext = createContext(null);

const DEFAULT_THEME = 'system';
const DEFAULT_DENSITY = 'comfortable';
const DEFAULT_FONT_SIZE = 'default';
const PUBLIC_THEME_STORAGE_KEY = 'talksy_public_theme';

function getStoredPublicTheme() {
  if (typeof window === 'undefined') return null;
  try {
    const val = window.localStorage.getItem(PUBLIC_THEME_STORAGE_KEY);
    if (val === 'light' || val === 'dark' || val === 'system') {
      return val;
    }
  } catch {
    // Ignore storage access restrictions
  }
  return null;
}

function saveStoredPublicTheme(value) {
  if (typeof window === 'undefined') return;
  try {
    if (value === 'light' || value === 'dark' || value === 'system') {
      window.localStorage.setItem(PUBLIC_THEME_STORAGE_KEY, value);
    }
  } catch {
    // Ignore storage access restrictions
  }
}

function getSystemTheme() {
  if (typeof window !== 'undefined' && window.matchMedia) {
    return window.matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light';
  }
  return 'light';
}

export function AppearanceProvider({ children }) {
  const { user, isAuthenticated } = useAuth();

  const [theme, setThemeState] = useState(() => getStoredPublicTheme() || DEFAULT_THEME);
  const [density, setDensityState] = useState(DEFAULT_DENSITY);
  const [fontSize, setFontSizeState] = useState(DEFAULT_FONT_SIZE);
  const [systemIsDark, setSystemIsDark] = useState(() => getSystemTheme() === 'dark');
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState(null);

  // Listen to OS prefers-color-scheme changes
  useEffect(() => {
    if (typeof window === 'undefined' || !window.matchMedia) return;
    const mediaQuery = window.matchMedia('(prefers-color-scheme: dark)');

    const handler = (e) => {
      setSystemIsDark(e.matches);
    };

    if (mediaQuery.addEventListener) {
      mediaQuery.addEventListener('change', handler);
      return () => mediaQuery.removeEventListener('change', handler);
    } else if (mediaQuery.addListener) {
      mediaQuery.addListener(handler);
      return () => mediaQuery.removeListener(handler);
    }
  }, []);

  const resolvedTheme = useMemo(() => {
    if (theme === 'system') {
      return systemIsDark ? 'dark' : 'light';
    }
    return theme === 'dark' ? 'dark' : 'light';
  }, [theme, systemIsDark]);

  // Apply data attributes to document.documentElement immediately
  useEffect(() => {
    const root = document.documentElement;
    root.setAttribute('data-theme', resolvedTheme);
    root.setAttribute('data-density', density);
    root.setAttribute('data-font-size', fontSize);
    root.style.colorScheme = resolvedTheme;
  }, [resolvedTheme, density, fontSize]);

  // Load preferences from backend when authenticated user changes
  useEffect(() => {
    let cancelled = false;

    if (!isAuthenticated || !user) {
      setThemeState(getStoredPublicTheme() || DEFAULT_THEME);
      setDensityState(DEFAULT_DENSITY);
      setFontSizeState(DEFAULT_FONT_SIZE);
      return;
    }

    async function loadUserPreferences() {
      setLoading(true);
      setError(null);
      try {
        const prefs = await preferenceService.getPreferences();
        if (!cancelled && prefs) {
          if (prefs.theme) setThemeState(prefs.theme.toLowerCase());
          if (prefs.messageDensity) setDensityState(prefs.messageDensity.toLowerCase());
          if (prefs.fontSize) setFontSizeState(prefs.fontSize.toLowerCase());
        }
      } catch (err) {
        if (!cancelled) {
          console.warn('Failed to load user appearance preferences:', err);
          setError('Could not load preferences');
        }
      } finally {
        if (!cancelled) {
          setLoading(false);
        }
      }
    }

    loadUserPreferences();

    return () => {
      cancelled = true;
    };
  }, [isAuthenticated, user]);

  // Optimistic updater that persists to backend
  const updatePreferences = useCallback(async (updates) => {
    if (!updates) return;

    if (updates.theme !== undefined) {
      setThemeState(updates.theme);
      if (!isAuthenticated) {
        saveStoredPublicTheme(updates.theme);
      }
    }
    if (updates.messageDensity !== undefined || updates.density !== undefined) {
      setDensityState(updates.messageDensity || updates.density);
    }
    if (updates.fontSize !== undefined) {
      setFontSizeState(updates.fontSize);
    }

    if (isAuthenticated) {
      try {
        setError(null);
        const payload = {
          theme: updates.theme || theme,
          messageDensity: updates.messageDensity || updates.density || density,
          fontSize: updates.fontSize || fontSize,
        };
        const saved = await preferenceService.updatePreferences(payload);
        if (saved) {
          if (saved.theme) setThemeState(saved.theme.toLowerCase());
          if (saved.messageDensity) setDensityState(saved.messageDensity.toLowerCase());
          if (saved.fontSize) setFontSizeState(saved.fontSize.toLowerCase());
        }
      } catch (err) {
        console.error('Failed to save appearance preferences:', err);
        setError('Failed to save preferences');
      }
    }
  }, [isAuthenticated, theme, density, fontSize]);

  const setTheme = useCallback((newTheme) => {
    updatePreferences({ theme: newTheme });
  }, [updatePreferences]);

  const setDensity = useCallback((newDensity) => {
    updatePreferences({ messageDensity: newDensity });
  }, [updatePreferences]);

  const setFontSize = useCallback((newFontSize) => {
    updatePreferences({ fontSize: newFontSize });
  }, [updatePreferences]);

  const value = useMemo(
    () => ({
      theme,
      resolvedTheme,
      density,
      fontSize,
      setTheme,
      setDensity,
      setFontSize,
      updatePreferences,
      loading,
      error,
    }),
    [theme, resolvedTheme, density, fontSize, setTheme, setDensity, setFontSize, updatePreferences, loading, error]
  );

  return <AppearanceContext.Provider value={value}>{children}</AppearanceContext.Provider>;
}
