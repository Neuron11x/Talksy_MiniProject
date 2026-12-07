import { useContext } from 'react';
import { AppearanceContext } from '../contexts/AppearanceContext';

/**
 * useAppearance()
 * Convenience hook that reads the AppearanceContext.
 * Must be called inside a component that is a descendant of <AppearanceProvider>.
 */
export function useAppearance() {
  const ctx = useContext(AppearanceContext);
  if (!ctx) {
    throw new Error('useAppearance must be called inside an <AppearanceProvider>');
  }
  return ctx;
}

