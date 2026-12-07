import { useState } from 'react';
import { Link } from 'react-router-dom';
import TalksyLogo from '../TalksyLogo';

const LEGAL_COPY = {
  terms: {
    title: 'Terms of Use Overview',
    body: 'Talksy workspaces operate under your organization\'s workspace ownership and membership permissions. Action items, tasks, and meeting suggestions remain proposals until reviewed and approved by a workspace member.',
  },
  privacy: {
    title: 'Privacy & Data Handling Overview',
    body: 'Talksy authenticates sessions using short-lived in-memory access tokens, HttpOnly refresh-token cookies, and CSRF protection. Conversation intelligence proposals require explicit user confirmation before persisting tasks or calendar events.',
  },
};

export default function LandingFooter({ onNavigateSection }) {
  const [legalTopic, setLegalTopic] = useState(null);

  return (
    <footer className="lp-footer">
      <div className="lp-container lp-footer-inner">
        <div style={{ display: 'flex', alignItems: 'center', gap: '12px', flexWrap: 'wrap' }}>
          <button
            type="button"
            className="lp-logo-btn"
            onClick={() => onNavigateSection('top')}
            aria-label="Back to top of Talksy"
          >
            <TalksyLogo size={28} textSize="1.0625rem" />
          </button>
          <span style={{ fontSize: '0.8125rem', color: 'var(--lp-text-secondary)' }}>
            © 2026 Talksy.
          </span>
        </div>

        <div className="lp-footer-links">
          <button type="button" className="lp-footer-link" onClick={() => onNavigateSection('showcase')}>
            Product
          </button>
          <button type="button" className="lp-footer-link" onClick={() => onNavigateSection('features')}>
            Features
          </button>
          <button type="button" className="lp-footer-link" onClick={() => onNavigateSection('how-it-works')}>
            How It Works
          </button>
          <button type="button" className="lp-footer-link" onClick={() => onNavigateSection('security')}>
            Security
          </button>
          <button type="button" className="lp-footer-link" onClick={() => onNavigateSection('enterprise')}>
            Enterprise
          </button>
          <button type="button" className="lp-footer-link" onClick={() => onNavigateSection('pricing')}>
            Pricing
          </button>
          <Link to="/login" className="lp-footer-link">
            Sign In
          </Link>
          <Link to="/register" className="lp-footer-link">
            Get Started Free
          </Link>
          <button type="button" className="lp-footer-link" onClick={() => setLegalTopic('terms')}>
            Terms
          </button>
          <button type="button" className="lp-footer-link" onClick={() => setLegalTopic('privacy')}>
            Privacy Policy
          </button>
        </div>
      </div>

      {legalTopic && (
        <div
          className="modal-backdrop"
          role="dialog"
          aria-modal="true"
          aria-labelledby="lp-legal-title"
          onClick={() => setLegalTopic(null)}
        >
          <div className="modal" onClick={(e) => e.stopPropagation()} style={{ background: 'var(--lp-surface)', border: '1px solid var(--lp-border)' }}>
            <div className="modal-header">
              <h3 id="lp-legal-title" className="modal-title" style={{ color: 'var(--lp-text)' }}>
                {LEGAL_COPY[legalTopic].title}
              </h3>
              <button
                type="button"
                className="icon-btn"
                onClick={() => setLegalTopic(null)}
                aria-label="Close dialog"
              >
                <span className="material-symbols-outlined" style={{ fontSize: '20px' }}>close</span>
              </button>
            </div>
            <p className="lp-body">{LEGAL_COPY[legalTopic].body}</p>
            <div style={{ marginTop: '16px', display: 'flex', justifyContent: 'flex-end' }}>
              <button type="button" className="lp-btn lp-btn-sm lp-btn-primary" onClick={() => setLegalTopic(null)}>
                Close
              </button>
            </div>
          </div>
        </div>
      )}
    </footer>
  );
}
