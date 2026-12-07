const FEATURES = [
  {
    icon: 'forum',
    title: 'Intelligent messaging',
    desc: 'Clean, keyboard-driven threads with inline context so every conversation stays focused.',
  },
  {
    icon: 'task_alt',
    title: 'Smart task extraction',
    desc: 'Automatically spots owners and deadlines from natural sentences and queues them for approval.',
  },
  {
    icon: 'calendar_month',
    title: 'Meeting detection and scheduling',
    desc: 'Turns "Sunday at 11 works" into a ready-to-send meeting invite with participants pre-filled.',
  },
  {
    icon: 'notifications_active',
    title: 'Automatic reminders',
    desc: 'Gentle, timely nudges before deadlines so commitments don\'t slip through the cracks.',
  },
  {
    icon: 'summarize',
    title: 'Conversation summaries',
    desc: 'Catch up on long threads in seconds with structured key points, action items, and agreed decisions.',
  },
  {
    icon: 'insights',
    title: 'Actionable insights',
    desc: 'Track team follow-through, open commitments, and decision velocity across channels.',
    sparkline: true,
  },
];

export default function FeaturesSection() {
  return (
    <section id="features" className="lp-section lp-band-alt lp-section-pad">
      <div className="lp-container">
        <div className="lp-section-head">
          <span className="lp-kicker">Features</span>
          <h2 className="lp-h2">Built for clarity, speed, and follow-through.</h2>
        </div>

        <div className="lp-features-grid">
          {FEATURES.map((feat) => (
            <article key={feat.title} className="lp-card" style={{ justifyContent: 'flex-start', gap: '14px' }}>
              <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
                <span
                  className="material-symbols-outlined"
                  style={{ fontSize: '24px', color: 'var(--lp-accent)' }}
                  aria-hidden="true"
                >
                  {feat.icon}
                </span>
                {feat.sparkline && (
                  <svg
                    width="80"
                    height="24"
                    viewBox="0 0 80 24"
                    fill="none"
                    stroke="var(--lp-accent)"
                    strokeWidth="2"
                    aria-hidden="true"
                  >
                    <polyline points="2,20 18,14 34,17 50,8 66,10 78,3" strokeLinecap="round" strokeLinejoin="round" />
                  </svg>
                )}
              </div>
              <h3 className="lp-h3">{feat.title}</h3>
              <p className="lp-body">{feat.desc}</p>
            </article>
          ))}
        </div>
      </div>
    </section>
  );
}
