/**
 * Shared structured Conversation Summary panel for Channels, Groups, and Direct Messages.
 * Renders Discussion Overview, Key Points, Decisions, Action Items (Confirmed vs Proposed),
 * Deadlines, Pending Discussions, message range metadata, loading, error+retry, and stale states.
 */
export default function ConversationSummaryPanel({
  summary,
  loading = false,
  error = null,
  stale = false,
  onGenerate,
  emptySelectionLabel = 'Select a conversation first.',
  hasSelection = true,
  compact = false,
}) {
  if (!hasSelection) {
    return (
      <p style={{ textAlign: 'center', color: 'var(--color-outline)', fontSize: '0.8125rem', marginTop: '2rem' }}>
        {emptySelectionLabel}
      </p>
    );
  }

  if (loading && !summary) {
    return (
      <div style={{ padding: compact ? '1.25rem 0.75rem' : '2rem 1rem', textAlign: 'center', color: 'var(--color-on-surface-variant)' }}>
        <span className="material-symbols-outlined spin" style={{ fontSize: '26px', color: 'var(--color-primary)', marginBottom: '8px' }}>
          progress_activity
        </span>
        <p style={{ margin: 0, fontSize: '0.8125rem', fontWeight: 500 }}>
          Summarizing conversation…
        </p>
      </div>
    );
  }

  if (!summary) {
    return (
      <div style={{ padding: compact ? '1rem 0.5rem' : '2rem 1rem', textAlign: 'center', color: 'var(--color-outline)' }}>
        <span className="material-symbols-outlined" style={{ fontSize: '30px', marginBottom: '8px', color: 'var(--color-outline)' }}>
          article
        </span>
        <p style={{ margin: '0 0 10px', fontWeight: 600, color: 'var(--color-on-surface)', fontSize: '0.875rem' }}>
          {error ? 'Summary failed' : 'No summary yet'}
        </p>
        {error && (
          <p style={{ color: 'var(--color-error, #ef4444)', fontSize: '0.75rem', margin: '0 0 10px', lineHeight: 1.4 }}>
            {error}
          </p>
        )}
        <button
          type="button"
          className="btn btn-primary"
          style={{ fontSize: '0.8125rem', padding: '6px 14px' }}
          onClick={onGenerate}
          disabled={loading}
        >
          {error ? 'Retry Summary' : 'Generate Summary'}
        </button>
      </div>
    );
  }

  if (summary.empty) {
    return (
      <div style={{ padding: compact ? '1rem 0.5rem' : '1.5rem 1rem', textAlign: 'center', color: 'var(--color-on-surface-variant)' }}>
        <span className="material-symbols-outlined" style={{ fontSize: '28px', color: 'var(--color-outline)', marginBottom: '6px' }}>
          chat_bubble_outline
        </span>
        <p style={{ margin: '0 0 8px', fontSize: '0.8125rem', color: 'var(--color-on-surface)' }}>
          {summary.discussionOverview || 'No messages to summarize yet.'}
        </p>
        <button
          type="button"
          className="btn btn-secondary"
          style={{ fontSize: '0.75rem', padding: '4px 12px' }}
          onClick={onGenerate}
          disabled={loading}
        >
          {loading ? 'Refreshing…' : '↻ Refresh'}
        </button>
      </div>
    );
  }

  const sectionCardStyle = {
    background: 'var(--color-surface-container-low)',
    border: '1px solid var(--color-border)',
    borderRadius: '0.5rem',
    padding: compact ? '0.5rem 0.625rem' : '0.625rem 0.75rem',
  };

  const sectionTitleStyle = {
    margin: '0 0 6px',
    fontSize: '0.6875rem',
    fontWeight: 700,
    textTransform: 'uppercase',
    letterSpacing: '0.04em',
    color: 'var(--color-on-surface-variant)',
  };

  const listStyle = {
    margin: 0,
    paddingLeft: '1rem',
    display: 'flex',
    flexDirection: 'column',
    gap: '4px',
    fontSize: compact ? '0.75rem' : '0.8125rem',
    color: 'var(--color-on-surface)',
    lineHeight: 1.4,
  };

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: '10px' }}>
      <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: '8px', flexWrap: 'wrap' }}>
        <span style={{ fontSize: '0.6875rem', color: 'var(--color-outline)' }}>
          {summary.rangeDescription}
          {summary.chunked ? ' • Hierarchical' : ''}
        </span>
        <button
          type="button"
          onClick={onGenerate}
          disabled={loading}
          style={{
            fontSize: '0.75rem',
            padding: '3px 10px',
            borderRadius: '4px',
            border: '1px solid var(--color-outline-variant)',
            background: 'transparent',
            cursor: 'pointer',
            color: 'var(--color-on-surface-variant)',
          }}
        >
          {loading ? 'Refreshing…' : '↻ Regenerate'}
        </button>
      </div>

      {stale && (
        <div
          style={{
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            gap: '8px',
            padding: '6px 10px',
            borderRadius: '0.375rem',
            background: 'var(--color-warning-container)',
            color: 'var(--color-on-warning-container)',
            fontSize: '0.75rem',
          }}
        >
          <span>New messages arrived since this summary.</span>
          <button
            type="button"
            onClick={onGenerate}
            disabled={loading}
            style={{
              background: 'transparent',
              border: 'none',
              color: 'inherit',
              fontWeight: 700,
              cursor: 'pointer',
              textDecoration: 'underline',
              fontSize: '0.75rem',
            }}
          >
            Update
          </button>
        </div>
      )}

      {error && (
        <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: '8px', padding: '6px 10px', borderRadius: '0.375rem', background: 'var(--color-error-container)', color: 'var(--color-on-error-container)', fontSize: '0.75rem' }}>
          <span>{error}</span>
          <button type="button" onClick={onGenerate} disabled={loading} style={{ background: 'transparent', border: 'none', color: 'inherit', fontWeight: 700, cursor: 'pointer', textDecoration: 'underline', fontSize: '0.75rem' }}>
            Retry
          </button>
        </div>
      )}

      {summary.discussionOverview && (
        <div style={{ ...sectionCardStyle, borderLeft: '3px solid var(--color-primary)' }}>
          <h4 style={sectionTitleStyle}>Discussion Overview</h4>
          <p style={{ margin: 0, fontSize: compact ? '0.75rem' : '0.8125rem', color: 'var(--color-on-surface)', lineHeight: 1.45 }}>
            {summary.discussionOverview}
          </p>
        </div>
      )}

      {summary.keyPoints?.length > 0 && (
        <div style={sectionCardStyle}>
          <h4 style={sectionTitleStyle}>Key Points</h4>
          <ul style={listStyle}>
            {summary.keyPoints.map((pt, idx) => <li key={idx}>{pt}</li>)}
          </ul>
        </div>
      )}

      {summary.decisions?.length > 0 && (
        <div style={{ ...sectionCardStyle, borderLeft: '3px solid var(--color-success)' }}>
          <h4 style={sectionTitleStyle}>Decisions</h4>
          <ul style={listStyle}>
            {summary.decisions.map((d, idx) => <li key={idx}>{d}</li>)}
          </ul>
        </div>
      )}

      {summary.actionItems?.length > 0 && (
        <div style={sectionCardStyle}>
          <h4 style={sectionTitleStyle}>Action Items</h4>
          <div style={{ display: 'flex', flexDirection: 'column', gap: '6px' }}>
            {summary.actionItems.map((item, idx) => {
              const confirmed = item.status === 'CONFIRMED';
              return (
                <div key={idx} style={{ display: 'flex', flexDirection: 'column', gap: '2px', fontSize: compact ? '0.75rem' : '0.8125rem', color: 'var(--color-on-surface)' }}>
                  <div style={{ display: 'flex', alignItems: 'center', gap: '6px', flexWrap: 'wrap' }}>
                    <span
                      style={{
                        fontSize: '0.625rem',
                        fontWeight: 700,
                        padding: '1px 6px',
                        borderRadius: '999px',
                        background: confirmed ? 'var(--color-success-container)' : 'var(--color-warning-container)',
                        color: confirmed ? 'var(--color-on-success-container)' : 'var(--color-on-warning-container)',
                      }}
                    >
                      {confirmed ? 'Confirmed' : 'Proposed'}
                    </span>
                    {item.assignee && (
                      <span style={{ fontSize: '0.6875rem', fontWeight: 600, color: 'var(--color-on-surface-variant)' }}>
                        {item.assignee}
                      </span>
                    )}
                  </div>
                  <span>{item.description}</span>
                </div>
              );
            })}
          </div>
        </div>
      )}

      {summary.deadlines?.length > 0 && (
        <div style={sectionCardStyle}>
          <h4 style={sectionTitleStyle}>Deadlines</h4>
          <ul style={listStyle}>
            {summary.deadlines.map((dl, idx) => <li key={idx}>{dl}</li>)}
          </ul>
        </div>
      )}

      {summary.pendingDiscussions?.length > 0 && (
        <div style={sectionCardStyle}>
          <h4 style={sectionTitleStyle}>Pending Discussions</h4>
          <ul style={listStyle}>
            {summary.pendingDiscussions.map((pd, idx) => <li key={idx}>{pd}</li>)}
          </ul>
        </div>
      )}
    </div>
  );
}
