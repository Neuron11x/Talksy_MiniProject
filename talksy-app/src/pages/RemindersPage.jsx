import { useState, useEffect, useCallback } from 'react';
import Sidebar from '../components/Sidebar';
import { reminderService } from '../services/reminderService';

function getDefaultReminderDateTime() {
  const d = new Date();
  d.setDate(d.getDate() + 1);
  d.setHours(9, 0, 0, 0);
  const year = d.getFullYear();
  const month = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  const hours = String(d.getHours()).padStart(2, '0');
  const minutes = String(d.getMinutes()).padStart(2, '0');
  return `${year}-${month}-${day}T${hours}:${minutes}`;
}

function formatReminderDue(remindAtStr) {
  if (!remindAtStr) return 'Scheduled';
  try {
    const d = new Date(remindAtStr);
    if (isNaN(d.getTime())) return remindAtStr;
    const now = new Date();
    const isToday = d.toDateString() === now.toDateString();
    const tomorrow = new Date();
    tomorrow.setDate(now.getDate() + 1);
    const isTomorrow = d.toDateString() === tomorrow.toDateString();

    const timeStr = d.toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' });
    if (isToday) return `Today, ${timeStr}`;
    if (isTomorrow) return `Tomorrow, ${timeStr}`;
    return `${d.toLocaleDateString([], { month: 'short', day: 'numeric' })}, ${timeStr}`;
  } catch {
    return remindAtStr;
  }
}

