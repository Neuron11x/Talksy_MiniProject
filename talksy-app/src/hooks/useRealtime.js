import { useContext } from 'react';
import { RealtimeContext } from '../contexts/RealtimeContext';

/**
 * useRealtime()
 * Convenience hook that accesses the RealtimeContext.
 * Must be called inside a component that is a descendant of <RealtimeProvider>.
 */
export function useRealtime() {
  const ctx = useContext(RealtimeContext);
  if (!ctx) {
    throw new Error('useRealtime must be used within a RealtimeProvider');
  }
  return ctx;
}
