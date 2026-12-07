import { useState } from 'react';
import { useNavigate, useLocation } from 'react-router-dom';
import { useAuth } from '../hooks/useAuth';
import TalksyLogo from '../components/TalksyLogo';

export default function WorkspaceSelectPage() {
  const navigate = useNavigate();
  const location = useLocation();
  const {
    user,
    switchWorkspace,
    createWorkspaceAndSelect,
    joinWorkspaceAndSelect,
    logout,
  } = useAuth();

  const authorizedWorkspaces = Array.isArray(user?.workspaces) ? user.workspaces : [];
  const hasWorkspaces = authorizedWorkspaces.length > 0;

  const [mode, setMode] = useState(hasWorkspaces ? 'list' : 'create'); // 'list' | 'create' | 'join'
  const [selectingId, setSelectingId] = useState(null);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState(null);

  const [wsName, setWsName] = useState('');
  const [wsSlug, setWsSlug] = useState('');
  const [inviteCode, setInviteCode] = useState('');

  const from = location.state?.from?.pathname;
  const destination =
    typeof from === 'string' && from.startsWith('/') && !from.startsWith('//') && from !== '/workspaces'
      ? from
      : '/chat';

  const handleSelectWorkspace = async (workspaceId) => {
    setError(null);
    setSelectingId(workspaceId);
    try {
      await switchWorkspace(workspaceId);
      navigate(destination, { replace: true });
    } catch (err) {
      setError(err.message || 'Unable to access this workspace. Your membership may have changed.');
    } finally {
      setSelectingId(null);
    }
  };

  const handleCreateWorkspace = async (e) => {
    e.preventDefault();
    setError(null);
    if (!wsName.trim() || wsSlug.trim().length < 2) {
      setError('Workspace name and URL slug (min. 2 characters) are required.');
      return;
    }
    setSubmitting(true);
    try {
      await createWorkspaceAndSelect({
        name: wsName.trim(),
        slug: wsSlug.trim().toLowerCase(),
      });
      navigate('/chat', { replace: true });
    } catch (err) {
      setError(err.message || 'Could not create workspace.');
    } finally {
      setSubmitting(false);
    }
  };

  const handleJoinWorkspace = async (e) => {
    e.preventDefault();
    setError(null);
    if (!inviteCode.trim()) {
      setError('Invitation code is required.');
      return;
    }
    setSubmitting(true);
    try {
      await joinWorkspaceAndSelect(inviteCode.trim());
      navigate('/chat', { replace: true });
    } catch (err) {
      setError(err.message || 'Could not join workspace with that invitation code.');
    } finally {
      setSubmitting(false);
    }
  };

  const handleSignOut = async () => {
    await logout();
    navigate('/login', { replace: true });
  };

  return (
    <div className="login-page">
      <div className="login-card-wrap" style={{ maxWidth: '540px' }}>
        <div className="login-brand">
          <TalksyLogo size={48} textSize="1.5rem" />
          <p>
            Signed in as <strong>{user?.email}</strong>
          </p>
        </div>

        <div className="login-card">
          <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: '8px', marginBottom: '12px', flexWrap: 'wrap' }}>
            <h1 className="login-title" style={{ margin: 0 }}>
              {hasWorkspaces ? 'Select a workspace' : 'Get started with a workspace'}
            </h1>
            {user?.workspace && (
              <button
                type="button"
                className="btn btn-ghost"
                style={{ fontSize: '0.75rem', padding: '4px 8px' }}
                onClick={() => navigate('/chat')}
              >
                Back to {user.workspace.name}
              </button>
            )}
          </div>

          <p style={{ margin: '0 0 1rem', fontSize: '0.8125rem', color: 'var(--color-on-surface-variant)' }}>
            {hasWorkspaces
              ? 'Choose one of your authorized workspaces below, or create or join another team.'
              : 'Your account is not currently a member of any workspace. Create a new workspace or join an existing one with an invitation code.'}
          </p>

          {error && (
            <div
              role="alert"
              style={{
                padding: '10px 14px',
                marginBottom: '1rem',
                borderRadius: '0.375rem',
                background: 'var(--color-error-container, #FEE2E2)',
                border: '1px solid var(--color-error, #FCA5A5)',
                color: 'var(--color-on-error-container, #B91C1C)',
                fontSize: '0.8125rem',
                display: 'flex',
                alignItems: 'center',
                gap: '8px',
              }}
            >
              <span className="material-symbols-outlined" style={{ fontSize: '18px', flexShrink: 0 }}>error</span>
              <span>{error}</span>
            </div>
          )}

          {/* Tab Switcher */}
          <div style={{ display: 'flex', gap: '6px', marginBottom: '1rem', flexWrap: 'wrap' }}>
            {hasWorkspaces && (
              <button
                type="button"
                className={`btn ${mode === 'list' ? 'btn-primary' : 'btn-secondary'}`}
                onClick={() => { setError(null); setMode('list'); }}
              >
                My Workspaces ({authorizedWorkspaces.length})
              </button>
            )}
            <button
              type="button"
              className={`btn ${mode === 'create' ? 'btn-primary' : 'btn-secondary'}`}
              onClick={() => { setError(null); setMode('create'); }}
            >
              Create Workspace
            </button>
            <button
              type="button"
              className={`btn ${mode === 'join' ? 'btn-primary' : 'btn-secondary'}`}
              onClick={() => { setError(null); setMode('join'); }}
            >
              Join with Invitation
            </button>
          </div>

          {/* Case B: Authorized Workspaces List */}
          {mode === 'list' && hasWorkspaces && (
            <div style={{ display: 'flex', flexDirection: 'column', gap: '8px' }}>
              {authorizedWorkspaces.map((ws) => {
                const isBusy = selectingId === ws.id;
                const isCurrent = user?.workspace?.id === ws.id;
                return (
                  <button
                    key={ws.id}
                    type="button"
                    disabled={Boolean(selectingId)}
                    onClick={() => handleSelectWorkspace(ws.id)}
                    style={{
                      display: 'flex',
                      alignItems: 'center',
                      justifyContent: 'space-between',
                      gap: '12px',
                      width: '100%',
                      padding: '12px 14px',
                      borderRadius: '0.5rem',
                      border: isCurrent ? '2px solid var(--color-primary)' : '1px solid var(--color-border)',
                      background: 'var(--color-surface-container-low)',
                      color: 'var(--color-on-surface)',
                      cursor: selectingId ? 'wait' : 'pointer',
                      textAlign: 'left',
                      fontFamily: 'var(--font-sans)',
                    }}
                  >
                    <div style={{ minWidth: 0 }}>
                      <div style={{ fontWeight: 600, fontSize: '0.9375rem', display: 'flex', alignItems: 'center', gap: '8px' }}>
                        <span>{ws.name}</span>
                        {ws.role && (
                          <span className="section-badge" style={{ fontSize: '0.6875rem', fontWeight: 600 }}>
                            {ws.role}
                          </span>
                        )}
                      </div>
                      <div style={{ fontSize: '0.75rem', color: 'var(--color-on-surface-variant)', fontFamily: 'var(--font-mono)', marginTop: '2px' }}>
                        /{ws.slug}
                      </div>
                    </div>
                    <span style={{ fontSize: '0.8125rem', fontWeight: 600, color: 'var(--color-primary)', flexShrink: 0 }}>
                      {isBusy ? 'Opening...' : isCurrent ? 'Active →' : 'Open →'}
                    </span>
                  </button>
                );
              })}
            </div>
          )}

          {/* Case C / Create New Workspace */}
          {mode === 'create' && (
            <form onSubmit={handleCreateWorkspace}>
              <div className="form-group">
                <label htmlFor="ws-create-name" className="form-label">Workspace Name</label>
                <input
                  id="ws-create-name"
                  className="form-input"
                  type="text"
                  placeholder="Acme Engineering"
                  value={wsName}
                  onChange={(e) => setWsName(e.target.value)}
                  disabled={submitting}
                  required
                />
              </div>
              <div className="form-group">
                <label htmlFor="ws-create-slug" className="form-label">Workspace URL Slug</label>
                <input
                  id="ws-create-slug"
                  className="form-input"
                  type="text"
                  placeholder="acme-engineering"
                  value={wsSlug}
                  onChange={(e) => setWsSlug(e.target.value)}
                  disabled={submitting}
                  required
                />
              </div>
              <button type="submit" className="submit-btn" disabled={submitting}>
                {submitting ? 'Creating Workspace...' : 'Create Workspace'}
              </button>
            </form>
          )}

          {/* Case C / Join Workspace with Invitation */}
          {mode === 'join' && (
            <form onSubmit={handleJoinWorkspace}>
              <div className="form-group">
                <label htmlFor="ws-join-code" className="form-label">Invitation Code</label>
                <input
                  id="ws-join-code"
                  className="form-input"
                  type="text"
                  placeholder="INV-XXXXXXXXXXXX"
                  value={inviteCode}
                  onChange={(e) => setInviteCode(e.target.value)}
                  disabled={submitting}
                  required
                />
              </div>
              <button type="submit" className="submit-btn" disabled={submitting}>
                {submitting ? 'Joining Workspace...' : 'Join Workspace'}
              </button>
            </form>
          )}

          <div className="login-links" style={{ justifyContent: 'flex-end' }}>
            <button
              type="button"
              onClick={handleSignOut}
              style={{
                background: 'none',
                border: 'none',
                color: 'var(--color-on-surface-variant)',
                cursor: 'pointer',
                fontSize: '0.75rem',
                fontFamily: 'var(--font-sans)',
                padding: 0,
              }}
            >
              Sign out
            </button>
          </div>
        </div>
      </div>
    </div>
  );
}
