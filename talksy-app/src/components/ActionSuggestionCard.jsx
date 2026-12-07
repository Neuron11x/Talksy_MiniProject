import { useState, useEffect } from 'react';
import { useNavigate } from 'react-router-dom';

function formatDisplayDate(dateStr) {
  if (!dateStr) return null;
  const parsed = new Date(`${dateStr}T00:00:00`);
  if (Number.isNaN(parsed.getTime())) return dateStr;
  return parsed.toLocaleDateString([], { month: 'short', day: 'numeric', year: 'numeric' });
}

function formatDateTimeSplit(isoDateTime) {
  if (!isoDateTime) return { date: '', time: '' };
  const [datePart = '', timePart = ''] = String(isoDateTime).split('T');
  return {
    date: datePart,
    time: timePart.slice(0, 5),
  };
}

function formatMeetingWindow(startIso, endIso) {
  if (!startIso) return null;
  const start = new Date(startIso);
  if (Number.isNaN(start.getTime())) return startIso;
  const datePart = start.toLocaleDateString([], { weekday: 'short', month: 'short', day: 'numeric' });
  const startTimePart = start.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
  if (!endIso) return `${datePart} at ${startTimePart}`;
  const end = new Date(endIso);
  if (Number.isNaN(end.getTime())) return `${datePart} at ${startTimePart}`;
  const endTimePart = end.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
  return `${datePart}, ${startTimePart} – ${endTimePart}`;
}

/**
 * Inline conversation card for Smart Action Extraction (TASK or MEETING).
 * Never auto-creates permanent records until user clicks Accept.
 */
