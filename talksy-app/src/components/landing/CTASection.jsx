import { Link } from 'react-router-dom';

export default function CTASection() {
  return (
    <section id="get-started" className="lp-section lp-section-pad">
      <div className="lp-container">
        <div className="lp-cta-wrap">
          <h2 className="lp-h2" style={{ marginTop: 0, fontSize: 'clamp(1.65rem, 3vw, 2.25rem)' }}>
            Make every conversation count.
          </h2>
          <p className="lp-lead">
            Bring your team&apos;s conversations and productivity together with Talksy.
          </p>
          <div style={{ display: 'flex', flexWrap: 'wrap', justifyContent: 'center', gap: '12px' }}>
            <Link to="/register" className="lp-btn lp-btn-lg lp-btn-primary">
              Get Started Free
            </Link>
            <Link to="/login" className="lp-btn lp-btn-lg lp-btn-secondary">
              Sign In
            </Link>
          </div>
        </div>
      </div>
    </section>
  );
}
