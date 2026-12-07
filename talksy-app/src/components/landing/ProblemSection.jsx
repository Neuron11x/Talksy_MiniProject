const PROBLEMS = [
  {
    icon: 'chat_bubble_outline',
    title: 'Tasks disappearing in long chat threads',
    desc: 'Commitments made in passing get buried under 40 new messages before anyone writes them down.',
    preview: (
      <>
        <p>
          <strong style={{ color: 'var(--lp-text)' }}>Alex:</strong> I&apos;ll update the billing copy tonight.
        </p>
        <p style={{ opacity: 0.55 }}>... 38 messages later ...</p>
        <p>
          <strong style={{ color: 'var(--lp-text)' }}>Sarah:</strong> Did anyone update the billing copy?
        </p>
      </>
    ),
  },
  {
    icon: 'event_busy',
    title: 'Meeting decisions getting forgotten',
    desc: 'Teams agree on a time in chat, but nobody sends the calendar invite or tracks the agenda.',
    preview: (
      <>
        <p>
          <strong style={{ color: 'var(--lp-text)' }}>Alice:</strong> Let&apos;s sync Sunday at 11 AM.
        </p>
        <p>
          <strong style={{ color: 'var(--lp-text)' }}>Rahul:</strong> Sounds good, see you then.
        </p>
        <p className="lp-mono" style={{ color: 'var(--lp-error)', marginTop: '4px' }}>
          No calendar event created.
        </p>
      </>
    ),
  },
  {
    icon: 'search_off',
    title: 'Important information hard to find',
    desc: 'Key decisions are scattered across direct messages, channels, and replies with no structured summary.',
    preview: (
      <p className="lp-mono">
        Search: &quot;API deadline&quot; → 142 unorganized results across 6 channels
      </p>
    ),
  },
  {
    icon: 'autorenew',
    title: 'Teams repeatedly asking for updates',
    desc: 'Without clear ownership and visibility, managers and teammates interrupt flow just to ask "what\'s the status?"',
    preview: (
      <p>
        <strong style={{ color: 'var(--lp-text)' }}>Neha:</strong> Hey, any update on the frontend? Who&apos;s owning it?
      </p>
    ),
  },
];

export default function ProblemSection() {
  return (
    <section className="lp-section lp-band-alt lp-section-pad">
      <div className="lp-container">
        <div className="lp-section-head">
          <span className="lp-kicker">The Problem</span>
          <h2 className="lp-h2">Important things shouldn&apos;t get lost in conversations.</h2>
        </div>

        <div className="lp-grid-2">
          {PROBLEMS.map((item) => (
            <article key={item.title} className="lp-card">
              <div>
                <div style={{ display: 'flex', alignItems: 'center', gap: '8px', marginBottom: '8px' }}>
                  <span
                    className="material-symbols-outlined"
                    style={{ fontSize: '20px', color: 'var(--lp-accent)' }}
                    aria-hidden="true"
                  >
                    {item.icon}
                  </span>
                  <h3 className="lp-h3">{item.title}</h3>
                </div>
                <p className="lp-body">{item.desc}</p>
              </div>
              <div className="lp-card-inset">{item.preview}</div>
            </article>
          ))}
        </div>
      </div>
    </section>
  );
}