export default function ActionSuggestionCard({
  suggestion,
  workspaceMembers = [],
  inFlight = false,
  error = null,
  onAccept,
  onEdit,
  onReject,
  onJumpToMessage,
}) {
  const navigate = useNavigate();
  const [editing, setEditing] = useState(false);
  const [localError, setLocalError] = useState(null);

  const isMeeting = suggestion.actionType === 'MEETING';
  const isAccepted = suggestion.lifecycleStatus === 'ACCEPTED';
  const needsDetails = suggestion.lifecycleStatus === 'NEEDS_DETAILS';

  const startSplit = formatDateTimeSplit(suggestion.proposedStartTime);
  const endSplit = formatDateTimeSplit(suggestion.proposedEndTime);

  const [title, setTitle] = useState(suggestion.title || '');
  const [description, setDescription] = useState(suggestion.description || '');
  const [priority, setPriority] = useState(suggestion.priority || 'MEDIUM');
  const [assigneeId, setAssigneeId] = useState(
    suggestion.suggestedAssignee?.id ? String(suggestion.suggestedAssignee.id) : ''
  );
  const [dueDate, setDueDate] = useState(suggestion.dueDate || '');
  const [dueTime, setDueTime] = useState(suggestion.dueTime || '');
  const [meetingDate, setMeetingDate] = useState(startSplit.date || suggestion.dueDate || '');
  const [meetingStartTime, setMeetingStartTime] = useState(startSplit.time || '');
  const [meetingEndTime, setMeetingEndTime] = useState(endSplit.time || '');
  const [participantIds, setParticipantIds] = useState(
    Array.isArray(suggestion.participantIds) ? suggestion.participantIds : []
  );

  useEffect(() => {
    const nextStart = formatDateTimeSplit(suggestion.proposedStartTime);
    const nextEnd = formatDateTimeSplit(suggestion.proposedEndTime);
    setTitle(suggestion.title || '');
    setDescription(suggestion.description || '');
    setPriority(suggestion.priority || 'MEDIUM');
    setAssigneeId(suggestion.suggestedAssignee?.id ? String(suggestion.suggestedAssignee.id) : '');
    setDueDate(suggestion.dueDate || '');
    setDueTime(suggestion.dueTime || '');
    setMeetingDate(nextStart.date || suggestion.dueDate || '');
    setMeetingStartTime(nextStart.time || '');
    setMeetingEndTime(nextEnd.time || '');
    setParticipantIds(Array.isArray(suggestion.participantIds) ? suggestion.participantIds : []);
  }, [suggestion]);

  const toggleParticipant = (uid) => {
    setParticipantIds((prev) =>
      prev.includes(uid) ? prev.filter((id) => id !== uid) : [...prev, uid]
    );
  };

  const buildEditPayload = () => {
    if (!title.trim()) {
      setLocalError('Title is required.');
      return null;
    }
    if (isMeeting) {
      if (meetingDate && meetingStartTime && meetingEndTime && meetingEndTime <= meetingStartTime) {
        setLocalError('End time must be after start time.');
        return null;
      }
      return {
        title: title.trim(),
        description: description.trim(),
        proposedStartTime: meetingDate && meetingStartTime ? `${meetingDate}T${meetingStartTime}:00` : null,
        proposedEndTime: meetingDate && meetingEndTime ? `${meetingDate}T${meetingEndTime}:00` : null,
        participantIds,
      };
    }
    return {
      title: title.trim(),
      description: description.trim(),
      priority,
      suggestedAssigneeId: assigneeId ? Number(assigneeId) : null,
      clearAssignee: !assigneeId,
      dueDate: dueDate || null,
      clearDueDate: !dueDate,
      dueTime: dueTime || '',
    };
  };

  const handleSaveEdit = async (e) => {
    e.preventDefault();
    setLocalError(null);
    const payload = buildEditPayload();
    if (!payload) return;
    try {
      await onEdit(suggestion.id, payload);
      setEditing(false);
    } catch {
      // error surfaced via prop
    }
  };

  const handlePrimaryAccept = async () => {
    setLocalError(null);
    if (isMeeting && !suggestion.proposedStartTime && (!meetingDate || !meetingStartTime)) {
      setEditing(true);
      setLocalError('Please choose a date and start time before scheduling.');
      return;
    }
    if (editing) {
      const payload = buildEditPayload();
      if (!payload) return;
      await onAccept(suggestion.id, isMeeting
        ? {
            title: payload.title,
            description: payload.description,
            scheduledStartTime: payload.proposedStartTime,
            scheduledEndTime: payload.proposedEndTime,
            participantIds: payload.participantIds,
          }
        : {
            title: payload.title,
            description: payload.description,
            priority: payload.priority,
            assigneeId: payload.suggestedAssigneeId,
            dueDate: payload.dueDate,
            dueTime: payload.dueTime || null,
          });
      setEditing(false);
      return;
    }
    await onAccept(suggestion.id, null);
  };

  const primarySourceMsgId = suggestion.primaryChannelMessageId || suggestion.primaryDmMessageId;
  const effectiveError = localError || error;

  return (
    <div
      className={`action-suggestion-card ${isMeeting ? 'is-meeting' : 'is-task'} ${isAccepted ? 'is-accepted' : ''} ${needsDetails ? 'is-needs-details' : ''}`}
      data-suggestion-id={suggestion.id}
    >
      <div className="action-suggestion-header">
        <div className="action-suggestion-badges">
          <span className={`action-type-badge ${isMeeting ? 'meeting' : 'task'}`}>
            <span className="material-symbols-outlined" style={{ fontSize: '14px' }}>
              {isMeeting ? 'calendar_month' : 'task_alt'}
            </span>
            {isMeeting ? 'Meeting Detected' : 'Task Detected'}
          </span>

          {needsDetails && (
            <span className="action-status-badge needs-details">
              Needs Details
            </span>
          )}
          {isAccepted && (
            <span className="action-status-badge accepted">
              {isMeeting ? 'Scheduled' : 'Added to Tasks'}
            </span>
          )}
          {!isAccepted && suggestion.confidenceLabel && (
            <span className="action-confidence-badge">
              {suggestion.confidenceLabel}
            </span>
          )}
        </div>

        {primarySourceMsgId && onJumpToMessage && (
          <button
            type="button"
            className="action-link-btn"
            onClick={() => onJumpToMessage(primarySourceMsgId)}
            title="Jump to source message"
          >
            <span className="material-symbols-outlined" style={{ fontSize: '13px' }}>north_east</span>
            Source
          </button>
        )}
      </div>

      {!editing ? (
        <>
          <h4 className="action-suggestion-title">{suggestion.title}</h4>

          {needsDetails && suggestion.clarificationPrompt && (
            <div className="action-clarification-banner">
              <span className="material-symbols-outlined" style={{ fontSize: '15px', flexShrink: 0 }}>info</span>
              <span>{suggestion.clarificationPrompt}</span>
            </div>
          )}

          <div className="action-suggestion-meta">
            {isMeeting ? (
              <>
                <span className="action-meta-item">
                  <span className="material-symbols-outlined" style={{ fontSize: '14px' }}>schedule</span>
                  {suggestion.proposedStartTime
                    ? formatMeetingWindow(suggestion.proposedStartTime, suggestion.proposedEndTime)
                    : (suggestion.dueDate ? `${formatDisplayDate(suggestion.dueDate)} (time needed)` : 'Date & time needed')}
                </span>
                <span className="action-meta-item">
                  <span className="material-symbols-outlined" style={{ fontSize: '14px' }}>group</span>
                  {suggestion.participants?.length > 0
                    ? suggestion.participants.map((p) => p.displayName || p.fullName || p.email).join(', ')
                    : 'Participants TBD'}
                </span>
              </>
            ) : (
              <>
                <span className="action-meta-item">
                  <span className="material-symbols-outlined" style={{ fontSize: '14px' }}>person</span>
                  {suggestion.suggestedAssignee
                    ? (suggestion.suggestedAssignee.displayName || suggestion.suggestedAssignee.fullName || suggestion.suggestedAssignee.email)
                    : 'Unassigned'}
                </span>
                <span className="action-meta-item">
                  <span className="material-symbols-outlined" style={{ fontSize: '14px' }}>event</span>
                  {suggestion.dueDate
                    ? `${formatDisplayDate(suggestion.dueDate)}${suggestion.dueTime ? ` at ${suggestion.dueTime}` : ''}`
                    : 'No deadline set'}
                </span>
                <span className={`action-priority-pill priority-${(suggestion.priority || 'MEDIUM').toLowerCase()}`}>
                  {suggestion.priority || 'MEDIUM'}
                </span>
              </>
            )}
          </div>

          {suggestion.sourceExcerpt && (
            <p className="action-suggestion-excerpt">
              {suggestion.sourceExcerpt.length > 150
                ? `${suggestion.sourceExcerpt.slice(0, 150)}…`
                : suggestion.sourceExcerpt}
            </p>
          )}

          {effectiveError && <p className="action-suggestion-error">{effectiveError}</p>}

          <div className="action-suggestion-actions">
            {isAccepted ? (
              <>
                {isMeeting && suggestion.createdMeetingId && (
                  <button
                    type="button"
                    className="btn btn-secondary action-btn-sm"
                    onClick={() => navigate(`/meetings/${suggestion.createdMeetingId}`)}
                  >
                    <span className="material-symbols-outlined" style={{ fontSize: '15px' }}>open_in_new</span>
                    View Meeting
                  </button>
                )}
                {!isMeeting && suggestion.createdTaskId && (
                  <button
                    type="button"
                    className="btn btn-secondary action-btn-sm"
                    onClick={() => navigate('/tasks')}
                  >
                    <span className="material-symbols-outlined" style={{ fontSize: '15px' }}>open_in_new</span>
                    Open in Tasks
                  </button>
                )}
              </>
            ) : (
              <>
                <button
                  type="button"
                  className="btn btn-primary action-btn-sm"
                  disabled={inFlight}
                  onClick={handlePrimaryAccept}
                >
                  <span className="material-symbols-outlined" style={{ fontSize: '15px' }}>
                    {isMeeting ? 'event_available' : 'check'}
                  </span>
                  {inFlight
                    ? 'Saving…'
                    : isMeeting
                      ? (needsDetails ? 'Complete & Schedule' : 'Accept & Schedule')
                      : 'Accept & Add Task'}
                </button>
                <button
                  type="button"
                  className="btn btn-secondary action-btn-sm"
                  disabled={inFlight}
                  onClick={() => {
                    setLocalError(null);
                    setEditing(true);
                  }}
                >
                  Edit Details
                </button>
                <button
                  type="button"
                  className="btn-ghost-danger action-btn-sm"
                  disabled={inFlight}
                  onClick={() => onReject(suggestion.id, false)}
                >
                  Reject
                </button>
              </>
            )}
          </div>
        </>
      ) : (
        <form onSubmit={handleSaveEdit} className="action-suggestion-edit-form">
          <div className="action-edit-field">
            <label>Title</label>
            <input
              type="text"
              className="action-edit-input"
              value={title}
              onChange={(e) => setTitle(e.target.value)}
              required
            />
          </div>

          {isMeeting ? (
            <>
              <div className="action-edit-row">
                <div className="action-edit-field">
                  <label>Date</label>
                  <input
                    type="date"
                    className="action-edit-input"
                    value={meetingDate}
                    onChange={(e) => setMeetingDate(e.target.value)}
                  />
                </div>
                <div className="action-edit-field">
                  <label>Start Time</label>
                  <input
                    type="time"
                    className="action-edit-input"
                    value={meetingStartTime}
                    onChange={(e) => setMeetingStartTime(e.target.value)}
                  />
                </div>
                <div className="action-edit-field">
                  <label>End Time (optional)</label>
                  <input
                    type="time"
                    className="action-edit-input"
                    value={meetingEndTime}
                    onChange={(e) => setMeetingEndTime(e.target.value)}
                  />
                </div>
              </div>

              {workspaceMembers.length > 0 && (
                <div className="action-edit-field">
                  <label>Participants</label>
                  <div className="action-participant-chips">
                    {workspaceMembers.map((m) => {
                      const selected = participantIds.includes(m.id);
                      return (
                        <button
                          key={m.id}
                          type="button"
                          onClick={() => toggleParticipant(m.id)}
                          className={`action-participant-chip ${selected ? 'selected' : ''}`}
                        >
                          {m.displayName || m.fullName || m.email}
                        </button>
                      );
                    })}
                  </div>
                </div>
              )}
            </>
          ) : (
            <div className="action-edit-row">
              <div className="action-edit-field">
                <label>Assignee</label>
                <select
                  className="action-edit-input"
                  value={assigneeId}
                  onChange={(e) => setAssigneeId(e.target.value)}
                >
                  <option value="">Unassigned</option>
                  {workspaceMembers.map((m) => (
                    <option key={m.id} value={m.id}>
                      {m.displayName || m.fullName || m.email}
                    </option>
                  ))}
                </select>
              </div>
              <div className="action-edit-field">
                <label>Due Date</label>
                <input
                  type="date"
                  className="action-edit-input"
                  value={dueDate}
                  onChange={(e) => setDueDate(e.target.value)}
                />
              </div>
              <div className="action-edit-field">
                <label>Due Time</label>
                <input
                  type="time"
                  className="action-edit-input"
                  value={dueTime}
                  onChange={(e) => setDueTime(e.target.value)}
                />
              </div>
              <div className="action-edit-field">
                <label>Priority</label>
                <select
                  className="action-edit-input"
                  value={priority}
                  onChange={(e) => setPriority(e.target.value)}
                >
                  <option value="LOW">LOW</option>
                  <option value="MEDIUM">MEDIUM</option>
                  <option value="HIGH">HIGH</option>
                  <option value="URGENT">URGENT</option>
                </select>
              </div>
            </div>
          )}

          {effectiveError && <p className="action-suggestion-error">{effectiveError}</p>}

          <div className="action-suggestion-actions">
            <button type="submit" className="btn btn-secondary action-btn-sm" disabled={inFlight}>
              {inFlight ? 'Saving…' : 'Save Changes'}
            </button>
            <button
              type="button"
              className="btn btn-primary action-btn-sm"
              disabled={inFlight}
              onClick={handlePrimaryAccept}
            >
              {isMeeting ? 'Save & Schedule' : 'Save & Add Task'}
            </button>
            <button
              type="button"
              className="btn-ghost-muted action-btn-sm"
              disabled={inFlight}
              onClick={() => {
                setLocalError(null);
                setEditing(false);
              }}
            >
              Cancel
            </button>
          </div>
        </form>
      )}
    </div>
  );
}

