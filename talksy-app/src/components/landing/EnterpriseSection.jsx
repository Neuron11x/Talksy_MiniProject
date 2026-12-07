import { Link } from 'react-router-dom';

const ENTERPRISE_PILLARS = [
  {
    icon: 'admin_panel_settings',
    title: 'Workspace role governance',
    desc: 'Separate OWNER, ADMIN, and MEMBER permissions so workspace administration and member controls stay protected.',
  },
  {
    icon: 'group_add',
    title: 'Controlled team onboarding',
    desc: 'Create dedicated workspace slugs and invite teammates through tracked, role-scoped invitation links.',
  },
  {
    icon: 'tune',
    title: 'Configurable workspace settings',
    desc: 'Manage profile preferences, notifications, theme defaults, and channel membership in one administrative view.',
  },
];

const WORKSPACE_PLANS = [
  {
    id: 'free',
    name: 'Free',
    price: '$0',
    period: 'forever',
    features: ['Up to 10 members', '5 GB storage', '10K message history', 'Standard support'],
    cta: 'Get Started Free',
    highlight: false,
  },
  {
    id: 'pro',
    name: 'Pro',
    price: '$7',
    period: 'per user / mo',
    features: ['Unlimited members', '50 GB storage', 'Unlimited history', 'AI task extraction', 'Priority support'],
    cta: 'Get Started with Pro',
    highlight: true,
  },
  {
    id: 'enterprise',
    name: 'Enterprise',
    price: 'Custom',
    period: 'workspace setup',
    features: ['Everything in Pro', 'Dedicated workspace governance', 'Role-based access controls', 'Team onboarding workflows'],
    cta: 'Create Workspace',
    highlight: false,
  },
];

export default function EnterpriseSection() {
  return (
    <>
      <section id="enterprise" className="lp-section lp-section-pad">
        <div className="lp-container">
          <div className="lp-section-head">
            <span className="lp-kicker">Enterprise &amp; Teams</span>
            <h2 className="lp-h2">Built for structured team collaboration.</h2>
            <p className="lp-body" style={{ marginTop: '10px', fontSize: '0.9375rem' }}>
              Organize channels, direct messages, tasks, and meeting schedules inside isolated workspaces with explicit access controls.
            </p>
          </div>

          <div className="lp-grid-3">
            {ENTERPRISE_PILLARS.map((pillar) => (
              <article key={pillar.title} className="lp-card" style={{ justifyContent: 'flex-start', gap: '12px' }}>
                <span
                  className="material-symbols-outlined"
                  style={{ fontSize: '24px', color: 'var(--lp-accent)' }}
                  aria-hidden="true"
                >
                  {pillar.icon}
                </span>
                <h3 className="lp-h3">{pillar.title}</h3>
                <p className="lp-body">{pillar.desc}</p>
              </article>
            ))}
          </div>
        </div>
      </section>

      <section id="pricing" className="lp-section lp-band-alt lp-section-pad">
        <div className="lp-container">
          <div className="lp-section-head">
            <span className="lp-kicker">Pricing</span>
            <h2 className="lp-h2">Simple plans aligned with workspace setup.</h2>
            <p className="lp-body" style={{ marginTop: '10px', fontSize: '0.9375rem' }}>
              Choose your workspace tier during registration — every workspace includes real-time messaging, summaries, and task tracking.
            </p>
          </div>

          <div className="lp-grid-3">
            {WORKSPACE_PLANS.map((plan) => (
              <article
                key={plan.id}
                className={`lp-plan-card ${plan.highlight ? 'lp-plan-card--highlight' : ''}`}
              >
                {plan.highlight && <span className="lp-plan-badge">POPULAR</span>}
                <div>
                  <h3 className="lp-h3">{plan.name}</h3>
                  <div style={{ display: 'flex', alignItems: 'baseline', gap: '6px', margin: '10px 0 16px' }}>
                    <span style={{ fontSize: '1.875rem', fontWeight: 700, color: 'var(--lp-text)' }}>
                      {plan.price}
                    </span>
                    <span style={{ fontSize: '0.8125rem', color: 'var(--lp-text-muted)' }}>
                      /{plan.period}
                    </span>
                  </div>
                  <ul className="lp-plan-features">
                    {plan.features.map((feat) => (
                      <li key={feat}>
                        <span
                          className="material-symbols-outlined"
                          style={{ fontSize: '17px', color: 'var(--lp-accent)', flexShrink: 0 }}
                          aria-hidden="true"
                        >
                          check_circle
                        </span>
                        <span>{feat}</span>
                      </li>
                    ))}
                  </ul>
                </div>

                <Link
                  to="/register"
                  className={`lp-btn lp-btn-sm ${plan.highlight ? 'lp-btn-primary' : 'lp-btn-secondary'}`}
                  style={{ width: '100%', height: '38px' }}
                >
                  {plan.cta}
                </Link>
              </article>
            ))}
          </div>
        </div>
      </section>
    </>
  );
}
