import { useState } from 'react';
import { Link, useNavigate, useLocation } from 'react-router-dom';
import { useAuth } from '../hooks/useAuth';
import TalksyLogo from '../components/TalksyLogo';

/** Guard against open-redirect: only allow internal paths. */
function isSafeRedirect(path) {
  return typeof path === 'string' && path.startsWith('/') && !path.startsWith('//');
}

export default function LoginPage() {
  const navigate = useNavigate();
  const location = useLocation();
  const { login } = useAuth();

  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [showPwd, setShowPwd] = useState(false);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState(null);
  const [forgotNotice, setForgotNotice] = useState(false);

  const handleSignIn = async (e) => {
    e.preventDefault();
    setError(null);
    setForgotNotice(false);

    if (!email.trim() || !password) {
      setError('Email and password are required.');
      return;
    }

    setLoading(true);

    try {
      const result = await login({ email: email.trim(), password });
      const resolvedUser = result?.user;

      if (!resolvedUser?.workspace) {
        navigate('/workspaces', { replace: true });
        return;
      }

      const from = location.state?.from?.pathname;
      const destination = isSafeRedirect(from) ? from : '/chat';
      navigate(destination, { replace: true });
    } catch (err) {
      setError(err.message || 'Invalid email or password. Please try again.');
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="login-page">
      <div className="login-card-wrap">
        {/* Brand Header */}
        <div className="login-brand">
          <Link to="/" style={{ textDecoration: 'none' }} aria-label="Return to Talksy landing page">
            <TalksyLogo size={56} textSize="1.75rem" />
          </Link>
          <p>Real-time communication meets structured productivity.</p>
        </div>

        <div className="login-card">
          <h1 className="login-title" style={{ marginBottom: '1rem' }}>Sign in to Talksy</h1>

          {/* Error Notice */}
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

          {/* Forgot Password Info Notice */}
          {forgotNotice && (
            <div
              role="status"
              style={{
                padding: '10px 14px',
                marginBottom: '1rem',
                borderRadius: '0.375rem',
                background: 'var(--color-info-container, #EFF6FF)',
                border: '1px solid var(--color-outline-variant, #BFDBFE)',
                color: 'var(--color-on-info-container, #1D4ED8)',
                fontSize: '0.8125rem',
                display: 'flex',
                alignItems: 'flex-start',
                gap: '8px',
              }}
            >
              <span className="material-symbols-outlined" style={{ fontSize: '18px', flexShrink: 0, marginTop: '1px' }}>info</span>
              <span>
                Self-service password reset emails are not enabled on this server. Contact your workspace owner or administrator to reset your credentials.
              </span>
            </div>
          )}

          <form onSubmit={handleSignIn}>
            <div className="form-group">
              <label htmlFor="login-email" className="form-label">Work Email</label>
              <div className="input-wrap">
                <input
                  id="login-email"
                  className="form-input"
                  type="email"
                  autoComplete="email"
                  placeholder="alex@acme-corp.com"
                  value={email}
                  onChange={(e) => setEmail(e.target.value)}
                  disabled={loading}
                  required
                />
                <span className="material-symbols-outlined input-icon">mail</span>
              </div>
            </div>

            <div className="form-group">
              <div className="form-label">
                <label htmlFor="login-password">Password</label>
                <button
                  type="button"
                  onClick={() => setForgotNotice((prev) => !prev)}
                  style={{
                    background: 'none',
                    border: 'none',
                    padding: 0,
                    color: 'var(--color-primary)',
                    fontSize: '0.75rem',
                    fontWeight: 500,
                    cursor: 'pointer',
                    fontFamily: 'var(--font-sans)',
                  }}
                >
                  Forgot password?
                </button>
              </div>
              <div className="input-wrap">
                <input
                  id="login-password"
                  className="form-input"
                  type={showPwd ? 'text' : 'password'}
                  autoComplete="current-password"
                  placeholder="••••••••••••"
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  disabled={loading}
                  required
                />
                <button
                  type="button"
                  className="toggle-pwd"
                  onClick={() => setShowPwd(!showPwd)}
                  disabled={loading}
                >
                  {showPwd ? 'Hide' : 'Show'}
                </button>
              </div>
            </div>

            <button type="submit" className="submit-btn" disabled={loading}>
              {loading ? (
                <>
                  <span className="material-symbols-outlined spin" style={{ fontSize: '18px' }}>progress_activity</span>
                  <span>Signing in...</span>
                </>
              ) : (
                <>
                  <span>Sign In</span>
                  <span className="material-symbols-outlined" style={{ fontSize: '18px' }}>arrow_forward</span>
                </>
              )}
            </button>
          </form>

          <div className="login-links">
            <Link to="/register">Create account</Link>
            <span>•</span>
            <Link to="/">Back to home</Link>
          </div>
        </div>

        {/* Minimal Honest Session Footer */}
        <div className="login-footer">
          <div className="compliance-badges">
            <div className="badge-item">
              <span className="material-symbols-outlined" style={{ fontSize: '15px', color: 'var(--color-primary)' }}>verified_user</span>
              <span>JWT + HttpOnly Refresh Rotation</span>
            </div>
            <span>•</span>
            <div className="badge-item">
              <span className="material-symbols-outlined" style={{ fontSize: '15px', color: 'var(--color-primary)' }}>shield_lock</span>
              <span>CSRF Protected Sessions</span>
            </div>
          </div>
          <div className="copyright">© 2026 Talksy. All rights reserved.</div>
        </div>
      </div>
    </div>
  );
}
