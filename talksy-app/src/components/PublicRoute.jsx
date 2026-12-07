import { Navigate, Outlet, useLocation } from 'react-router-dom';
import { useAuth } from '../hooks/useAuth';

/**
 * PublicRoute
 * ─────────────────────────────────────────────────────────────────────────────
 * Protects public-only pages (e.g. /login, /register).
 * While authentication is initializing, renders a minimal branded loader.
 * When authenticated, redirects to /chat (or location.state?.from).
 * When unauthenticated, renders <Outlet />.
 * ─────────────────────────────────────────────────────────────────────────────
 */
export default function PublicRoute() {
  const { isAuthenticated, loading } = useAuth();
  const location = useLocation();

  if (loading) {
    return (
      <div
        style={{
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
          height: '100vh',
          background: 'var(--color-surface, #F8FAFC)',
          color: 'var(--color-primary, #2563EB)',
          fontFamily: 'var(--font-sans, system-ui, sans-serif)',
          flexDirection: 'column',
          gap: '12px',
        }}
      >
        <span className="material-symbols-outlined spin" style={{ fontSize: '32px' }}>
          progress_activity
        </span>
        <span style={{ fontSize: '0.875rem', color: 'var(--color-on-surface-variant, #64748B)', fontWeight: 500 }}>
          Loading Talksy...
        </span>
      </div>
    );
  }

  if (isAuthenticated) {
    const from = location.state?.from?.pathname;
    const dest = (typeof from === 'string' && from.startsWith('/') && !from.startsWith('//')) ? from : '/chat';
    return <Navigate to={dest} replace />;
  }

  return <Outlet />;
}

