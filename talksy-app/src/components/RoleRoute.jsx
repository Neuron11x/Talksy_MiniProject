import { Navigate, Outlet, useLocation } from 'react-router-dom';
import { useAuth } from '../hooks/useAuth';
import AccessDeniedPage from '../pages/AccessDeniedPage';

/**
 * RoleRoute
 * ─────────────────────────────────────────────────────────────────────────────
 * Protects administrative and role-restricted routes (e.g. OWNER / ADMIN).
 * - While session is loading, renders a minimal branded loader.
 * - When unauthenticated, redirects to /login with state.
 * - When authenticated but role is unauthorized, renders AccessDeniedPage.
 * - When authenticated and authorized, renders <Outlet />.
 * ─────────────────────────────────────────────────────────────────────────────
 */
export default function RoleRoute({ allowedRoles = ['OWNER', 'ADMIN'] }) {
  const { user, isAuthenticated, loading } = useAuth();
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
    return <Navigate to="/login" state={{ from: location }} replace />;
  }

  const role = (user?.role || 'MEMBER').toUpperCase();
  const isAllowed = allowedRoles.map((r) => r.toUpperCase()).includes(role);

  if (!isAllowed) {
    return <AccessDeniedPage requiredRole={allowedRoles.join(' or ')} userRole={role} />;
  }

  return <Outlet />;
}

