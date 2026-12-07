import { useState, useMemo, useEffect, useCallback } from 'react';
import { useAuth } from '../hooks/useAuth';
import Sidebar from '../components/Sidebar';
import { taskService } from '../services/taskService';

function getDemoDate(offsetDays = 0) {
  const d = new Date();
  d.setDate(d.getDate() + offsetDays);
  const year = d.getFullYear();
  const month = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  return `${year}-${month}-${day}`;
}

function isDueToday(dateStr) {
  if (!dateStr) return false;
  return dateStr.startsWith(getDemoDate(0));
}

function normalizeTask(t) {
  if (!t) return t;
  const isCompleted = t.status?.toLowerCase() === 'completed';
  return {
    ...t,
    id: t.id,
    status: isCompleted ? 'completed' : 'pending',
    rawStatus: t.status,
    priority: t.priority
      ? t.priority.charAt(0).toUpperCase() + t.priority.slice(1).toLowerCase()
      : 'Medium',
    tag: t.channelTag || t.tag || '#workstream',
    channelTag: t.channelTag || t.tag || '#workstream',
    assignee: t.assignee
      ? {
          id: t.assignee.id,
          name: t.assignee.fullName || t.assignee.displayName || t.assignee.name || 'Unassigned',
          initials: t.assignee.initials || '??',
          avatarColor: t.assignee.avatarColor || 'av-primary',
        }
      : null,
    source: t.source?.toLowerCase() === 'ai' ? 'ai' : 'manual',
    sourceChannel: t.sourceChannelName || t.sourceChannel || '#general',
    sourceAuthor: t.sourceAuthorName || t.sourceAuthor,
    sourceTime: t.sourceTimestamp || t.sourceTime,
    sourceQuote: t.sourceQuote,
    dueLabel: t.dueLabel || t.dueDate || 'Upcoming',
  };
}

