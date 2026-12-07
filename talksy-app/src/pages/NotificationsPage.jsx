import { useState, useEffect } from 'react';
import { useNavigate } from 'react-router-dom';
import Sidebar from '../components/Sidebar';
import { notificationService } from '../services/notificationService';
import { useRealtime } from '../hooks/useRealtime';

const TYPE_META = {
  TASK_ASSIGNED: { icon: 'assignment_ind', color: 'var(--color-primary-container)', label: 'Task Assigned', category: 'task' },
  TASK_CREATED: { icon: 'task_alt', color: 'var(--color-primary-container)', label: 'Task Created', category: 'task' },
  MEETING_SCHEDULED: { icon: 'event_available', color: 'var(--color-secondary)', label: 'Meeting Scheduled', category: 'meeting' },
  MEETING_INVITE: { icon: 'calendar_month', color: 'var(--color-secondary)', label: 'Meeting Invite', category: 'meeting' },
  SUGGESTION_DETECTED: { icon: 'lightbulb', color: '#d97706', label: 'Action Suggestion', category: 'task' },
  REMINDER: { icon: 'alarm', color: 'var(--color-error)', label: 'Reminder', category: 'deadline' },
  MENTION: { icon: 'alternate_email', color: 'var(--color-primary)', label: 'Mention', category: 'mention' },
  GENERAL: { icon: 'notifications', color: 'var(--color-tertiary)', label: 'Update', category: 'general' },
};

function formatRelativeTime(iso) {
  if (!iso) return '';
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return '';
  const diffSec = Math.floor((Date.now() - date.getTime()) / 1000);
  if (diffSec < 60) return 'Just now';
  if (diffSec < 3600) return `${Math.floor(diffSec / 60)}m ago`;
  if (diffSec < 86400) return `${Math.floor(diffSec / 3600)}h ago`;
  return date.toLocaleDateString([], { month: 'short', day: 'numeric' });
}

