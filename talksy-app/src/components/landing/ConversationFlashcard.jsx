import { forwardRef } from 'react';

const ConversationFlashcard = forwardRef(function ConversationFlashcard(_, ref) {
  return (
    <div ref={ref} className="lp-flashcard" aria-hidden="true">
      <div className="lp-flashcard-head">
        <span className="lp-kicker">Conversation Flashcard</span>
        <span className="lp-mono" style={{ color: 'var(--lp-text-muted)' }}>
          4 msgs
        </span>
      </div>
      <div className="lp-flashcard-lines">
        <p>
          <strong style={{ color: 'var(--lp-accent)' }}>Sarah:</strong> Can we finish the homepage this week?
        </p>
        <p>
          <strong style={{ color: 'var(--lp-accent)' }}>Alex:</strong> I&apos;ll handle the frontend.
        </p>
        <p>
          <strong style={{ color: 'var(--lp-secondary-accent)' }}>Rahul:</strong> Let&apos;s review progress on Sunday.
        </p>
        <p>
          <strong style={{ color: 'var(--lp-accent)' }}>Alice:</strong> Sunday at 11 works for me.
        </p>
      </div>
    </div>
  );
});

export default ConversationFlashcard;
