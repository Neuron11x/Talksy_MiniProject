import { useCallback, useEffect } from 'react';
import '../components/landing/landing.css';
import LandingNavbar from '../components/landing/LandingNavbar';
import LandingHero from '../components/landing/LandingHero';
import ProblemSection from '../components/landing/ProblemSection';
import HowItWorksSection from '../components/landing/HowItWorksSection';
import FeaturesSection from '../components/landing/FeaturesSection';
import ProductShowcaseSection from '../components/landing/ProductShowcaseSection';
import SecuritySection from '../components/landing/SecuritySection';
import EnterpriseSection from '../components/landing/EnterpriseSection';
import CTASection from '../components/landing/CTASection';
import LandingFooter from '../components/landing/LandingFooter';

export default function LandingPage() {
  useEffect(() => {
    document.title = 'Talksy – Turn Conversations Into Work That Moves Forward';
  }, []);

  const handleNavigateSection = useCallback((sectionId) => {
    const prefersReduced =
      typeof window !== 'undefined' &&
      window.matchMedia &&
      window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    const behavior = prefersReduced ? 'auto' : 'smooth';

    if (sectionId === 'top') {
      window.scrollTo({ top: 0, behavior });
      return;
    }

    const target = document.getElementById(sectionId);
    if (target) {
      target.scrollIntoView({ behavior, block: 'start' });
    }
  }, []);

  return (
    <div className="landing-root">
      <LandingNavbar onNavigateSection={handleNavigateSection} />

      <main className="lp-main">
        <LandingHero onSeeHowItWorks={() => handleNavigateSection('how-it-works')} />
        <ProblemSection />
        <HowItWorksSection />
        <FeaturesSection />
        <ProductShowcaseSection />
        <SecuritySection />
        <EnterpriseSection />
        <CTASection />
      </main>

      <LandingFooter onNavigateSection={handleNavigateSection} />
    </div>
  );
}