export default function NotificationsPage() {
  const navigate = useNavigate();
  const { subscribeToNotifications } = useRealtime();
  const [filter, setFilter] = useState('all');
  const [notifications, setNotifications] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);

  useEffect(() => {
    let active = true;
    notificationService.list(false)
      .then((data) => {
        if (!active) return;
        setNotifications(Array.isArray(data) ? data : []);
        setError(null);
      })
      .catch((err) => {
        if (active) setError(err?.message || 'Failed to load notifications.');
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => { active = false; };
  }, []);

  useEffect(() => {
    return subscribeToNotifications((incoming) => {
      if (!incoming?.id) return;
      setNotifications((prev) => {
        if (prev.some((n) => n.id === incoming.id)) return prev;
        return [incoming, ...prev];
      });
    });
  }, [subscribeToNotifications]);

  const markAllRead = async () => {
    try {
      await notificationService.markAllAsRead();
      setNotifications((prev) => prev.map((x) => ({ ...x, isRead: true })));
    } catch (err) {
      setError(err?.message || 'Failed to mark notifications as read.');
    }
  };

  const dismiss = async (id) => {
    try {
      await notificationService.deleteNotification(id);
      setNotifications((prev) => prev.filter((x) => x.id !== id));
    } catch (err) {
      setError(err?.message || 'Failed to delete notification.');
    }
  };

  const handleOpenNotification = async (notif) => {
    if (!notif.isRead) {
      try {
        const updated = await notificationService.markAsRead(notif.id);
        setNotifications((prev) => prev.map((x) => (x.id === notif.id ? updated : x)));
      } catch {
        // non-blocking
      }
    }
    if (notif.linkPath) {
      navigate(notif.linkPath);
    }
  };

  const unreadCount = notifications.filter((n) => !n.isRead).length;
  const filtered = notifications.filter((n) => {
    if (filter === 'all') return true;
    if (filter === 'unread') return !n.isRead;
    const cat = TYPE_META[n.type]?.category || 'general';
    return cat === filter;
  });

  return (
    <div className="app-layout">
      <Sidebar />
      <main className="main-content" style={{ overflow: 'hidden', display: 'flex', flexDirection: 'column' }}>
        <header className="top-header">
          <div className="header-left">
            <span className="material-symbols-outlined" style={{ fontSize: '22px', color: 'var(--color-on-surface-variant)' }}>notifications</span>
            <div>
              <h1 style={{ margin: 0, fontSize: '1rem', fontWeight: 700 }}>Notifications</h1>
              {unreadCount > 0 && (
                <p style={{ margin: 0, fontSize: '0.6875rem', color: 'var(--color-tertiary)' }}>{unreadCount} unread</p>
              )}
            </div>
          </div>
          <div className="header-right">
            <button
              className="btn btn-secondary"
              style={{ fontSize: '0.8125rem', padding: '5px 12px' }}
              onClick={markAllRead}
              disabled={unreadCount === 0}
            >
              <span className="material-symbols-outlined" style={{ fontSize: '16px' }}>done_all</span> Mark all read
            </button>
          </div>
        </header>

        <div style={{ flex: 1, overflow: 'auto', padding: '1.5rem', display: 'flex', flexDirection: 'column', gap: '1rem' }}>
          <div style={{ display: 'flex', alignItems: 'center', gap: '6px', flexWrap: 'wrap' }}>
            {[
              ['all', 'All', notifications.length],
              ['unread', 'Unread', unreadCount],
              ['task', 'Tasks'],
              ['meeting', 'Meetings'],
              ['deadline', 'Reminders'],
            ].map(([val, label, count]) => (
              <button
                key={val}
                onClick={() => setFilter(val)}
                style={{
                  padding: '5px 14px',
                  borderRadius: '99px',
                  border: '1px solid var(--color-border)',
                  cursor: 'pointer',
                  fontFamily: 'var(--font-sans)',
                  fontSize: '0.8125rem',
                  fontWeight: 600,
                  background: filter === val ? 'var(--color-primary-container)' : 'var(--color-surface-container-lowest)',
                  color: filter === val ? '#ffffff' : 'var(--color-on-surface-variant)',
                  transition: 'all 0.15s',
                }}
              >
                {label}{count !== undefined ? ` (${count})` : ''}
              </button>
            ))}
          </div>

          {error && (
            <div style={{ padding: '10px 14px', borderRadius: '0.5rem', background: 'var(--color-error-container)', color: 'var(--color-on-error-container)', fontSize: '0.8125rem' }}>
              {error}
            </div>
          )}

          <div style={{ display: 'flex', flexDirection: 'column', gap: '8px', maxWidth: '780px', width: '100%' }}>
            {loading ? (
              <p style={{ color: 'var(--color-on-surface-variant)', fontSize: '0.875rem' }}>Loading notifications…</p>
            ) : filtered.length === 0 ? (
              <div style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', padding: '4rem', textAlign: 'center', color: 'var(--color-on-surface-variant)' }}>
                <span className="material-symbols-outlined" style={{ fontSize: '48px', color: 'var(--color-outline)', marginBottom: '12px' }}>notifications_off</span>
                <p style={{ fontWeight: 600, fontSize: '1rem', color: 'var(--color-on-surface)', margin: '0 0 4px' }}>All caught up!</p>
                <p style={{ fontSize: '0.875rem', margin: 0 }}>No notifications to show here.</p>
              </div>
            ) : filtered.map((notif) => {
              const meta = TYPE_META[notif.type] || TYPE_META.GENERAL;
              const actorName = notif.actor?.displayName || notif.actor?.fullName || notif.actor?.email || 'Talksy';
              const actorInitials = notif.actor?.initials || actorName.charAt(0).toUpperCase() || 'T';

              return (
                <div
                  key={notif.id}
                  onClick={() => handleOpenNotification(notif)}
                  style={{
                    display: 'flex',
                    alignItems: 'flex-start',
                    gap: '12px',
                    padding: '12px 16px',
                    background: notif.isRead ? 'var(--color-surface-container-lowest)' : 'var(--color-surface-container-low)',
                    borderRadius: '0.5rem',
                    border: `1px solid ${notif.isRead ? 'var(--color-border)' : 'var(--color-primary-container)'}`,
                    cursor: 'pointer',
                    transition: 'background 0.15s',
                    position: 'relative',
                  }}
                >
                  {!notif.isRead && (
                    <div
                      style={{
                        position: 'absolute',
                        left: '6px',
                        top: '50%',
                        transform: 'translateY(-50%)',
                        width: '6px',
                        height: '6px',
                        borderRadius: '50%',
                        background: 'var(--color-primary-container)',
                      }}
                    />
                  )}
                  <div style={{ position: 'relative', flexShrink: 0 }}>
                    <div
                      className="message-avatar"
                      style={{
                        width: '36px',
                        height: '36px',
                        fontSize: '13px',
                        background: notif.actor?.avatarColor || meta.color,
                        color: '#ffffff',
                      }}
                    >
                      {actorInitials}
                    </div>
                    <div
                      style={{
                        position: 'absolute',
                        bottom: '-2px',
                        right: '-2px',
                        width: '16px',
                        height: '16px',
                        borderRadius: '50%',
                        background: meta.color,
                        display: 'flex',
                        alignItems: 'center',
                        justifyContent: 'center',
                        border: '2px solid var(--color-surface-container-lowest)',
                      }}
                    >
                      <span className="material-symbols-outlined" style={{ fontSize: '9px', color: '#ffffff' }}>{meta.icon}</span>
                    </div>
                  </div>
                  <div style={{ flex: 1, minWidth: 0 }}>
                    <div style={{ display: 'flex', alignItems: 'center', gap: '8px', flexWrap: 'wrap', marginBottom: '3px' }}>
                      <span style={{ fontWeight: 700, fontSize: '0.8125rem', color: 'var(--color-on-surface)' }}>{notif.title}</span>
                      <span style={{ padding: '1px 6px', borderRadius: '4px', background: 'var(--color-surface-container)', fontSize: '0.6875rem', fontWeight: 600, color: 'var(--color-on-surface-variant)' }}>
                        {meta.label}
                      </span>
                      <span style={{ fontSize: '0.6875rem', color: 'var(--color-outline)', marginLeft: 'auto' }}>
                        {formatRelativeTime(notif.createdAt)}
                      </span>
                    </div>
                    <p style={{ margin: 0, fontSize: '0.8125rem', color: 'var(--color-on-surface-variant)', lineHeight: 1.4 }}>
                      {notif.body}
                    </p>
                    {notif.linkPath && (
                      <span
                        style={{
                          marginTop: '6px',
                          display: 'inline-flex',
                          alignItems: 'center',
                          gap: '4px',
                          fontSize: '0.75rem',
                          fontWeight: 600,
                          color: 'var(--color-primary-container)',
                        }}
                      >
                        Open
                        <span className="material-symbols-outlined" style={{ fontSize: '14px' }}>arrow_forward</span>
                      </span>
                    )}
                  </div>
                  <button
                    onClick={(e) => {
                      e.stopPropagation();
                      dismiss(notif.id);
                    }}
                    className="icon-btn"
                    title="Delete notification"
                    style={{ flexShrink: 0, color: 'var(--color-outline)' }}
                  >
                    <span className="material-symbols-outlined" style={{ fontSize: '18px' }}>close</span>
                  </button>
                </div>
              );
            })}
          </div>
        </div>
      </main>
    </div>
  );
}
