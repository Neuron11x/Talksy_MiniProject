import { useState } from 'react';

const STATUS_LABELS = {
  awaiting: 'Awaiting your decision',
  approved: 'Approved & created (preview)',
  editing: 'Editing details (preview)',
  dismissed: 'Dismissed (preview)',
};

export default function SecuritySection() {
  const [queueState, setQueueState] = useState('awaiting');

  return (
    <section id="security" className="lp-section lp-band-alt lp-section-pad">
      <div className="lp-container">
        <div className="lp-split-12">
          <div style={{ display: 'flex', flexDirection: 'column', gap: '16px' }}>
            <span className="lp-kicker">Privacy &amp; Control</span>
            <h2 className="lp-h2" style={{ marginTop: 0 }}>
              Your conversations. Your decisions. Your control.
            </h2>
            <p className="lp-lead">
              Talksy never makes silent changes to your workspace. Talksy proposes actionable items,
              and you decide whether to approve, edit, or dismiss them before any permanent task or
              meeting is created.
            </p>

            <div className="lp-security-pills">
              <span className="lp-security-pill">
                <span className="material-symbols-outlined" style={{ fontSize: '16px', color: 'var(--lp-accent)' }} aria-hidden="true">
                  verified_user
                </span>
                Human approval required
              </span>
              <span className="lp-security-pill">
                <span className="material-symbols-outlined" style={{ fontSize: '16px', color: 'var(--lp-accent)' }} aria-hidden="true">
                  cookie
                </span>
                HttpOnly refresh-token rotation
              </span>
              <span className="lp-security-pill">
                <span className="material-symbols-outlined" style={{ fontSize: '16px', color: 'var(--lp-accent)' }} aria-hidden="true">
                  shield_lock
                </span>
                CSRF &amp; workspace role controls
              </span>
            </div>
          </div>

          <div className="lp-card" style={{ boxShadow: 'var(--lp-shadow-md)', gap: '16px' }}>
            <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: '12px', flexWrap: 'wrap' }}>
              <span className="lp-kicker">Approval Queue</span>
              <span
                className="lp-mono"
                style={{
                  color:
                    queueState === 'approved'
                      ? 'var(--lp-success)'
                      : queueState === 'dismissed'
                      ? 'var(--lp-text-muted)'
                      : 'var(--lp-secondary-accent)',
                }}
              >
                {STATUS_LABELS[queueState]}
              </span>
            </div>

            <div>
              <h3 className="lp-h3">Create Task: Complete homepage frontend</h3>
              <p className="lp-body" style={{ marginTop: '4px', fontSize: '0.8125rem' }}>
                Detected from #product-launch · Assigned to Alex · Due Thursday
              </p>
            </div>

            <div style={{ display: 'flex', flexWrap: 'wrap', alignItems: 'center', gap: '10px', paddingTop: '4px' }}>
              <button
                type="button"
                className="lp-btn lp-btn-sm lp-btn-primary"
                onClick={() => setQueueState('approved')}
              >
                Approve
              </button>
              <button
                type="button"
                className="lp-btn lp-btn-sm lp-btn-secondary"
                onClick={() => setQueueState('editing')}
              >
                Edit
              </button>
              <button
                type="button"
                className="lp-btn lp-btn-sm lp-chip-btn--ghost"
                style={{ height: '34px', padding: '0 14px', fontSize: '0.8125rem' }}
                onClick={() => setQueueState('dismissed')}
              >
                Dismiss
              </button>
            </div>
          </div>
        </div>
      </div>
    </section>
  );
}
