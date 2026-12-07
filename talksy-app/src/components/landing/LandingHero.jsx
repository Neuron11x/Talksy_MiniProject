import { Link } from 'react-router-dom';
import HeroAnimation from './HeroAnimation';

export default function LandingHero({ onSeeHowItWorks }) {
  return (
    <section id="top" className="lp-section lp-hero">
      <div className="lp-container">
        <div className="lp-hero-grid">
          <div className="lp-hero-copy">
            <span className="lp-kicker lp-kicker-pill">Conversation Intelligence</span>
            <h1 className="lp-h1">Turn conversations into work that moves forward.</h1>
            <p className="lp-lead">
              Your conversations are full of ideas, decisions and commitments. Talksy helps turn
              them into tasks, meeting suggestions and meaningful insights — so nothing important
              gets lost.
            </p>
            <div className="lp-hero-ctas">
              <Link to="/register" className="lp-btn lp-btn-md lp-btn-primary">
                Get Started Free
              </Link>
              <button
                type="button"
                className="lp-btn lp-btn-md lp-btn-secondary"
                onClick={onSeeHowItWorks}
              >
                <span className="material-symbols-outlined" style={{ fontSize: '18px' }} aria-hidden="true">
                  play_circle
                </span>
                <span>See How It Works</span>
              </button>
            </div>
          </div>

          <HeroAnimation />
        </div>
      </div>
    </section>
  );
}