export default function RemindersPage() {
  const [items, setItems] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const [showModal, setShowModal] = useState(false);
  const [newTitle, setNewTitle] = useState('');
  const [newDateTime, setNewDateTime] = useState(getDefaultReminderDateTime());
  const [modalError, setModalError] = useState('');
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [toastMessage, setToastMessage] = useState(null);

  const showToast = (msg) => {
    setToastMessage(msg);
    setTimeout(() => {
      setToastMessage(null);
    }, 3500);
  };

  const loadReminders = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const data = await reminderService.getReminders();
      setItems(Array.isArray(data) ? data : []);
    } catch (err) {
      setError(err.message || 'Failed to load reminders from the server.');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    let active = true;
    async function fetchInitial() {
      try {
        const data = await reminderService.getReminders();
        if (active) setItems(Array.isArray(data) ? data : []);
      } catch (err) {
        if (active) setError(err.message || 'Failed to load reminders from the server.');
      } finally {
        if (active) setLoading(false);
      }
    }
    fetchInitial();
    return () => {
      active = false;
    };
  }, []);

  const toggle = async (id) => {
    const target = items.find(x => x.id === id);
    if (!target) return;

    // Optimistic update
    const previousState = [...items];
    const willBeCompleted = !target.isCompleted;
    setItems(r => r.map(x => x.id === id ? { ...x, isCompleted: willBeCompleted } : x));

    try {
      const updated = await reminderService.toggleReminder(id);
      setItems(r => r.map(x => x.id === id ? updated : x));
      showToast(willBeCompleted ? 'Reminder completed.' : 'Reminder marked pending.');
    } catch (err) {
      // Rollback on failure
      setItems(previousState);
      showToast(err.message || 'Failed to update reminder status.');
    }
  };

  const dismiss = async (id) => {
    const previousState = [...items];
    setItems(r => r.filter(x => x.id !== id));

    try {
      await reminderService.deleteReminder(id);
      showToast('Reminder dismissed.');
    } catch (err) {
      setItems(previousState);
      showToast(err.message || 'Failed to dismiss reminder.');
    }
  };

  const handleCreateReminder = async (e) => {
    e.preventDefault();
    if (!newTitle.trim()) {
      setModalError('Reminder title is required.');
      return;
    }
    if (!newDateTime) {
      setModalError('Please pick a date and time for the reminder.');
      return;
    }

    // Convert local datetime-local value (YYYY-MM-DDTHH:mm) to ISO format YYYY-MM-DDTHH:mm:ss
    let remindAtIso = newDateTime;
    if (remindAtIso.length === 16) {
      remindAtIso = `${remindAtIso}:00`;
    }

    setIsSubmitting(true);
    setModalError('');
    try {
      const created = await reminderService.createReminder({
        title: newTitle.trim(),
        remindAt: remindAtIso,
      });

      setItems(prev => [created, ...prev]);
      setNewTitle('');
      setNewDateTime(getDefaultReminderDateTime());
      setShowModal(false);
      showToast('Reminder saved successfully.');
    } catch (err) {
      setModalError(err.message || 'Failed to create reminder.');
    } finally {
      setIsSubmitting(false);
    }
  };

  const active = items.filter(x => !x.isCompleted);
  const done = items.filter(x => x.isCompleted);

  return (
    <div className="app-layout">
      <Sidebar />
      <main className="main-content" style={{ overflow: 'hidden', display: 'flex', flexDirection: 'column' }}>
        <header className="top-header">
          <div className="header-left">
            <span className="material-symbols-outlined" style={{ fontSize: '22px', color: 'var(--color-on-surface-variant)' }}>schedule</span>
            <div>
              <h1 style={{ margin: 0, fontSize: '1rem', fontWeight: 700 }}>Reminders</h1>
              <p style={{ margin: 0, fontSize: '0.6875rem', color: 'var(--color-tertiary)' }}>
                {loading ? 'Loading...' : `${active.length} active reminder${active.length !== 1 ? 's' : ''}`}
              </p>
            </div>
          </div>
          <button
            className="btn btn-primary"
            style={{ padding: '6px 14px' }}
            onClick={() => {
              setModalError('');
              setShowModal(true);
            }}
          >
            <span className="material-symbols-outlined" style={{ fontSize: '18px' }}>add</span> Add Reminder
          </button>
        </header>

        <div style={{ flex: 1, overflow: 'auto', padding: '1.5rem', display: 'flex', flexDirection: 'column', gap: '1.5rem', maxWidth: '700px', width: '100%' }}>
          {/* Loading State */}
          {loading && (
            <div style={{ textAlign: 'center', padding: '3rem 1rem', color: 'var(--color-outline)' }}>
              <span className="material-symbols-outlined" style={{ fontSize: '32px', animation: 'spin 1s linear infinite', display: 'inline-block', marginBottom: '8px' }}>
                sync
              </span>
              <p style={{ margin: 0, fontSize: '0.875rem' }}>Loading your reminders...</p>
            </div>
          )}

          {/* Error State */}
          {!loading && error && (
            <div style={{ padding: '1.25rem', background: 'var(--color-error-container)', color: 'var(--color-on-error-container)', borderRadius: '0.5rem', display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: '1rem' }}>
              <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
                <span className="material-symbols-outlined">error</span>
                <span style={{ fontSize: '0.875rem' }}>{error}</span>
              </div>
              <button className="btn btn-secondary" style={{ padding: '4px 10px', fontSize: '0.8125rem' }} onClick={loadReminders}>
                Retry
              </button>
            </div>
          )}

          {/* Active Reminders */}
          {!loading && !error && (
            <div>
              <h2 style={{ margin: '0 0 12px', fontSize: '0.8125rem', fontWeight: 700, textTransform: 'uppercase', letterSpacing: '0.04em', color: 'var(--color-on-surface-variant)' }}>
                Upcoming
              </h2>
              <div style={{ display: 'flex', flexDirection: 'column', gap: '8px' }}>
                {active.map(r => (
                  <div key={r.id} style={{ display: 'flex', alignItems: 'center', gap: '12px', padding: '12px 16px', background: 'var(--color-surface-container-lowest)', border: '1px solid #E2E8F0', borderRadius: '0.5rem', transition: 'background 0.15s' }}>
                    <input
                      type="checkbox"
                      checked={false}
                      aria-label={`Mark "${r.title}" complete`}
                      style={{ width: '18px', height: '18px', accentColor: 'var(--color-primary)', flexShrink: 0, cursor: 'pointer' }}
                      onChange={() => toggle(r.id)}
                    />
                    <div style={{ flex: 1, minWidth: 0 }}>
                      <p style={{ margin: '0 0 4px', fontWeight: 600, fontSize: '0.875rem', color: 'var(--color-on-surface)' }}>{r.title}</p>
                      <div style={{ display: 'flex', alignItems: 'center', gap: '8px', flexWrap: 'wrap' }}>
                        <span style={{ display: 'flex', alignItems: 'center', gap: '4px', fontSize: '0.75rem', fontWeight: 600, color: 'var(--color-primary)' }}>
                          <span className="material-symbols-outlined" style={{ fontSize: '14px' }}>alarm</span>
                          {formatReminderDue(r.remindAt)}
                        </span>
                        {r.taskTitle && (
                          <span style={{ padding: '1px 6px', borderRadius: '3px', background: 'var(--color-surface-container)', fontFamily: 'var(--font-mono)', fontSize: '0.6875rem', color: 'var(--color-tertiary)' }}>
                            Task: {r.taskTitle}
                          </span>
                        )}
                      </div>
                    </div>
                    <button
                      className="icon-btn"
                      title="Dismiss reminder"
                      aria-label="Dismiss reminder"
                      style={{ color: 'var(--color-outline)', flexShrink: 0 }}
                      onClick={() => dismiss(r.id)}
                    >
                      <span className="material-symbols-outlined" style={{ fontSize: '18px' }}>close</span>
                    </button>
                  </div>
                ))}
                {active.length === 0 && (
                  <div style={{ textAlign: 'center', padding: '2rem', color: 'var(--color-on-surface-variant)', background: 'var(--color-surface-container-lowest)', borderRadius: '0.5rem', border: '1px dashed var(--color-outline-variant)' }}>
                    <span className="material-symbols-outlined" style={{ fontSize: '32px', color: 'var(--color-outline)', display: 'block', marginBottom: '8px' }}>task_alt</span>
                    All caught up! No upcoming reminders.
                  </div>
                )}
              </div>
            </div>
          )}

          {/* Completed Reminders */}
          {!loading && !error && done.length > 0 && (
            <div>
              <h2 style={{ margin: '0 0 12px', fontSize: '0.8125rem', fontWeight: 700, textTransform: 'uppercase', letterSpacing: '0.04em', color: 'var(--color-outline)' }}>
                Completed
              </h2>
              <div style={{ display: 'flex', flexDirection: 'column', gap: '8px', opacity: 0.7 }}>
                {done.map(r => (
                  <div key={r.id} style={{ display: 'flex', alignItems: 'center', gap: '12px', padding: '10px 16px', background: 'var(--color-surface-container-lowest)', border: '1px solid #E2E8F0', borderRadius: '0.5rem' }}>
                    <input
                      type="checkbox"
                      checked={true}
                      aria-label={`Mark "${r.title}" incomplete`}
                      style={{ width: '18px', height: '18px', accentColor: 'var(--color-primary)', flexShrink: 0, cursor: 'pointer' }}
                      onChange={() => toggle(r.id)}
                    />
                    <div style={{ flex: 1, minWidth: 0 }}>
                      <p style={{ margin: 0, fontWeight: 500, fontSize: '0.875rem', color: 'var(--color-outline)', textDecoration: 'line-through' }}>{r.title}</p>
                    </div>
                    <button
                      className="icon-btn"
                      title="Delete reminder"
                      aria-label="Delete reminder"
                      style={{ color: 'var(--color-outline)', flexShrink: 0 }}
                      onClick={() => dismiss(r.id)}
                    >
                      <span className="material-symbols-outlined" style={{ fontSize: '18px' }}>close</span>
                    </button>
                  </div>
                ))}
              </div>
            </div>
          )}
        </div>

        {/* Add Reminder Modal */}
        {showModal && (
          <div className="modal-backdrop" onClick={e => { if (e.target === e.currentTarget && !isSubmitting) setShowModal(false); }}>
            <div className="modal" role="dialog" aria-modal="true" aria-labelledby="reminder-modal-title">
              <div className="modal-header">
                <h2 id="reminder-modal-title" className="modal-title">Add Reminder</h2>
                <button
                  type="button"
                  className="icon-btn"
                  onClick={() => setShowModal(false)}
                  disabled={isSubmitting}
                  aria-label="Close modal"
                >
                  <span className="material-symbols-outlined">close</span>
                </button>
              </div>

              {modalError && (
                <div style={{ background: 'var(--color-error-container)', color: 'var(--color-on-error-container)', padding: '8px 12px', borderRadius: '0.25rem', fontSize: '0.8125rem', marginBottom: '10px', display: 'flex', alignItems: 'center', gap: '6px' }}>
                  <span className="material-symbols-outlined text-[16px]">error</span>
                  {modalError}
                </div>
              )}

              <form className="modal-form" onSubmit={handleCreateReminder}>
                <div style={{ display: 'flex', flexDirection: 'column', gap: '4px' }}>
                  <label htmlFor="reminder-title-input" style={{ fontSize: '0.8125rem', fontWeight: 600 }}>Reminder Title *</label>
                  <input
                    id="reminder-title-input"
                    className="select-input"
                    placeholder="What do you need to remember?"
                    value={newTitle}
                    onChange={e => {
                      setNewTitle(e.target.value);
                      if (modalError) setModalError('');
                    }}
                    autoFocus
                    disabled={isSubmitting}
                  />
                </div>
                <div style={{ display: 'flex', flexDirection: 'column', gap: '4px' }}>
                  <label htmlFor="reminder-datetime-input" style={{ fontSize: '0.8125rem', fontWeight: 600 }}>Due Date & Time *</label>
                  <input
                    id="reminder-datetime-input"
                    type="datetime-local"
                    className="select-input"
                    value={newDateTime}
                    onChange={e => setNewDateTime(e.target.value)}
                    disabled={isSubmitting}
                  />
                </div>
                <div className="modal-actions">
                  <button
                    type="submit"
                    className="btn btn-primary"
                    style={{ flex: 1, justifyContent: 'center' }}
                    disabled={isSubmitting}
                  >
                    {isSubmitting ? 'Saving...' : 'Add Reminder'}
                  </button>
                  <button
                    type="button"
                    className="btn btn-secondary"
                    onClick={() => setShowModal(false)}
                    disabled={isSubmitting}
                  >
                    Cancel
                  </button>
                </div>
              </form>
            </div>
          </div>
        )}

        {/* Toast Notification */}
        {toastMessage && (
          <div className="toast" role="status" aria-live="polite">
            <span className="material-symbols-outlined text-[18px]">info</span>
            {toastMessage}
          </div>
        )}
      </main>
    </div>
  );
}
