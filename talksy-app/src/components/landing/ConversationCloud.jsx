import { forwardRef } from 'react';

const ConversationCloud = forwardRef(function ConversationCloud(
  { sender, text, foreground = false },
  ref
) {
  return (
    <div
      ref={ref}
      className={foreground ? 'lp-cloud-bubble lp-cloud-bubble--fg' : 'lp-cloud-bubble'}
      aria-hidden="true"
    >
      <div className="lp-cloud-sender">{sender}</div>
      <div className="lp-cloud-text">{text}</div>
    </div>
  );
});

export default ConversationCloud;
