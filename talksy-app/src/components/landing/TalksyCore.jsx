import { forwardRef } from 'react';
import TalksyLogo from '../TalksyLogo';

const CORE_STEPS = [
  'Reading conversation',
  'Understanding context',
  'Identifying commitments',
  'Organising information',
];

const TalksyCore = forwardRef(function TalksyCore({ stateRef, stepRefs }, ref) {
  return (
    <div ref={ref} className="lp-core">
      <div className="lp-core-top">
        <TalksyLogo size={24} textSize="0.95rem" variant="on-accent" />
        <span className="lp-core-badge">ACTIVE</span>
      </div>
      <p ref={stateRef} className="lp-core-state">
        3 actionable outcomes ready.
      </p>
      <div className="lp-core-steps">
        {CORE_STEPS.map((stepLabel, idx) => (
          <div
            key={stepLabel}
            ref={(el) => {
              if (stepRefs?.current) {
                stepRefs.current[idx] = el;
              }
            }}
            className="lp-core-step"
          >
            <span className="material-symbols-outlined" style={{ fontSize: '14px' }} aria-hidden="true">
              check_circle
            </span>
            <span>{stepLabel}</span>
          </div>
        ))}
      </div>
    </div>
  );
});

export default TalksyCore;
