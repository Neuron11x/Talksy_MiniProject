import { useRealtime } from '../hooks/useRealtime';

export default function ConnectionStatusBadge() {
  const { status } = useRealtime();

  const config = {
    CONNECTED: {
      color: '#10B981',
      bg: 'rgba(16, 185, 129, 0.1)',
      border: 'rgba(16, 185, 129, 0.25)',
      text: 'Connected',
    },
    CONNECTING: {
      color: '#F59E0B',
      bg: 'rgba(245, 158, 11, 0.1)',
      border: 'rgba(245, 158, 11, 0.25)',
      text: 'Connecting...',
    },
    DISCONNECTED: {
      color: '#94A3B8',
      bg: 'rgba(148, 163, 184, 0.1)',
      border: 'rgba(148, 163, 184, 0.25)',
      text: 'Disconnected',
    },
  }[status] || {
    color: '#94A3B8',
    bg: 'rgba(148, 163, 184, 0.1)',
    border: 'rgba(148, 163, 184, 0.25)',
    text: 'Disconnected',
  };

  return (
    <div
      style={{
        display: 'inline-flex',
        alignItems: 'center',
        gap: '6px',
        padding: '2px 8px',
        borderRadius: '9999px',
        fontSize: '0.6875rem',
        fontWeight: 600,
        color: config.color,
        background: config.bg,
        border: `1px solid ${config.border}`,
        lineHeight: 1.2,
        userSelect: 'none',
      }}
      title={`Real-time messaging: ${config.text}`}
    >
      <span
        style={{
          width: '6px',
          height: '6px',
          borderRadius: '50%',
          backgroundColor: config.color,
          animation: status === 'CONNECTING' ? 'pulse 1.5s infinite ease-in-out' : 'none',
        }}
      />
      <span>{config.text}</span>
    </div>
  );
}
