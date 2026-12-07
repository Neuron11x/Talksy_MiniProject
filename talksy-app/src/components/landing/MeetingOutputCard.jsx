import { forwardRef, useState } from 'react';

const STATUS_TEXT = {
  pending: 'Awaiting approval.',
  approved: 'Scheduled preview.',
  editing: 'Editing preview.',
  dismissed: 'Dismissed preview.',
};

const MeetingOutputCard = forwardRef(function MeetingOutputCard(_, ref) {
  const [demoState, setDemoState] = useState('pending');

  return (
    <div ref={ref} className="lp-output-card">
      <div>
        <span className="lp-kicker">MEETING DETECTED</span>
        <h3 className="lp-output-title">Project Review.</h3>
        <p className="lp-output-meta">
          Sunday · 11:00 AM.
          <br />
          Participants: Alice, Alex.
        </p>
      </div>
      <div style={{ display: 'flex', flexDirection: 'column', gap: '8px' }}>
        <span
          className="lp-output-status"
          style={{
            color:
              demoState === 'approved'
                ? 'var(--lp-success)'
                : demoState === 'dismissed'
                ? 'var(--lp-text-muted)'
                : undefined,
          }}
        >
          {STATUS_TEXT[demoState]}
        </span>
        <div className="lp-output-actions">
          <button
            type="button"
            className="lp-chip-btn lp-chip-btn--primary"
            onClick={() => setDemoState((s) => (s === 'approved' ? 'pending' : 'approved'))}
          >
            {demoState === 'approved' ? 'Approved' : 'Approve'}
          </button>
          <button
            type="button"
            className="lp-chip-btn lp-chip-btn--secondary"
            onClick={() => setDemoState((s) => (s === 'editing' ? 'pending' : 'editing'))}
          >
            Edit
          </button>
          <button
            type="button"
            className="lp-chip-btn lp-chip-btn--ghost"
            onClick={() => setDemoState((s) => (s === 'dismissed' ? 'pending' : 'dismissed'))}
          >
            Dismiss
          </button>
        </div>
      </div>
    </div>
  );
});

export default MeetingOutputCard;