export default function TasksPage() {
  const { user } = useAuth();
  const workspaceId = user?.workspace?.id;
  const currentUserName = user?.name || 'Talksy User';

  // Tasks state
  const [tasks, setTasks] = useState([]);
  const [loading, setLoading] = useState(() => Boolean(user?.workspace?.id));
  const [error, setError] = useState(null);
  const [teamMembers, setTeamMembers] = useState([]);

  const [view, setView] = useState('list'); // 'list' | 'board'
  const [activeTab, setActiveTab] = useState('all'); // 'all' | 'assigned_me' | 'extracted' | 'completed'
  const [searchQuery, setSearchQuery] = useState('');
  const [assigneeFilter, setAssigneeFilter] = useState('all');
  const [sourceFilter, setSourceFilter] = useState('all'); // 'all' | 'ai' | 'manual'
  const [selectedTaskId, setSelectedTaskId] = useState(null);
  const [showInspector, setShowInspector] = useState(true);
  const [showModal, setShowModal] = useState(false);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [toastMessage, setToastMessage] = useState(null);

  // New task form state
  const [newTaskTitle, setNewTaskTitle] = useState('');
  const [newTaskAssignee, setNewTaskAssignee] = useState('');
  const [newTaskPriority, setNewTaskPriority] = useState('Medium');
  const [newTaskDueDate, setNewTaskDueDate] = useState(getDemoDate(1));
  const [newTaskTag, setNewTaskTag] = useState('#proj-auth-refactor');
  const [newTaskDesc, setNewTaskDesc] = useState('');
  const [modalError, setModalError] = useState('');

  const showToast = (msg) => {
    setToastMessage(msg);
    setTimeout(() => {
      setToastMessage(null);
    }, 3500);
  };

  const loadTasksAndMembers = useCallback(async () => {
    if (!workspaceId) {
      setLoading(false);
      return;
    }

    setLoading(true);
    setError(null);
    try {
      const [tasksData, membersData] = await Promise.all([
        taskService.getTasks(workspaceId),
        taskService.getWorkspaceMembers(workspaceId).catch(() => []),
      ]);

      const normalized = (Array.isArray(tasksData) ? tasksData : []).map(normalizeTask);
      setTasks(normalized);
      if (normalized.length > 0) {
        setSelectedTaskId((prevId) => prevId || normalized[0].id);
      }

      if (Array.isArray(membersData) && membersData.length > 0) {
        const membersList = membersData.map((m) => ({
          id: m.id,
          name: m.fullName || m.displayName || m.email,
          initials: m.initials || 'U',
          avatarColor: m.avatarColor || 'av-primary',
        }));
        setTeamMembers(membersList);
        setNewTaskAssignee((prev) => prev || (membersList[0].id != null ? String(membersList[0].id) : membersList[0].name));
      } else if (user) {
        setTeamMembers([
          {
            id: user.id,
            name: currentUserName,
            initials: user.initials || 'U',
            avatarColor: user.avatarColor || 'av-primary',
          },
        ]);
        setNewTaskAssignee((prev) => prev || (user.id != null ? String(user.id) : currentUserName));
      }
    } catch (err) {
      setError(err.message || 'Failed to load tasks from server.');
    } finally {
      setLoading(false);
    }
  }, [workspaceId, user, currentUserName]);

  useEffect(() => {
    let active = true;
    if (!workspaceId) {
      return;
    }

    async function fetchInitial() {
      try {
        const [tasksData, membersData] = await Promise.all([
          taskService.getTasks(workspaceId),
          taskService.getWorkspaceMembers(workspaceId).catch(() => []),
        ]);

        if (!active) return;
        const normalized = (Array.isArray(tasksData) ? tasksData : []).map(normalizeTask);
        setTasks(normalized);
        if (normalized.length > 0) {
          setSelectedTaskId((prevId) => prevId || normalized[0].id);
        }

        if (Array.isArray(membersData) && membersData.length > 0) {
          const membersList = membersData.map((m) => ({
            id: m.id,
            name: m.fullName || m.displayName || m.email,
            initials: m.initials || 'U',
            avatarColor: m.avatarColor || 'av-primary',
          }));
          setTeamMembers(membersList);
          setNewTaskAssignee((prev) => prev || (membersList[0].id != null ? String(membersList[0].id) : membersList[0].name));
        } else if (user) {
          setTeamMembers([
            {
              id: user.id,
              name: currentUserName,
              initials: user.initials || 'U',
              avatarColor: user.avatarColor || 'av-primary',
            },
          ]);
          setNewTaskAssignee((prev) => prev || (user.id != null ? String(user.id) : currentUserName));
        }
      } catch (err) {
        if (active) setError(err.message || 'Failed to load tasks from server.');
      } finally {
        if (active) setLoading(false);
      }
    }

    fetchInitial();
    return () => {
      active = false;
    };
  }, [workspaceId, user, currentUserName]);

  // Derived statistics (calculated purely from real task state)
  const pendingCount = useMemo(() => tasks.filter((t) => t.status !== 'completed').length, [tasks]);
  const extractedCount = useMemo(() => tasks.filter((t) => t.source === 'ai').length, [tasks]);
  const dueTodayCount = useMemo(
    () => tasks.filter((t) => t.status !== 'completed' && isDueToday(t.dueDate)).length,
    [tasks]
  );

  // Tab badge counts
  const allCount = tasks.length;
  const assignedMeCount = useMemo(
    () =>
      tasks.filter(
        (t) =>
          (user?.id && t.assignee?.id === user.id) ||
          t.assignee?.name?.toLowerCase() === currentUserName.toLowerCase()
      ).length,
    [tasks, user, currentUserName]
  );
  const aiCount = extractedCount;
  const completedCount = useMemo(() => tasks.filter((t) => t.status === 'completed').length, [tasks]);

  // Filter tasks based on tab, search query, assignee filter, and source filter
  const filteredTasks = useMemo(() => {
    return tasks.filter((task) => {
      // 1. Tab filter
      if (
        activeTab === 'assigned_me' &&
        !(
          (user?.id && task.assignee?.id === user.id) ||
          task.assignee?.name?.toLowerCase() === currentUserName.toLowerCase()
        )
      ) {
        return false;
      }
      if (activeTab === 'extracted' && task.source !== 'ai') {
        return false;
      }
      if (activeTab === 'completed' && task.status !== 'completed') {
        return false;
      }

      // 2. Assignee dropdown filter
      if (
        assigneeFilter !== 'all' &&
        String(task.assignee?.id ?? '') !== String(assigneeFilter) &&
        task.assignee?.name?.toLowerCase() !== String(assigneeFilter).toLowerCase()
      ) {
        return false;
      }

      // 3. Source dropdown filter
      if (sourceFilter === 'ai' && task.source !== 'ai') {
        return false;
      }
      if (sourceFilter === 'manual' && task.source !== 'manual') {
        return false;
      }

      // 4. Search query
      if (searchQuery.trim()) {
        const q = searchQuery.trim().toLowerCase();
        const matchesTitle = task.title?.toLowerCase().includes(q);
        const matchesTag = task.tag?.toLowerCase().includes(q);
        const matchesAssignee = task.assignee?.name?.toLowerCase().includes(q);
        const matchesDesc = task.description?.toLowerCase().includes(q);
        if (!matchesTitle && !matchesTag && !matchesAssignee && !matchesDesc) {
          return false;
        }
      }

      return true;
    });
  }, [tasks, activeTab, assigneeFilter, sourceFilter, searchQuery, user, currentUserName]);

  // Selected task in the inspector
  const selectedTask = useMemo(() => {
    const found = tasks.find((t) => t.id === selectedTaskId);
    if (found) return found;
    return filteredTasks[0] || tasks[0] || null;
  }, [tasks, selectedTaskId, filteredTasks]);

  // Task actions with optimistic updates and server synchronization
  const toggleTaskComplete = async (taskId) => {
    if (!workspaceId) return;
    const target = tasks.find((t) => t.id === taskId);
    if (!target) return;

    const isCurrentlyDone = target.status === 'completed';
    const nextStatus = isCurrentlyDone ? 'PENDING' : 'COMPLETED';

    const previousState = [...tasks];
    setTasks((prev) =>
      prev.map((t) => {
        if (t.id === taskId) {
          return { ...t, status: isCurrentlyDone ? 'pending' : 'completed', rawStatus: nextStatus };
        }
        return t;
      })
    );

    try {
      const updated = await taskService.updateTaskStatus(workspaceId, taskId, nextStatus);
      const normalized = normalizeTask(updated);
      setTasks((prev) => prev.map((t) => (t.id === taskId ? normalized : t)));
      showToast(`Task marked as ${isCurrentlyDone ? 'pending' : 'completed'}.`);
    } catch (err) {
      setTasks(previousState);
      showToast(err.message || 'Failed to update task status.');
    }
  };

  const deleteTask = async (taskId) => {
    if (!workspaceId) return;
    const previousState = [...tasks];
    const remaining = previousState.filter((t) => t.id !== taskId);
    setTasks(remaining);

    if (selectedTaskId === taskId) {
      setSelectedTaskId(remaining.length > 0 ? remaining[0].id : null);
    }

    try {
      await taskService.deleteTask(workspaceId, taskId);
      showToast('Task removed from workstream.');
    } catch (err) {
      setTasks(previousState);
      showToast(err.message || 'Failed to delete task.');
    }
  };

  const handleViewContext = (task) => {
    if (task.source === 'ai' && task.sourceQuote) {
      showToast(`Source [${task.sourceChannel}]: "${task.sourceQuote}" by ${task.sourceAuthor || 'Teammate'}`);
    } else {
      showToast('No chat stream context: this item was created manually.');
    }
  };

  // Task creation handler
  const handleCreateTask = async (e) => {
    e.preventDefault();
    if (!newTaskTitle.trim()) {
      setModalError('Task title is required.');
      return;
    }
    if (!workspaceId) {
      setModalError('Workspace context missing. Please re-login.');
      return;
    }

    const matchedAssignee = teamMembers.find(
      (m) =>
        m.name.toLowerCase() === newTaskAssignee.toLowerCase() ||
        String(m.id) === String(newTaskAssignee)
    );

    const cleanTag = newTaskTag.trim().startsWith('#')
      ? newTaskTag.trim()
      : `#${newTaskTag.trim() || 'workstream'}`;

    const payload = {
      title: newTaskTitle.trim(),
      description: newTaskDesc.trim() || null,
      status: 'PENDING',
      priority: newTaskPriority.toUpperCase(),
      assigneeId: matchedAssignee?.id || null,
      dueDate: newTaskDueDate || null,
      dueTime: '5:00 PM',
      channelTag: cleanTag,
      source: 'MANUAL',
    };

    setIsSubmitting(true);
    setModalError('');
    try {
      const saved = await taskService.createTask(workspaceId, payload);
      const normalized = normalizeTask(saved);

      setTasks((prev) => [normalized, ...prev]);
      setSelectedTaskId(normalized.id);
      setNewTaskTitle('');
      setNewTaskDesc('');
      setShowModal(false);
      showToast('New task added successfully.');
    } catch (err) {
      setModalError(err.message || 'Failed to create task on server.');
    } finally {
      setIsSubmitting(false);
    }
  };

  return (
    <div className="app-layout">
      <Sidebar />
      <main className="main-content">
        {/* Top Header */}
        <header className="top-header">
          <div className="header-left">
            <svg width="28" height="28" viewBox="0 0 28 28" fill="none" xmlns="http://www.w3.org/2000/svg">
              <rect x="0" y="2" width="22" height="18" rx="5" fill="var(--color-primary)" />
              <rect x="6" y="8" width="22" height="16" rx="4" fill="var(--color-secondary)" opacity="0.9" />
              <circle cx="9" cy="11" r="1.5" fill="white" />
              <circle cx="14" cy="11" r="1.5" fill="white" />
              <circle cx="19" cy="11" r="1.5" fill="white" />
            </svg>
            <span style={{ fontWeight: 600, fontSize: '1.125rem' }}>Talksy Workstream</span>
          </div>
          <div className="header-right">
            <nav className="header-nav hidden lg:flex">
              <button
                type="button"
                className={`header-nav-link ${view === 'list' ? 'active' : ''}`}
                onClick={() => setView('list')}
                style={{ background: 'none', border: 'none', cursor: 'pointer' }}
              >
                List View
              </button>
              <button
                type="button"
                className={`header-nav-link ${view === 'board' ? 'active' : ''}`}
                onClick={() => setView('board')}
                style={{ background: 'none', border: 'none', cursor: 'pointer' }}
              >
                Board
              </button>
            </nav>
            <div className="header-divider"></div>
            <button
              type="button"
              className="icon-btn"
              title="Reset all filters"
              aria-label="Reset all filters"
              onClick={() => {
                setSearchQuery('');
                setAssigneeFilter('all');
                setSourceFilter('all');
                setActiveTab('all');
                showToast('Filters cleared.');
              }}
            >
              <span className="material-symbols-outlined text-[20px]">filter_list</span>
            </button>
            <button
              type="button"
              className="icon-btn"
              title={showInspector ? 'Hide Task Inspector' : 'Show Task Inspector'}
              aria-label="Toggle inspector"
              onClick={() => setShowInspector(!showInspector)}
            >
              <span className="material-symbols-outlined text-[20px]">splitscreen_right</span>
            </button>
            <div className="header-avatar" title={currentUserName}>
              {user?.initials || 'AC'}
            </div>
          </div>
        </header>

        {/* Tasks Layout */}
        <div className="tasks-layout">
          {/* Top Velocity Banner & Live Statistics */}
          <div
            style={{
              display: 'flex',
              flexWrap: 'wrap',
              alignItems: 'center',
              justifyContent: 'space-between',
              gap: '1rem',
              background: 'var(--color-surface-container-lowest)',
              padding: '1rem',
              borderRadius: '0.75rem',
              boxShadow: '0 1px 2px rgba(0,0,0,0.06)',
            }}
          >
            <div style={{ display: 'flex', alignItems: 'center', gap: '1.5rem', flexWrap: 'wrap' }}>
              <div>
                <span
                  style={{
                    fontSize: '0.6875rem',
                    textTransform: 'uppercase',
                    letterSpacing: '0.04em',
                    color: 'var(--color-outline)',
                    display: 'block',
                    marginBottom: '2px',
                  }}
                >
                  Workspace Velocity
                </span>
                <h1 style={{ margin: 0, fontSize: '1.25rem', fontWeight: 600, letterSpacing: '-0.02em' }}>
                  Tasks & Action Items
                </h1>
              </div>

              {/* Dynamic Stats Bar */}
              <div className="stats-bar" role="region" aria-label="Task metrics">
                <div className="stat-item" title="Pending tasks">
                  <span className="stat-dot" style={{ background: 'var(--color-primary)' }}></span>
                  <span className="stat-value">{loading ? '...' : pendingCount}</span>
                  <span className="stat-label">Pending</span>
                </div>
                <div className="stat-divider"></div>
                <div className="stat-item" title="Extracted by AI">
                  <span className="stat-dot" style={{ background: 'var(--color-secondary-container)' }}></span>
                  <span className="stat-value">{loading ? '...' : extractedCount}</span>
                  <span className="stat-label">Extracted</span>
                </div>
                <div className="stat-divider"></div>
                <div className="stat-item" title="Pending tasks due today">
                  <span className="stat-dot" style={{ background: 'var(--color-error)' }}></span>
                  <span className="stat-value" style={{ color: 'var(--color-error)' }}>
                    {loading ? '...' : dueTodayCount}
                  </span>
                  <span className="stat-label">Due Today</span>
                </div>
              </div>
            </div>

            {/* View Toggle & New Task Button */}
            <div style={{ display: 'flex', alignItems: 'center', gap: '0.75rem', flexWrap: 'wrap' }}>
              <div className="view-toggle">
                <button
                  type="button"
                  className={`view-btn ${view === 'list' ? 'active' : ''}`}
                  onClick={() => setView('list')}
                >
                  <span className="material-symbols-outlined text-[16px]">view_list</span>List
                </button>
                <button
                  type="button"
                  className={`view-btn ${view === 'board' ? 'active' : ''}`}
                  onClick={() => setView('board')}
                >
                  <span className="material-symbols-outlined text-[16px]">view_kanban</span>Board
                </button>
                <button
                  type="button"
                  className="view-btn"
                  onClick={() => showToast('Calendar view scheduled for a future release.')}
                  title="Calendar View"
                >
                  <span className="material-symbols-outlined text-[16px]">calendar_today</span>Calendar
                </button>
              </div>
              <button
                type="button"
                className="btn btn-primary"
                onClick={() => {
                  setModalError('');
                  setShowModal(true);
                }}
              >
                <span className="material-symbols-outlined text-[18px]">add</span>New Task
              </button>
            </div>
          </div>

          {/* Filter Bar with Search, Dropdown Filters & Filter Tabs */}
          <div className="filter-bar">
            <div className="filter-bar-inner">
              <div className="search-input-wrap">
                <span className="material-symbols-outlined search-icon">search</span>
                <input
                  type="text"
                  placeholder="Filter tasks by summary, mentions or tags..."
                  value={searchQuery}
                  onChange={(e) => setSearchQuery(e.target.value)}
                  aria-label="Filter tasks"
                />
                {searchQuery ? (
                  <button
                    type="button"
                    onClick={() => setSearchQuery('')}
                    style={{
                      position: 'absolute',
                      right: '10px',
                      top: '7px',
                      background: 'none',
                      border: 'none',
                      cursor: 'pointer',
                      color: 'var(--color-outline)',
                    }}
                    title="Clear search"
                  >
                    <span className="material-symbols-outlined text-[16px]">close</span>
                  </button>
                ) : (
                  <kbd className="search-kbd">⌘F</kbd>
                )}
              </div>

              {/* Active Dropdown Filters */}
              <div className="filter-chips">
                <div style={{ display: 'flex', alignItems: 'center', gap: '4px' }}>
                  <label htmlFor="assignee-select" className="sr-only" style={{ display: 'none' }}>
                    Filter by assignee
                  </label>
                  <select
                    id="assignee-select"
                    className="filter-select"
                    value={assigneeFilter}
                    onChange={(e) => setAssigneeFilter(e.target.value)}
                    aria-label="Filter by assignee"
                  >
                    <option value="all">Assignee: All</option>
                    {teamMembers.map((m, idx) => (
                      <option key={m.id ?? `${m.name}-${idx}`} value={m.id != null ? String(m.id) : m.name}>
                        Assignee: {m.name}
                      </option>
                    ))}
                  </select>
                </div>

                <div style={{ display: 'flex', alignItems: 'center', gap: '4px' }}>
                  <label htmlFor="source-select" className="sr-only" style={{ display: 'none' }}>
                    Filter by source
                  </label>
                  <select
                    id="source-select"
                    className="filter-select"
                    value={sourceFilter}
                    onChange={(e) => setSourceFilter(e.target.value)}
                    aria-label="Filter by source"
                  >
                    <option value="all">Source: All</option>
                    <option value="ai">Source: AI Extracted</option>
                    <option value="manual">Source: Manual</option>
                  </select>
                </div>
              </div>
            </div>

            {/* Filter Tabs */}
            <div className="tab-row" role="tablist">
              <button
                type="button"
                role="tab"
                aria-selected={activeTab === 'all'}
                className={`tab-btn ${activeTab === 'all' ? 'active' : ''}`}
                onClick={() => setActiveTab('all')}
              >
                All Tasks<span className="tab-count">{loading ? '...' : allCount}</span>
              </button>
              <button
                type="button"
                role="tab"
                aria-selected={activeTab === 'assigned_me'}
                className={`tab-btn ${activeTab === 'assigned_me' ? 'active' : ''}`}
                onClick={() => setActiveTab('assigned_me')}
              >
                Assigned to Me<span className="tab-count">{loading ? '...' : assignedMeCount}</span>
              </button>
              <button
                type="button"
                role="tab"
                aria-selected={activeTab === 'extracted'}
                className={`tab-btn ${activeTab === 'extracted' ? 'active' : ''}`}
                onClick={() => setActiveTab('extracted')}
              >
                AI Extracted<span className="tab-count ai">{loading ? '...' : aiCount}</span>
              </button>
              <button
                type="button"
                role="tab"
                aria-selected={activeTab === 'completed'}
                className={`tab-btn ${activeTab === 'completed' ? 'active' : ''}`}
                onClick={() => setActiveTab('completed')}
              >
                Completed<span className="tab-count">{loading ? '...' : completedCount}</span>
              </button>
            </div>
          </div>

          {/* Main Grid: Task List / Board View + Inspector */}
          <div
            style={{
              display: 'grid',
              gridTemplateColumns: 'repeat(12, minmax(0, 1fr))',
              gap: '1rem',
              alignItems: 'start',
            }}
          >
            {/* Task Content Column */}
            <div
              style={{
                gridColumn: showInspector ? 'span 8' : 'span 12',
                display: 'flex',
                flexDirection: 'column',
                gap: '1rem',
              }}
            >
              {/* Loading State */}
              {loading && (
                <div
                  style={{
                    display: 'flex',
                    flexDirection: 'column',
                    alignItems: 'center',
                    justifyContent: 'center',
                    padding: '4rem 1.5rem',
                    textAlign: 'center',
                    background: 'var(--color-surface-container-lowest)',
                    borderRadius: '0.5rem',
                    border: '1px solid #E2E8F0',
                    color: 'var(--color-outline)',
                  }}
                >
                  <span
                    className="material-symbols-outlined"
                    style={{ fontSize: '36px', animation: 'spin 1s linear infinite', marginBottom: '12px' }}
                  >
                    sync
                  </span>
                  <p style={{ margin: 0, fontSize: '0.875rem' }}>Loading workspace action items...</p>
                </div>
              )}

              {/* Error State */}
              {!loading && error && (
                <div
                  style={{
                    padding: '1.25rem',
                    background: 'var(--color-error-container)',
                    color: 'var(--color-on-error-container)',
                    borderRadius: '0.5rem',
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'space-between',
                    gap: '1rem',
                  }}
                >
                  <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
                    <span className="material-symbols-outlined">error</span>
                    <span style={{ fontSize: '0.875rem' }}>{error}</span>
                  </div>
                  <button
                    className="btn btn-secondary"
                    style={{ padding: '4px 10px', fontSize: '0.8125rem' }}
                    onClick={loadTasksAndMembers}
                  >
                    Retry
                  </button>
                </div>
              )}

              {/* Empty State */}
              {!loading && !error && filteredTasks.length === 0 && (
                <div
                  style={{
                    display: 'flex',
                    flexDirection: 'column',
                    alignItems: 'center',
                    justifyContent: 'center',
                    padding: '4rem 1.5rem',
                    textAlign: 'center',
                    background: 'var(--color-surface-container-lowest)',
                    borderRadius: '0.5rem',
                    border: '1px dashed #CBD5E1',
                    color: 'var(--color-on-surface-variant)',
                  }}
                >
                  <span
                    className="material-symbols-outlined"
                    style={{ fontSize: '48px', color: 'var(--color-outline)', marginBottom: '12px' }}
                  >
                    assignment_late
                  </span>
                  <p style={{ fontWeight: 700, fontSize: '1rem', color: 'var(--color-on-surface)', margin: '0 0 4px' }}>
                    No tasks match the active filters
                  </p>
                  <p style={{ fontSize: '0.875rem', margin: '0 0 16px', maxWidth: '360px' }}>
                    Try selecting a different tab, clearing the search query, or creating a new task.
                  </p>
                  <div style={{ display: 'flex', gap: '8px' }}>
                    <button
                      type="button"
                      className="btn btn-secondary"
                      onClick={() => {
                        setActiveTab('all');
                        setSearchQuery('');
                        setAssigneeFilter('all');
                        setSourceFilter('all');
                      }}
                    >
                      Reset Filters
                    </button>
                    <button
                      type="button"
                      className="btn btn-primary"
                      onClick={() => {
                        setModalError('');
                        setShowModal(true);
                      }}
                    >
                      <span className="material-symbols-outlined text-[18px]">add</span>New Task
                    </button>
                  </div>
                </div>
              )}

              {/* LIST VIEW */}
              {!loading && !error && filteredTasks.length > 0 && view === 'list' && (
                <div className="task-section">
                  <div className="task-section-header">
                    <div className="task-section-title">
                      <span
                        className="material-symbols-outlined text-[18px]"
                        style={{ color: 'var(--color-secondary)' }}
                      >
                        bolt
                      </span>
                      <span
                        style={{
                          fontSize: '0.8125rem',
                          fontWeight: 600,
                          textTransform: 'uppercase',
                          letterSpacing: '0.04em',
                        }}
                      >
                        {activeTab === 'completed'
                          ? 'Completed Action Items'
                          : activeTab === 'extracted'
                          ? 'Extracted from Conversations'
                          : activeTab === 'assigned_me'
                          ? `Assigned to ${currentUserName}`
                          : 'Action Items'}
                      </span>
                      <span className="section-badge">{filteredTasks.length}</span>
                    </div>
                  </div>

                  <div>
                    {filteredTasks.map((task) => {
                      const isSelected = selectedTask?.id === task.id;
                      const isCompleted = task.status === 'completed';
                      const isDue = isDueToday(task.dueDate);

                      return (
                        <div
                          key={task.id}
                          className={`task-row ${isSelected ? 'selected' : ''}`}
                          onClick={() => setSelectedTaskId(task.id)}
                          role="button"
                          tabIndex={0}
                          onKeyDown={(e) => {
                            if (e.key === 'Enter' || e.key === ' ') {
                              setSelectedTaskId(task.id);
                            }
                          }}
                        >
                          <div className="task-left">
                            <input
                              type="checkbox"
                              checked={isCompleted}
                              aria-label={`Mark "${task.title}" as ${isCompleted ? 'pending' : 'completed'}`}
                              onChange={(e) => {
                                e.stopPropagation();
                                toggleTaskComplete(task.id);
                              }}
                              onClick={(e) => e.stopPropagation()}
                            />
                            <div className="task-info">
                              <div className="task-title-row">
                                <span className={`task-title ${isCompleted ? 'done' : ''}`}>{task.title}</span>
                                {task.source === 'ai' && (
                                  <span className="extracted-badge">
                                    <span className="material-symbols-outlined text-[12px]">auto_awesome</span>{' '}
                                    Extracted
                                  </span>
                                )}
                              </div>
                              <div className="task-meta">
                                <div className="task-meta-assignee">
                                  <div className={`mini-avatar ${task.assignee?.avatarColor || 'av-primary'}`}>
                                    {task.assignee?.initials || '??'}
                                  </div>
                                  <span style={{ fontWeight: 600 }}>{task.assignee?.name || 'Unassigned'}</span>
                                </div>
                                <span>•</span>
                                <span className="task-meta-tag">{task.tag}</span>
                                <span>•</span>
                                <span className={`task-due ${isDue && !isCompleted ? 'overdue' : ''}`}>
                                  <span className="material-symbols-outlined text-[14px]">
                                    {isDue && !isCompleted ? 'priority_high' : 'alarm'}
                                  </span>{' '}
                                  {task.dueLabel || task.dueDate}
                                </span>
                              </div>
                            </div>
                          </div>
                          <div className="task-right">
                            <span
                              className={`priority-badge ${
                                task.priority === 'High'
                                  ? 'priority-high'
                                  : task.priority === 'Medium'
                                  ? 'priority-medium'
                                  : 'priority-normal'
                              }`}
                            >
                              {task.priority}
                            </span>
                            <button
                              type="button"
                              className="jump-btn"
                              title="View source context"
                              aria-label="View source context"
                              onClick={(e) => {
                                e.stopPropagation();
                                handleViewContext(task);
                              }}
                            >
                              <span className="material-symbols-outlined text-[18px]">open_in_new</span>
                            </button>
                          </div>
                        </div>
                      );
                    })}
                  </div>
                </div>
              )}

              {/* BOARD VIEW */}
              {!loading && !error && filteredTasks.length > 0 && view === 'board' && (
                <div className="board-grid">
                  {/* Column 1: Pending */}
                  <div className="board-column">
                    <div className="board-column-header">
                      <span>Pending Tasks</span>
                      <span className="section-badge">
                        {filteredTasks.filter((t) => t.status !== 'completed').length}
                      </span>
                    </div>
                    <div className="board-cards">
                      {filteredTasks
                        .filter((t) => t.status !== 'completed')
                        .map((task) => {
                          const isSelected = selectedTask?.id === task.id;
                          return (
                            <div
                              key={task.id}
                              className={`board-card ${isSelected ? 'selected' : ''}`}
                              onClick={() => setSelectedTaskId(task.id)}
                            >
                              <div className="board-card-header">
                                <div style={{ display: 'flex', alignItems: 'center', gap: '8px', minWidth: 0 }}>
                                  <input
                                    type="checkbox"
                                    checked={false}
                                    aria-label={`Mark ${task.title} complete`}
                                    onChange={(e) => {
                                      e.stopPropagation();
                                      toggleTaskComplete(task.id);
                                    }}
                                    onClick={(e) => e.stopPropagation()}
                                  />
                                  <span className="task-title" style={{ fontSize: '0.8125rem' }}>
                                    {task.title}
                                  </span>
                                </div>
                                <span
                                  className={`priority-badge ${
                                    task.priority === 'High'
                                      ? 'priority-high'
                                      : task.priority === 'Medium'
                                      ? 'priority-medium'
                                      : 'priority-normal'
                                  }`}
                                >
                                  {task.priority}
                                </span>
                              </div>
                              <div className="board-card-meta">
                                <div style={{ display: 'flex', alignItems: 'center', gap: '6px' }}>
                                  <div className={`mini-avatar ${task.assignee?.avatarColor || 'av-primary'}`}>
                                    {task.assignee?.initials || '??'}
                                  </div>
                                  <span style={{ fontSize: '0.75rem', fontWeight: 600 }}>
                                    {task.assignee?.name || 'Unassigned'}
                                  </span>
                                </div>
                                <span style={{ fontSize: '0.6875rem', color: 'var(--color-outline)' }}>
                                  {task.dueLabel || task.dueDate}
                                </span>
                              </div>
                            </div>
                          );
                        })}
                      {filteredTasks.filter((t) => t.status !== 'completed').length === 0 && (
                        <p style={{ fontSize: '0.75rem', color: 'var(--color-outline)', margin: '1rem 0', textAlign: 'center' }}>
                          No pending tasks in this filter
                        </p>
                      )}
                    </div>
                  </div>

                  {/* Column 2: Completed */}
                  <div className="board-column">
                    <div className="board-column-header">
                      <span>Completed</span>
                      <span className="section-badge">
                        {filteredTasks.filter((t) => t.status === 'completed').length}
                      </span>
                    </div>
                    <div className="board-cards">
                      {filteredTasks
                        .filter((t) => t.status === 'completed')
                        .map((task) => {
                          const isSelected = selectedTask?.id === task.id;
                          return (
                            <div
                              key={task.id}
                              className={`board-card ${isSelected ? 'selected' : ''}`}
                              onClick={() => setSelectedTaskId(task.id)}
                            >
                              <div className="board-card-header">
                                <div style={{ display: 'flex', alignItems: 'center', gap: '8px', minWidth: 0 }}>
                                  <input
                                    type="checkbox"
                                    checked={true}
                                    aria-label={`Mark ${task.title} pending`}
                                    onChange={(e) => {
                                      e.stopPropagation();
                                      toggleTaskComplete(task.id);
                                    }}
                                    onClick={(e) => e.stopPropagation()}
                                  />
                                  <span className="task-title done" style={{ fontSize: '0.8125rem' }}>
                                    {task.title}
                                  </span>
                                </div>
                                <span className="priority-badge priority-normal">{task.priority}</span>
                              </div>
                              <div className="board-card-meta">
                                <div style={{ display: 'flex', alignItems: 'center', gap: '6px' }}>
                                  <div className={`mini-avatar ${task.assignee?.avatarColor || 'av-primary'}`}>
                                    {task.assignee?.initials || '??'}
                                  </div>
                                  <span style={{ fontSize: '0.75rem', fontWeight: 600 }}>
                                    {task.assignee?.name || 'Unassigned'}
                                  </span>
                                </div>
                                <span style={{ fontSize: '0.6875rem', color: '#10B981', fontWeight: 600 }}>
                                  Completed
                                </span>
                              </div>
                            </div>
                          );
                        })}
                      {filteredTasks.filter((t) => t.status === 'completed').length === 0 && (
                        <p style={{ fontSize: '0.75rem', color: 'var(--color-outline)', margin: '1rem 0', textAlign: 'center' }}>
                          No completed tasks in this view
                        </p>
                      )}
                    </div>
                  </div>
                </div>
              )}
            </div>

            {/* Task Inspector Column */}
            {showInspector && (
              <div style={{ gridColumn: 'span 4', display: 'flex', flexDirection: 'column', gap: '1rem' }}>
                <div className="inspector">
                  <div className="inspector-header">
                    <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
                      <span
                        className="material-symbols-outlined text-[20px]"
                        style={{ color: 'var(--color-primary)' }}
                      >
                        {selectedTask?.source === 'ai' ? 'smart_toy' : 'assignment'}
                      </span>
                      <h2 style={{ fontSize: '0.875rem', fontWeight: 600, margin: 0 }}>
                        {selectedTask?.source === 'ai' ? 'Task Extraction Details' : 'Task Details'}
                      </h2>
                    </div>
                    <button
                      type="button"
                      className="icon-btn"
                      onClick={() => setShowInspector(false)}
                      title="Close inspector panel"
                      aria-label="Close inspector"
                    >
                      <span className="material-symbols-outlined text-[18px]">close</span>
                    </button>
                  </div>

                  {selectedTask ? (
                    <>
                      <div>
                        <span
                          style={{
                            fontSize: '0.6875rem',
                            textTransform: 'uppercase',
                            letterSpacing: '0.04em',
                            color: 'var(--color-outline)',
                            display: 'block',
                            marginBottom: '4px',
                          }}
                        >
                          Active Item
                        </span>
                        <h3 style={{ fontSize: '1rem', fontWeight: 600, margin: 0, lineHeight: 1.3 }}>
                          {selectedTask.title}
                        </h3>
                        {selectedTask.description && (
                          <p style={{ fontSize: '0.8125rem', color: 'var(--color-on-surface-variant)', margin: '6px 0 0' }}>
                            {selectedTask.description}
                          </p>
                        )}
                      </div>

                      {/* Stream Quote Card for AI extracted tasks or manual badge */}
                      {selectedTask.source === 'ai' && selectedTask.sourceQuote ? (
                        <div className="quote-card">
                          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                            <span
                              style={{
                                display: 'flex',
                                alignItems: 'center',
                                gap: '4px',
                                fontSize: '0.6875rem',
                                textTransform: 'uppercase',
                                letterSpacing: '0.04em',
                                color: 'var(--color-tertiary)',
                                fontWeight: 600,
                              }}
                            >
                              <span className="material-symbols-outlined text-[14px]">format_quote</span>
                              Verbatim Stream Quote
                            </span>
                            <span
                              style={{
                                fontFamily: 'var(--font-mono)',
                                fontSize: '0.75rem',
                                color: 'var(--color-outline)',
                              }}
                            >
                              {selectedTask.sourceTime || 'Recent'}
                            </span>
                          </div>
                          <p
                            style={{
                              fontSize: '0.875rem',
                              fontStyle: 'italic',
                              margin: 0,
                              color: 'var(--color-on-surface)',
                            }}
                          >
                            &ldquo;{selectedTask.sourceQuote}&rdquo;
                          </p>
                          <div
                            style={{
                              display: 'flex',
                              alignItems: 'center',
                              justifyContent: 'space-between',
                              marginTop: '4px',
                            }}
                          >
                            <div
                              style={{
                                display: 'flex',
                                alignItems: 'center',
                                gap: '6px',
                                fontSize: '0.8125rem',
                              }}
                            >
                              <div
                                className={`mini-avatar ${selectedTask.assignee?.avatarColor || 'av-secondary'}`}
                                style={{ width: '20px', height: '20px', fontSize: '10px' }}
                              >
                                {selectedTask.assignee?.initials || '??'}
                              </div>
                              <span style={{ fontWeight: 600 }}>{selectedTask.sourceAuthor || 'Teammate'}</span>
                              <span style={{ color: 'var(--color-outline)', fontSize: '0.6875rem' }}>
                                in {selectedTask.sourceChannel || '#chat'}
                              </span>
                            </div>
                            <button
                              type="button"
                              onClick={() => handleViewContext(selectedTask)}
                              style={{
                                display: 'flex',
                                alignItems: 'center',
                                gap: '4px',
                                background: 'none',
                                border: 'none',
                                color: 'var(--color-primary)',
                                fontSize: '0.8125rem',
                                fontWeight: 600,
                                cursor: 'pointer',
                              }}
                            >
                              View Context
                              <span className="material-symbols-outlined text-[14px]">arrow_forward</span>
                            </button>
                          </div>
                        </div>
                      ) : (
                        <div className="quote-card">
                          <span
                            style={{
                              display: 'flex',
                              alignItems: 'center',
                              gap: '4px',
                              fontSize: '0.6875rem',
                              textTransform: 'uppercase',
                              letterSpacing: '0.04em',
                              color: 'var(--color-outline)',
                              fontWeight: 600,
                            }}
                          >
                            <span className="material-symbols-outlined text-[14px]">edit_note</span>
                            Manually Created Task
                          </span>
                          <p style={{ fontSize: '0.8125rem', margin: 0, color: 'var(--color-on-surface-variant)' }}>
                            Created within Talksy Workstream. No conversational transcript reference is attached.
                          </p>
                        </div>
                      )}

                      {/* Task Property Rows */}
                      <div style={{ display: 'flex', flexDirection: 'column', gap: '4px' }}>
                        <div className="property-row">
                          <span className="property-label">Status</span>
                          <button
                            type="button"
                            className="property-value pv-status"
                            style={{ border: 'none', cursor: 'pointer' }}
                            onClick={() => toggleTaskComplete(selectedTask.id)}
                            title="Click to toggle status"
                          >
                            <span
                              className="stat-dot"
                              style={{
                                background: selectedTask.status === 'completed' ? '#10B981' : 'var(--color-primary)',
                              }}
                            ></span>
                            {selectedTask.status === 'completed' ? 'Completed' : 'In Progress'}
                            <span className="material-symbols-outlined text-[16px] text-outline" style={{ marginLeft: '2px' }}>
                              sync
                            </span>
                          </button>
                        </div>
                        <div className="property-row">
                          <span className="property-label">Due Date</span>
                          <div className="property-value pv-date">
                            <span className="material-symbols-outlined text-[16px] text-outline">calendar_today</span>
                            {selectedTask.dueLabel || selectedTask.dueDate}
                          </div>
                        </div>
                        <div className="property-row">
                          <span className="property-label">Assignee</span>
                          <div className="property-value pv-assignee">
                            <div className={`mini-avatar ${selectedTask.assignee?.avatarColor || 'av-secondary'}`}>
                              {selectedTask.assignee?.initials || '??'}
                            </div>
                            {selectedTask.assignee?.name || 'Unassigned'}
                          </div>
                        </div>
                        <div className="property-row">
                          <span className="property-label">Channel Tag</span>
                          <div className="property-value pv-date">
                            <span className="material-symbols-outlined text-[16px] text-outline">tag</span>
                            {selectedTask.tag}
                          </div>
                        </div>
                      </div>

                      {/* Issue Tracker Sync */}
                      <div className="tracker-card">
                        <span
                          style={{
                            fontSize: '0.6875rem',
                            textTransform: 'uppercase',
                            letterSpacing: '0.04em',
                            color: 'var(--color-outline)',
                            fontWeight: 600,
                          }}
                        >
                          Issue Tracker Sync
                        </span>
                        {selectedTask.issueSync ? (
                          <div className="tracker-row">
                            <div className="tracker-item">
                              <div className="tracker-icon" style={{ color: 'var(--color-primary)' }}>
                                {selectedTask.issueSync.system[0]}
                              </div>
                              <div style={{ display: 'flex', flexDirection: 'column' }}>
                                <span style={{ fontSize: '0.8125rem', fontWeight: 600, lineHeight: 1.2 }}>
                                  {selectedTask.issueSync.system} Issue
                                </span>
                                <span style={{ fontFamily: 'var(--font-mono)', fontSize: '0.75rem', color: 'var(--color-outline)' }}>
                                  {selectedTask.issueSync.issueKey}
                                </span>
                              </div>
                            </div>
                            <span className="synced-label">
                              <span className="material-symbols-outlined text-[16px]">check_circle</span> Synced
                            </span>
                          </div>
                        ) : (
                          <div style={{ fontSize: '0.8125rem', color: 'var(--color-outline)' }}>
                            Local workstream only (no external tracker synced)
                          </div>
                        )}
                      </div>

                      {/* Actions */}
                      <div className="inspector-actions">
                        <button
                          type="button"
                          className="mark-done-btn"
                          onClick={() => toggleTaskComplete(selectedTask.id)}
                        >
                          <span className="material-symbols-outlined text-[16px]">
                            {selectedTask.status === 'completed' ? 'undo' : 'done'}
                          </span>
                          {selectedTask.status === 'completed' ? 'Mark Incomplete' : 'Mark Complete'}
                        </button>
                        <button
                          type="button"
                          className="delete-btn"
                          title="Delete task"
                          aria-label="Delete task"
                          onClick={() => deleteTask(selectedTask.id)}
                        >
                          <span className="material-symbols-outlined text-[18px]">delete</span>
                        </button>
                      </div>
                    </>
                  ) : (
                    <div style={{ textAlign: 'center', padding: '2rem 1rem', color: 'var(--color-outline)' }}>
                      <span className="material-symbols-outlined" style={{ fontSize: '36px', marginBottom: '8px' }}>
                        touch_app
                      </span>
                      <p style={{ fontSize: '0.875rem', margin: 0 }}>Select a task from the list to inspect details.</p>
                    </div>
                  )}
                </div>
              </div>
            )}
          </div>
        </div>
      </main>

      {/* New Task Modal */}
      {showModal && (
        <div
          className="modal-backdrop"
          onClick={(e) => {
            if (e.target === e.currentTarget && !isSubmitting) setShowModal(false);
          }}
        >
          <div className="modal" role="dialog" aria-modal="true" aria-labelledby="modal-title">
            <div className="modal-header">
              <h2 id="modal-title" className="modal-title">
                Create New Task
              </h2>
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
              <div
                style={{
                  background: 'var(--color-error-container)',
                  color: 'var(--color-on-error-container)',
                  padding: '8px 12px',
                  borderRadius: '0.25rem',
                  fontSize: '0.8125rem',
                  marginBottom: '10px',
                  display: 'flex',
                  alignItems: 'center',
                  gap: '6px',
                }}
              >
                <span className="material-symbols-outlined text-[16px]">error</span>
                {modalError}
              </div>
            )}

            <form className="modal-form" onSubmit={handleCreateTask}>
              <div style={{ display: 'flex', flexDirection: 'column', gap: '4px' }}>
                <label htmlFor="task-title-input" style={{ fontSize: '0.8125rem', fontWeight: 600 }}>
                  Task Title *
                </label>
                <input
                  id="task-title-input"
                  type="text"
                  className="select-input"
                  placeholder="e.g. Implement STOMP heartbeats"
                  value={newTaskTitle}
                  onChange={(e) => {
                    setNewTaskTitle(e.target.value);
                    if (modalError) setModalError('');
                  }}
                  autoFocus
                  disabled={isSubmitting}
                />
              </div>

              <div className="modal-row">
                <div style={{ display: 'flex', flexDirection: 'column', gap: '4px' }}>
                  <label htmlFor="task-assignee-input" style={{ fontSize: '0.8125rem', fontWeight: 600 }}>
                    Assignee
                  </label>
                  <select
                    id="task-assignee-input"
                    className="select-input"
                    value={newTaskAssignee}
                    onChange={(e) => setNewTaskAssignee(e.target.value)}
                    disabled={isSubmitting}
                  >
                    {teamMembers.map((m, idx) => (
                      <option key={m.id ?? `${m.name}-${idx}`} value={m.id != null ? String(m.id) : m.name}>
                        {m.name}
                      </option>
                    ))}
                  </select>
                </div>

                <div style={{ display: 'flex', flexDirection: 'column', gap: '4px' }}>
                  <label htmlFor="task-priority-input" style={{ fontSize: '0.8125rem', fontWeight: 600 }}>
                    Priority
                  </label>
                  <select
                    id="task-priority-input"
                    className="select-input"
                    value={newTaskPriority}
                    onChange={(e) => setNewTaskPriority(e.target.value)}
                    disabled={isSubmitting}
                  >
                    <option value="High">High</option>
                    <option value="Medium">Medium</option>
                    <option value="Normal">Normal</option>
                  </select>
                </div>
              </div>

              <div className="modal-row">
                <div style={{ display: 'flex', flexDirection: 'column', gap: '4px' }}>
                  <label htmlFor="task-due-input" style={{ fontSize: '0.8125rem', fontWeight: 600 }}>
                    Due Date
                  </label>
                  <input
                    id="task-due-input"
                    type="date"
                    className="select-input"
                    value={newTaskDueDate}
                    onChange={(e) => setNewTaskDueDate(e.target.value)}
                    disabled={isSubmitting}
                  />
                </div>

                <div style={{ display: 'flex', flexDirection: 'column', gap: '4px' }}>
                  <label htmlFor="task-tag-input" style={{ fontSize: '0.8125rem', fontWeight: 600 }}>
                    Channel Tag
                  </label>
                  <input
                    id="task-tag-input"
                    type="text"
                    className="select-input"
                    placeholder="#proj-auth"
                    value={newTaskTag}
                    onChange={(e) => setNewTaskTag(e.target.value)}
                    disabled={isSubmitting}
                  />
                </div>
              </div>

              <div style={{ display: 'flex', flexDirection: 'column', gap: '4px' }}>
                <label htmlFor="task-desc-input" style={{ fontSize: '0.8125rem', fontWeight: 600 }}>
                  Description / Note (Optional)
                </label>
                <textarea
                  id="task-desc-input"
                  className="select-input"
                  rows={2}
                  style={{ resize: 'vertical' }}
                  placeholder="Additional context or requirements..."
                  value={newTaskDesc}
                  onChange={(e) => setNewTaskDesc(e.target.value)}
                  disabled={isSubmitting}
                />
              </div>

              <div className="modal-actions">
                <button
                  type="submit"
                  className="btn btn-primary"
                  style={{ flex: 1, justifyContent: 'center', padding: '8px 12px' }}
                  disabled={isSubmitting}
                >
                  {isSubmitting ? 'Saving...' : 'Create Task'}
                </button>
                <button
                  type="button"
                  className="btn btn-secondary"
                  onClick={() => setShowModal(false)}
                  style={{ padding: '8px 12px' }}
                  disabled={isSubmitting}
                >
                  Cancel
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Context / Notification Toast */}
      {toastMessage && (
        <div className="toast" role="status" aria-live="polite">
          <span className="material-symbols-outlined text-[18px]">info</span>
          {toastMessage}
        </div>
      )}
    </div>
  );
}
