import { forwardRef } from 'react';

const SummaryOutputCard = forwardRef(function SummaryOutputCard(_, ref) {
  return (
    <div ref={ref} className="lp-output-card">
      <div>
        <span className="lp-kicker">CONVERSATION SUMMARY</span>
        <h3 className="lp-output-title">Homepage redesign.</h3>
        <ul className="lp-summary-list">
          <li>Frontend progress led by Alex.</li>
          <li>API integration check noted.</li>
          <li>Important decisions &amp; pending actions.</li>
        </ul>
      </div>
      <div className="lp-summary-footer">Decisions: Team agreed to review Sunday.</div>
    </div>
  );
});

export default SummaryOutputCard;
