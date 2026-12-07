import { useState } from 'react';
import { Link } from 'react-router-dom';
import TalksyLogo from '../TalksyLogo';
import ThemeToggle from './ThemeToggle';

const NAV_ITEMS = [
  { id: 'features', label: 'Features' },
  { id: 'how-it-works', label: 'How It Works' },
  { id: 'security', label: 'Security' },
  { id: 'enterprise', label: 'Enterprise' },
  { id: 'pricing', label: 'Pricing' },
];

export default function LandingNavbar({ onNavigateSection }) {
  const [mobileOpen, setMobileOpen] = useState(false);

  const handleSectionClick = (sectionId) => {
    setMobileOpen(false);
    onNavigateSection(sectionId);
  };

  return (
    <header className="lp-header">
      <div className="lp-container lp-nav-inner">
        <button
          type="button"
          className="lp-logo-btn"
          onClick={() => handleSectionClick('top')}
          aria-label="Talksy home"
        >
          <TalksyLogo size={34} textSize="1.25rem" />
        </button>

        <nav className="lp-nav-links" aria-label="Primary navigation">
          {NAV_ITEMS.map((item) => (
            <button
              key={item.id}
              type="button"
              className="lp-nav-link"
              onClick={() => handleSectionClick(item.id)}
            >
              {item.label}
            </button>
          ))}
        </nav>

        <div className="lp-nav-actions">
          <ThemeToggle />
          <Link to="/login" className="lp-signin-link">
            Sign In
          </Link>
          <Link to="/register" className="lp-btn lp-btn-sm lp-btn-primary">
            Get Started Free
          </Link>
          <button
            type="button"
            className="lp-mobile-toggle"
            onClick={() => setMobileOpen((prev) => !prev)}
            aria-expanded={mobileOpen}
            aria-controls="landing-mobile-menu"
            aria-label={mobileOpen ? 'Close navigation menu' : 'Open navigation menu'}
          >
            <span className="material-symbols-outlined" style={{ fontSize: '20px' }} aria-hidden="true">
              {mobileOpen ? 'close' : 'menu'}
            </span>
          </button>
        </div>
      </div>

      {mobileOpen && (
        <nav id="landing-mobile-menu" className="lp-mobile-menu" aria-label="Mobile navigation">
          {NAV_ITEMS.map((item) => (
            <button
              key={item.id}
              type="button"
              className="lp-mobile-link"
              onClick={() => handleSectionClick(item.id)}
            >
              <span>{item.label}</span>
              <span className="material-symbols-outlined" style={{ fontSize: '18px', color: 'var(--lp-text-muted)' }} aria-hidden="true">
                arrow_forward
              </span>
            </button>
          ))}
          <div className="lp-mobile-cta-row">
            <Link
              to="/login"
              className="lp-btn lp-btn-sm lp-btn-secondary"
              onClick={() => setMobileOpen(false)}
            >
              Sign In
            </Link>
            <Link
              to="/register"
              className="lp-btn lp-btn-sm lp-btn-primary"
              onClick={() => setMobileOpen(false)}
            >
              Get Started Free
            </Link>
          </div>
        </nav>
      )}
    </header>
  );
}
