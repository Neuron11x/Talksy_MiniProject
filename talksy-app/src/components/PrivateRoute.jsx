import { Navigate, Outlet, useLocation } from 'react-router-dom';
import { useAuth } from '../hooks/useAuth';

/**
 * PrivateRoute
 * ─────────────────────────────────────────────────────────────────────────────
 * Protects application routes. While authentication restoration is initializing,
 * renders a minimal branded loader. When unauthenticated, redirects to /login
 * preserving the intended destination in router state.
 * ─────────────────────────────────────────────────────────────────────────────
 */
export default function PrivateRoute() {
  const { isAuthenticated, loading, needsWorkspaceSelection } = useAuth();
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

  if (!isAuthenticated) {
    // Pass the attempted path so LoginPage can restore it after login.
    return <Navigate to="/login" state={{ from: location }} replace />;
  }

  if (needsWorkspaceSelection && location.pathname !== '/workspaces') {
    return <Navigate to="/workspaces" state={{ from: location }} replace />;
  }

  // Render the matched child route.
  return <Outlet />;
}
