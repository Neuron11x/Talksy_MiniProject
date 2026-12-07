import { useNavigate } from 'react-router-dom';
import TalksyLogo from '../components/TalksyLogo';
import { useAuth } from '../hooks/useAuth';

/**
 * AccessDeniedPage
 * ─────────────────────────────────────────────────────────────────────────────
 * 403 Forbidden page displayed when an authenticated user attempts to access
 * an administrative or role-restricted page without appropriate permissions.
 * ─────────────────────────────────────────────────────────────────────────────
 */
export default function AccessDeniedPage({ requiredRole = 'OWNER or ADMIN', userRole }) {
  const navigate = useNavigate();
  const { user } = useAuth();
  const currentRole = userRole || user?.role || 'MEMBER';

  return (
    <div
      style={{
        display: 'flex',
        alignItems: 'center',
        justifyContent: 'center',
        minHeight: '100vh',
        background: 'var(--color-surface, #F8FAFC)',
        fontFamily: 'var(--font-sans, system-ui, sans-serif)',
        padding: '1.5rem',
      }}
    >
      <div
        style={{
          maxWidth: '480px',
          width: '100%',
          background: 'var(--color-surface-container-lowest, #FFFFFF)',
          border: '1px solid var(--color-border, #E2E8F0)',
          borderRadius: '0.75rem',
          padding: '2rem',
          boxShadow: '0 4px 12px rgba(0, 0, 0, 0.05)',
          textAlign: 'center',
        }}
      >
        <div style={{ display: 'flex', justifyContent: 'center', marginBottom: '1.5rem' }}>
          <TalksyLogo size={48} />
        </div>

        <div
          style={{
            width: '56px',
            height: '56px',
            borderRadius: '50%',
            background: '#FEE2E2',
            color: '#DC2626',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
            margin: '0 auto 1rem',
          }}
        >
          <span className="material-symbols-outlined" style={{ fontSize: '32px' }}>
            lock
          </span>
        </div>

        <h1
          style={{
            fontSize: '1.25rem',
            fontWeight: 700,
            color: 'var(--color-on-surface, #0F172A)',
            margin: '0 0 0.5rem',
          }}
        >
          403 — Access Denied
        </h1>

        <p
          style={{
            fontSize: '0.875rem',
            color: 'var(--color-on-surface-variant, #64748B)',
            margin: '0 0 1.25rem',
            lineHeight: 1.5,
          }}
        >
          You do not have permission to access this section. This page requires administrative privileges.
        </p>

        <div
          style={{
            background: 'var(--color-surface-container-low, #F1F5F9)',
            borderRadius: '0.5rem',
            padding: '0.75rem 1rem',
            marginBottom: '1.5rem',
            fontSize: '0.8125rem',
            display: 'flex',
            flexDirection: 'column',
            gap: '4px',
            textAlign: 'left',
          }}
        >
          <div style={{ display: 'flex', justifyContent: 'space-between' }}>
            <span style={{ color: 'var(--color-outline, #64748B)' }}>Your Role:</span>
            <span style={{ fontWeight: 600, color: '#DC2626' }}>{currentRole}</span>
          </div>
          <div style={{ display: 'flex', justifyContent: 'space-between' }}>
            <span style={{ color: 'var(--color-outline, #64748B)' }}>Required Role:</span>
            <span style={{ fontWeight: 600, color: 'var(--color-on-surface, #0F172A)' }}>{requiredRole}</span>
          </div>
        </div>

        <div style={{ display: 'flex', gap: '0.75rem', justifyContent: 'center' }}>
          <button
            type="button"
            className="btn btn-secondary"
            onClick={() => navigate('/settings')}
            style={{ padding: '8px 16px', fontSize: '0.875rem' }}
          >
            My Settings
          </button>
          <button
            type="button"
            className="btn btn-primary"
            onClick={() => navigate('/chat')}
            style={{ padding: '8px 16px', fontSize: '0.875rem' }}
          >
            Return to Chat
          </button>
        </div>
      </div>
    </div>
  );
}

