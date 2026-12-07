import { useState, useEffect } from 'react';
import { Link, useNavigate, useLocation } from 'react-router-dom';
import { useAuth } from '../hooks/useAuth';
import TalksyLogo from '../components/TalksyLogo';
import { getInvitationByCode } from '../services/workspaceService';

const plans = [
  {
    id: 'free',
    name: 'Free',
    price: '$0',
    period: 'forever',
    features: ['Up to 10 members', '5 GB storage', '10K message history', 'Standard support'],
    cta: 'Get started free',
    highlight: false,
  },
  {
    id: 'pro',
    name: 'Pro',
    price: '$7',
    period: 'per user / mo',
    features: ['Unlimited members', '50 GB storage', 'Unlimited history', 'AI task extraction', 'Priority support'],
    cta: 'Start 14-day trial',
    highlight: true,
  },
  {
    id: 'enterprise',
    name: 'Enterprise',
    price: 'Custom',
    period: 'contact us',
    features: ['Everything in Pro', 'SSO / SAML', 'Dedicated SLA', 'Compliance exports', 'On-prem option'],
    cta: 'Contact Sales',
    highlight: false,
  },
];

export default function RegisterPage() {
  const navigate = useNavigate();
  const location = useLocation();
  const { register } = useAuth();

  const [step, setStep] = useState(1); // 1=workspace info, 2=plan, 3=account
  const [selectedPlan, setSelectedPlan] = useState('pro');
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState(null);
  const [agreed, setAgreed] = useState(false);
  const [form, setForm] = useState({ workspaceName: '', workspaceUrl: '', fullName: '', email: '', password: '' });

  const [inviteCode, setInviteCode] = useState(() => {
    if (typeof window === 'undefined') return '';
    return new URLSearchParams(window.location.search).get('invite') || '';
  });
  const [inviteData, setInviteData] = useState(null);

  useEffect(() => {
    const params = new URLSearchParams(location.search);
    const code = params.get('invite');
    if (!code) return;
    setInviteCode(code);
    getInvitationByCode(code)
      .then((data) => {
        setInviteData(data);
        if (data.invitedEmail) {
          setForm((prev) => ({ ...prev, email: data.invitedEmail }));
        }
        setStep(3);
      })
      .catch((err) => {
        setError(err.message || 'Invitation is invalid or expired. You can still create a new workspace.');
      });
  }, [location.search]);

  const handleChange = (e) => {
    setError(null);
    setForm({ ...form, [e.target.name]: e.target.value });
  };

  const handleNext = async (e) => {
    e.preventDefault();
    setError(null);

    if (step === 1) {
      if (!form.workspaceName.trim()) {
        setError('Workspace name is required.');
        return;
      }
      const slug = form.workspaceUrl.trim().toLowerCase();
      if (!slug || slug.length < 2) {
        setError('Workspace URL must be at least 2 characters long.');
        return;
      }
      setStep(2);
      return;
    }

    if (step === 2) {
      setStep(3);
      return;
    }

    // Step 3 submission
    if (!form.fullName.trim()) {
      setError('Full name is required.');
      return;
    }
    if (!form.email.trim()) {
      setError('Work email is required.');
      return;
    }
    if (!form.password || form.password.length < 12) {
      setError('Password must be at least 12 characters long.');
      return;
    }
    if (!agreed) {
      setError('You must agree to the Terms of Service to continue.');
      return;
    }

    setLoading(true);

    try {
      await register({
        fullName: form.fullName.trim(),
        email: form.email.trim(),
        password: form.password,
        workspaceName: inviteCode ? undefined : form.workspaceName.trim(),
        workspaceSlug: inviteCode ? undefined : form.workspaceUrl.trim(),
        inviteCode: inviteCode ? inviteCode.trim() : undefined,
      });

      navigate('/chat', { replace: true });
    } catch (err) {
      setError(err.message || 'Registration failed. Please check your details and try again.');
    } finally {
      setLoading(false);
    }
  };

  const stepLabels = ['Workspace', 'Plan', 'Your Account'];

  return (
    <div className="login-page" style={{ background: 'var(--color-surface)' }}>
      <div className="login-card-wrap" style={{ maxWidth: step === 2 ? '860px' : '480px' }}>
        <div className="login-brand">
          <Link to="/" style={{ textDecoration: 'none' }} aria-label="Return to Talksy landing page">
            <TalksyLogo size={48} textSize="1.5rem" />
          </Link>
          <p>Create your Talksy workspace in minutes.</p>
        </div>

        {/* Step Indicator / Invitation Banner */}
        {inviteData ? (
          <div style={{
            background: 'var(--color-primary-container, #dbeafe)',
            border: '1px solid var(--color-primary)',
            borderRadius: '0.5rem',
            padding: '12px 16px',
            marginBottom: '1.25rem',
            display: 'flex',
            alignItems: 'center',
            gap: '12px',
            width: '100%'
          }}>
            <span className="material-symbols-outlined" style={{ fontSize: '28px', color: 'var(--color-primary)', flexShrink: 0 }}>mail</span>
            <div>
              <h3 style={{ margin: 0, fontSize: '0.9375rem', fontWeight: 700, color: 'var(--color-on-surface)' }}>
                You're invited to join {inviteData.workspace?.name}!
              </h3>
              <p style={{ margin: '2px 0 0', fontSize: '0.8125rem', color: 'var(--color-on-surface-variant)' }}>
                Joining as <strong>{inviteData.role || 'Member'}</strong> • Complete your account details to continue.
              </p>
            </div>
          </div>
        ) : (
          <div style={{ display: 'flex', alignItems: 'center', gap: '0', width: '100%', marginBottom: '1.5rem' }}>
            {stepLabels.map((label, i) => {
              const num = i + 1;
              const done = num < step;
              const active = num === step;
              return (
                <div key={num} style={{ display: 'flex', alignItems: 'center', flex: 1 }}>
                  <div style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', gap: '4px' }}>
                    <div style={{
                      width: '28px', height: '28px', borderRadius: '50%', display: 'flex', alignItems: 'center', justifyContent: 'center',
                      background: done ? 'var(--color-primary)' : active ? 'var(--color-primary)' : 'var(--color-surface-container-high)',
                      color: (done || active) ? 'var(--color-on-primary)' : 'var(--color-outline)',
                      fontWeight: 700, fontSize: '0.8125rem', transition: 'all 0.2s'
                    }}>
                      {done ? <span className="material-symbols-outlined" style={{ fontSize: '16px' }}>check</span> : num}
                    </div>
                    <span style={{ fontSize: '0.6875rem', fontWeight: 600, color: active ? 'var(--color-primary)' : 'var(--color-outline)', whiteSpace: 'nowrap' }}>{label}</span>
                  </div>
                  {i < stepLabels.length - 1 && (
                    <div style={{ flex: 1, height: '2px', background: num < step ? 'var(--color-primary)' : 'var(--color-surface-container-high)', margin: '0 4px', marginBottom: '18px', transition: 'background 0.3s' }}></div>
                  )}
                </div>
              );
            })}
          </div>
        )}

        {/* Global Error Banner */}
        {error && (
          <div style={{
            padding: '10px 14px',
            marginBottom: '1rem',
            borderRadius: '0.375rem',
            background: '#FEE2E2',
            border: '1px solid #FCA5A5',
            color: '#B91C1C',
            fontSize: '0.8125rem',
            display: 'flex',
            alignItems: 'center',
            gap: '8px'
          }}>
            <span className="material-symbols-outlined" style={{ fontSize: '18px', flexShrink: 0 }}>error</span>
            <span>{error}</span>
          </div>
        )}

        {/* Step 1 – Workspace Info */}
        {step === 1 && (
          <div className="login-card">
            <h2 style={{ fontSize: '1rem', fontWeight: 600, margin: '0 0 4px', color: 'var(--color-on-surface)' }}>Set up your workspace</h2>
            <p style={{ fontSize: '0.8125rem', color: 'var(--color-on-surface-variant)', margin: '0 0 1rem' }}>Give your team a home. Choose a memorable name.</p>
            <form onSubmit={handleNext}>
              <div className="form-group">
                <label htmlFor="reg-workspace-name" className="form-label">Workspace Name</label>
                <div className="input-wrap">
                  <input id="reg-workspace-name" className="form-input" name="workspaceName" type="text" placeholder="Acme Corp" value={form.workspaceName} onChange={handleChange} required />
                  <span className="material-symbols-outlined input-icon">domain</span>
                </div>
              </div>
              <div className="form-group">
                <label htmlFor="reg-workspace-url" className="form-label">Workspace URL</label>
                <div style={{ display: 'flex', alignItems: 'center', gap: '0' }}>
                  <div style={{ padding: '8px 10px', background: 'var(--color-surface-container-low)', border: '1px solid var(--color-surface-container-high)', borderRight: 'none', borderRadius: '0.25rem 0 0 0.25rem', fontSize: '0.8125rem', color: 'var(--color-outline)', whiteSpace: 'nowrap' }}>talksy.com/</div>
                  <input id="reg-workspace-url" className="form-input" name="workspaceUrl" type="text" placeholder="acme-corp" value={form.workspaceUrl} onChange={handleChange} required style={{ borderRadius: '0 0.25rem 0.25rem 0' }} />
                </div>
              </div>
              <div className="form-group">
                <label htmlFor="reg-industry" className="form-label">Industry</label>
                <select id="reg-industry" className="select-input form-input" style={{ paddingRight: '12px' }}>
                  <option>Engineering / Software</option>
                  <option>Design</option>
                  <option>Marketing</option>
                  <option>Finance</option>
                  <option>Healthcare</option>
                  <option>Education</option>
                  <option>Other</option>
                </select>
              </div>
              <button type="submit" className="submit-btn">
                Continue <span className="material-symbols-outlined" style={{ fontSize: '18px' }}>arrow_forward</span>
              </button>
            </form>
          </div>
        )}

        {/* Step 2 – Plan Selection */}
        {step === 2 && (
          <div>
            <div style={{ textAlign: 'center', marginBottom: '1.5rem' }}>
              <h2 style={{ fontSize: '1.25rem', fontWeight: 700, margin: '0 0 4px' }}>Choose the right plan for your team</h2>
              <p style={{ fontSize: '0.875rem', color: 'var(--color-on-surface-variant)', margin: 0 }}>All plans include real-time chat, AI summarization, and task tracking.</p>
            </div>
            <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(240px, 1fr))', gap: '1rem', marginBottom: '1.5rem' }}>
              {plans.map((p) => {
                const isSelected = selectedPlan === p.id;
                return (
                  <div
                    key={p.id}
                    onClick={() => setSelectedPlan(p.id)}
                    style={{
                      background: 'var(--color-surface-container-lowest)',
                      border: isSelected ? '2px solid var(--color-primary)' : '1px solid #E2E8F0',
                      borderRadius: '0.75rem',
                      padding: '1.25rem',
                      cursor: 'pointer',
                      position: 'relative',
                      display: 'flex',
                      flexDirection: 'column',
                      justifyContent: 'space-between',
                      transition: 'all 0.15s',
                      boxShadow: isSelected ? '0 4px 12px rgba(37,99,235,0.12)' : 'none',
                    }}
                  >
                    {p.highlight && (
                      <span style={{ position: 'absolute', top: '-10px', right: '1rem', background: 'var(--color-primary)', color: 'white', fontSize: '0.6875rem', fontWeight: 700, padding: '2px 8px', borderRadius: '99px' }}>
                        POPULAR
                      </span>
                    )}
                    <div>
                      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '8px' }}>
                        <span style={{ fontWeight: 700, fontSize: '1rem' }}>{p.name}</span>
                        <div style={{ width: '18px', height: '18px', borderRadius: '50%', border: isSelected ? '5px solid var(--color-primary)' : '2px solid var(--color-outline)', background: 'white', transition: 'all 0.15s' }}></div>
                      </div>
                      <div style={{ display: 'flex', alignItems: 'baseline', gap: '4px', marginBottom: '1rem' }}>
                        <span style={{ fontSize: '1.75rem', fontWeight: 800 }}>{p.price}</span>
                        <span style={{ fontSize: '0.75rem', color: 'var(--color-on-surface-variant)' }}>/{p.period}</span>
                      </div>
                      <ul style={{ listStyle: 'none', padding: 0, margin: 0, display: 'flex', flexDirection: 'column', gap: '6px' }}>
                        {p.features.map((f) => (
                          <li key={f} style={{ display: 'flex', alignItems: 'center', gap: '6px', fontSize: '0.8125rem', color: 'var(--color-on-surface)' }}>
                            <span className="material-symbols-outlined" style={{ fontSize: '16px', color: 'var(--color-primary)' }}>check_circle</span>
                            {f}
                          </li>
                        ))}
                      </ul>
                    </div>
                  </div>
                );
              })}
            </div>
            <div style={{ display: 'flex', gap: '8px' }}>
              <button type="button" className="btn btn-secondary" onClick={() => setStep(1)} style={{ flex: '0 0 auto' }}>← Back</button>
              <button type="button" className="submit-btn" onClick={() => setStep(3)} style={{ flex: 1, marginTop: 0 }}>
                Continue with {plans.find(p => p.id === selectedPlan)?.name} Plan →
              </button>
            </div>
          </div>
        )}

        {/* Step 3 – Your Account */}
        {step === 3 && (
          <div className="login-card">
            <h2 style={{ fontSize: '1rem', fontWeight: 600, margin: '0 0 4px', color: 'var(--color-on-surface)' }}>
              {inviteData ? 'Complete your account' : 'Create your account'}
            </h2>
            <p style={{ fontSize: '0.8125rem', color: 'var(--color-on-surface-variant)', margin: '0 0 1rem' }}>
              {inviteData ? `You are joining ${inviteData.workspace?.name || 'the workspace'} as ${inviteData.role || 'Member'}.` : 'You will be the admin of your workspace.'}
            </p>
            <form onSubmit={handleNext}>
              <div className="form-group">
                <label htmlFor="reg-full-name" className="form-label">Full Name</label>
                <div className="input-wrap">
                  <input id="reg-full-name" className="form-input" name="fullName" type="text" placeholder="Alex Chen" value={form.fullName} onChange={handleChange} disabled={loading} required />
                  <span className="material-symbols-outlined input-icon">person</span>
                </div>
              </div>
              <div className="form-group">
                <label htmlFor="reg-email" className="form-label">Work Email</label>
                <div className="input-wrap">
                  <input id="reg-email" className="form-input" name="email" type="email" placeholder="alex@acme-corp.com" value={form.email} onChange={handleChange} disabled={loading || Boolean(inviteData?.invitedEmail)} required />
                  <span className="material-symbols-outlined input-icon">mail</span>
                </div>
              </div>
              <div className="form-group">
                <label htmlFor="reg-password" className="form-label">Password</label>
                <div className="input-wrap">
                  <input id="reg-password" className="form-input" name="password" type="password" placeholder="Min. 12 characters" value={form.password} onChange={handleChange} disabled={loading} required />
                  <span className="material-symbols-outlined input-icon">lock</span>
                </div>
                {form.password.length > 0 && (
                  <div style={{ display: 'flex', gap: '4px', marginTop: '6px' }}>
                    {[1, 2, 3, 4].map(n => (
                      <div key={n} style={{ flex: 1, height: '3px', borderRadius: '2px', background: form.password.length >= n * 3 ? 'var(--color-primary)' : 'var(--color-surface-container-high)', transition: 'background 0.2s' }}></div>
                    ))}
                  </div>
                )}
              </div>
              <label className="checkbox-row" style={{ marginBottom: '12px' }}>
                <input type="checkbox" checked={agreed} onChange={(e) => setAgreed(e.target.checked)} disabled={loading} required />
                <span style={{ fontSize: '0.8125rem', color: 'var(--color-on-surface-variant)' }}>
                  I agree to the <a href="#" style={{ color: 'var(--color-primary)', textDecoration: 'none' }}>Terms of Service</a> and <a href="#" style={{ color: 'var(--color-primary)', textDecoration: 'none' }}>Privacy Policy</a>
                </span>
              </label>
              <div style={{ display: 'flex', gap: '8px' }}>
                {!inviteData && (
                  <button type="button" className="btn btn-secondary" onClick={() => setStep(2)} disabled={loading} style={{ flex: '0 0 auto' }}>← Back</button>
                )}
                <button type="submit" className="submit-btn" disabled={loading} style={{ flex: 1, marginTop: 0 }}>
                  {loading
                    ? (<><span className="material-symbols-outlined spin" style={{ fontSize: '18px' }}>progress_activity</span>{inviteData ? 'Joining workspace...' : 'Creating workspace...'}</>)
                    : (<>{inviteData ? 'Join Workspace' : 'Create Workspace'} <span className="material-symbols-outlined" style={{ fontSize: '18px' }}>rocket_launch</span></>)
                  }
                </button>
              </div>
            </form>
          </div>
        )}

        <p style={{ marginTop: '1rem', fontSize: '0.8125rem', color: 'var(--color-on-surface-variant)', textAlign: 'center' }}>
          Already have a workspace? <Link to="/login" style={{ color: 'var(--color-primary)', fontWeight: 600, textDecoration: 'none' }}>Sign in</Link>
        </p>
      </div>
    </div>
  );
}
