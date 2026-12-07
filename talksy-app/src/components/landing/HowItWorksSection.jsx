export default function HowItWorksSection() {
  return (
    <section id="how-it-works" className="lp-section lp-section-pad">
      <div className="lp-container">
        <div className="lp-section-head">
          <span className="lp-kicker">How Talksy Works</span>
          <h2 className="lp-h2">From natural conversation to structured execution.</h2>
        </div>

        <div className="lp-grid-3">
          <article className="lp-card">
            <div>
              <span className="lp-mono" style={{ color: 'var(--lp-accent)' }}>
                STEP 01
              </span>
              <h3 className="lp-h3-lg">Talk naturally.</h3>
              <p className="lp-body" style={{ marginTop: '8px' }}>
                Message your team just like you always do. No special slash commands or rigid formatting required.
              </p>
            </div>
            <div className="lp-card-inset">
              <p style={{ color: 'var(--lp-text)' }}>
                <strong style={{ color: 'var(--lp-accent)' }}>Alex:</strong> I&apos;ll finish the homepage frontend by Thursday.
              </p>
            </div>
          </article>

          <article className="lp-card">
            <div>
              <span className="lp-mono" style={{ color: 'var(--lp-accent)' }}>
                STEP 02
              </span>
              <h3 className="lp-h3-lg">Talksy understands.</h3>
              <p className="lp-body" style={{ marginTop: '8px' }}>
                Talksy reads context, identifies commitments, detects meeting proposals, and summarizes key decisions.
              </p>
            </div>
            <div className="lp-card-inset-accent">
              <span className="lp-kicker" style={{ color: 'rgba(255,255,255,0.88)' }}>
                Talksy Core
              </span>
              <span style={{ fontSize: '0.8125rem' }}>Detected 1 Task · 1 Meeting · 1 Decision</span>
            </div>
          </article>

          <article className="lp-card">
            <div>
              <span className="lp-mono" style={{ color: 'var(--lp-accent)' }}>
                STEP 03
              </span>
              <h3 className="lp-h3-lg">Review and take action.</h3>
              <p className="lp-body" style={{ marginTop: '8px' }}>
                Approve, edit, or dismiss proposals in one click. Nothing is finalized without your confirmation.
              </p>
            </div>
            <div
              className="lp-card-inset"
              style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: '10px' }}
            >
              <strong style={{ color: 'var(--lp-text)', fontSize: '0.8125rem' }}>Complete homepage</strong>
              <span className="lp-chip-btn lp-chip-btn--primary" style={{ cursor: 'default' }}>
                Approve
              </span>
            </div>
          </article>
        </div>
      </div>
    </section>
  );
}
