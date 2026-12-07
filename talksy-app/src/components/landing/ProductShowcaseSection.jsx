import { useState } from 'react';

const TABS = [
  {
    id: 'dms',
    label: 'Direct messages',
    tag: 'DIRECT MESSAGES · ALEX & SARAH',
    title: 'Focused 1:1 conversations with automatic follow-up',
    desc: 'When you agree on a deliverable in a direct message, Talksy drafts the task right beside your chat so neither person forgets.',
    cardLabel: 'Proposed Task',
    cardTitle: 'Finalize homepage hero',
    cardMeta: 'Owner: Alex · Due: Thursday',
  },
  {
    id: 'channels',
    label: 'Groups & channels',
    tag: 'GROUPS & CHANNELS · #PRODUCT-LAUNCH',
    title: 'Keep cross-functional channels aligned without noise',
    desc: 'Channel threads stay clean while Talksy surfaces decisions, owners, and open questions in a dedicated sidebar.',
    cardLabel: 'Channel Summary',
    cardTitle: 'API integration & frontend sync',
    cardMeta: '3 decisions · 2 active tasks',
  },
  {
    id: 'tasks',
    label: 'Tasks',
    tag: 'TASKS · TEAM COMMITMENTS',
    title: 'Every task linked back to the exact message',
    desc: 'Never wonder why a task exists. Click any item to jump straight to the conversation where it was agreed.',
    cardLabel: 'Task Status',
    cardTitle: 'Complete homepage frontend',
    cardMeta: 'Approved · Due Thursday',
  },
  {
    id: 'meetings',
    label: 'Meetings',
    tag: 'MEETINGS · SMART SCHEDULING',
    title: 'Turn chat availability into confirmed invites',
    desc: 'Talksy detects proposed times and participants, preparing structured meeting cards for one-click approval.',
    cardLabel: 'Meeting Proposal',
    cardTitle: 'Project Review',
    cardMeta: 'Sunday · 11:00 AM · Alice, Alex',
  },
  {
    id: 'insights',
    label: 'Conversation insights',
    tag: 'CONVERSATION INSIGHTS · WORKSPACE HEALTH',
    title: 'See how decisions move from chat to completion',
    desc: 'Track follow-through rates, upcoming deadlines, and unresolved threads across your workspace.',
    cardLabel: 'Summary Overview',
    cardTitle: 'Discussion, decisions & action items',
    cardMeta: 'Structured catch-up with source links',
  },
];

export default function ProductShowcaseSection() {
  const [activeTabId, setActiveTabId] = useState('dms');
  const activeTab = TABS.find((t) => t.id === activeTabId) || TABS[0];

  return (
    <section id="showcase" className="lp-section lp-section-pad">
      <div className="lp-container">
        <div className="lp-showcase-head">
          <div>
            <span className="lp-kicker">Product Showcase</span>
            <h2 className="lp-h2">One workspace for conversations and outcomes.</h2>
          </div>

          <div className="lp-tab-list" role="tablist" aria-label="Product showcase views">
            {TABS.map((tab) => {
              const isActive = tab.id === activeTabId;
              return (
                <button
                  key={tab.id}
                  type="button"
                  role="tab"
                  aria-selected={isActive}
                  className={`lp-tab-btn ${isActive ? 'active' : ''}`}
                  onClick={() => setActiveTabId(tab.id)}
                >
                  {tab.label}
                </button>
              );
            })}
          </div>
        </div>

        <div className="lp-showcase-panel" role="tabpanel">
          <div className="lp-showcase-inner">
            <div style={{ display: 'flex', flexDirection: 'column', gap: '10px' }}>
              <span className="lp-mono" style={{ color: 'var(--lp-accent)' }}>
                {activeTab.tag}
              </span>
              <h3 className="lp-h3-lg">{activeTab.title}</h3>
              <p className="lp-body">{activeTab.desc}</p>
            </div>

            <div className="lp-card-inset" style={{ padding: '16px', display: 'flex', flexDirection: 'column', gap: '8px' }}>
              <span className="lp-kicker">{activeTab.cardLabel}</span>
              <strong style={{ color: 'var(--lp-text)', fontSize: '0.9375rem' }}>
                {activeTab.cardTitle}
              </strong>
              <span style={{ color: 'var(--lp-text-secondary)', fontSize: '0.8125rem' }}>
                {activeTab.cardMeta}
              </span>
            </div>
          </div>
        </div>
      </div>
    </section>
  );
}
