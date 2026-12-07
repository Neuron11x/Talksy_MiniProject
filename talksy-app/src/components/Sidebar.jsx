import { useState, useEffect } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { useAuth } from '../hooks/useAuth';
import { useRealtime } from '../hooks/useRealtime';
import TalksyLogo from './TalksyLogo';
import { directMessageService } from '../services/directMessageService';
import { notificationService } from '../services/notificationService';

const BASE_URL = (import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080').replace(/\/+$/, '');

export default function Sidebar() {
  const location = useLocation();
  const navigate = useNavigate();
  const path = location.pathname;
  const { user, switchWorkspace } = useAuth();
  const { onAnyDirectMessage, registerConversations, isUserOnline, isConnected, subscribeToNotifications } = useRealtime();
  const [conversations, setConversations] = useState([]);
  const [unreadNotifications, setUnreadNotifications] = useState(0);
  const [wsMenuOpen, setWsMenuOpen] = useState(false);
  const [wsSwitchingId, setWsSwitchingId] = useState(null);
  const [wsSwitchError, setWsSwitchError] = useState(null);

  useEffect(() => {
    let active = true;
    if (user?.id) {
      notificationService
        .getUnreadCount()
        .then((res) => {
          if (active && typeof res?.unreadCount === 'number') {
            setUnreadNotifications(res.unreadCount);
          }
        })
        .catch(() => { });
    }
    return () => { active = false; };
  }, [user?.id, path]);

  useEffect(() => {
    if (!user?.id) return undefined;
    return subscribeToNotifications(() => {
      setUnreadNotifications((c) => c + 1);
    });
  }, [user?.id, subscribeToNotifications]);

  useEffect(() => {
    let isMounted = true;
    if (user?.id) {
      directMessageService
        .listConversations()
        .then((data) => {
          if (isMounted && Array.isArray(data)) {
            setConversations(data);
          }
        })
        .catch(() => {
          // If offline or during initial boot, fail quietly without disrupting navigation
        });
    }
    return () => {
      isMounted = false;
    };
  }, [user?.id, user?.workspace?.id, path]);

  // Register conversations with STOMP client
  useEffect(() => {
    if (conversations.length > 0) {
      const unsub = registerConversations(conversations.map((c) => c.id));
      return unsub;
    }
  }, [conversations, registerConversations]);

  // Listen to real-time direct messages across all conversations
  useEffect(() => {
    const unsub = onAnyDirectMessage((incoming, convId) => {
      setConversations((prev) => {
        const isCurrentlyViewing = path === '/dm' && location.search.includes(`id=${convId}`);
        const isFromPeer = incoming.sender?.id !== user?.id;

        const exists = prev.some((c) => c.id === convId);
        if (!exists) {
          directMessageService
            .listConversations()
            .then((data) => {
              if (Array.isArray(data)) setConversations(data);
            })
            .catch(() => { });
          return prev;
        }

        return prev.map((c) => {
          if (c.id === convId) {
            const newUnread =
              !isCurrentlyViewing && isFromPeer
                ? (c.unreadCount || 0) + 1
                : c.unreadCount;
            return {
              ...c,
              lastMessage: incoming,
              unreadCount: newUnread,
            };
          }
          return c;
        });
      });
    });
    return unsub;
  }, [onAnyDirectMessage, path, location.search, user?.id]);

  return (
    <aside className="sidebar">
      <div className="sidebar-inner">
        {/* Brand + Workspace */}
        <div className="sidebar-brand">
          <div className="brand-row">
            <TalksyLogo size={28} textSize="1rem" />
            <button className="icon-btn" title="Workspace settings" onClick={() => navigate('/settings')}>
              <span className="material-symbols-outlined" style={{ fontSize: '18px' }}>settings</span>
            </button>
          </div>
          <div style={{ position: 'relative' }}>
            <button
              type="button"
              className="workspace-pill"
              style={{ width: '100%', textAlign: 'left' }}
              onClick={() => {
                setWsSwitchError(null);
                setWsMenuOpen((prev) => !prev);
              }}
              aria-expanded={wsMenuOpen}
              aria-haspopup="menu"
              title="Switch or manage workspaces"
            >
              <div style={{ display: 'flex', alignItems: 'center', gap: '6px', overflow: 'hidden' }}>
                <span className="workspace-dot"></span>
                <span className="workspace-name">{user?.workspace?.name ? `${user.workspace.name} / General` : 'Talksy Workspace'}</span>
              </div>
              <span className="material-symbols-outlined" style={{ fontSize: '16px', color: 'var(--color-on-surface-variant)' }}>
                {wsMenuOpen ? 'expand_less' : 'expand_more'}
              </span>
            </button>

            {wsMenuOpen && (
              <div
                role="menu"
                style={{
                  position: 'absolute',
                  top: 'calc(100% + 4px)',
                  left: 0,
                  right: 0,
                  background: 'var(--color-surface-container-lowest)',
                  border: '1px solid var(--color-border)',
                  borderRadius: '0.5rem',
                  boxShadow: '0 8px 24px rgba(0,0,0,0.14)',
                  padding: '6px',
                  zIndex: 80,
                  display: 'flex',
                  flexDirection: 'column',
                  gap: '2px',
                }}
              >
                <div style={{ padding: '4px 8px', fontSize: '0.6875rem', fontWeight: 600, color: 'var(--color-outline)', textTransform: 'uppercase', letterSpacing: '0.04em' }}>
                  Workspaces
                </div>
                {(Array.isArray(user?.workspaces) && user.workspaces.length > 0
                  ? user.workspaces
                  : user?.workspace
                  ? [user.workspace]
                  : []
                ).map((ws) => {
                  const isActive = Number(ws.id) === Number(user?.workspace?.id);
                  const isBusy = wsSwitchingId === ws.id;
                  return (
                    <button
                      key={ws.id}
                      type="button"
                      role="menuitem"
                      disabled={Boolean(wsSwitchingId)}
                      onClick={async () => {
                        if (isActive) {
                          setWsMenuOpen(false);
                          return;
                        }
                        setWsSwitchError(null);
                        setWsSwitchingId(ws.id);
                        try {
                          await switchWorkspace(ws.id);
                          setWsMenuOpen(false);
                          if (path.startsWith('/settings/workspace') || path.startsWith('/admin') || path.startsWith('/meetings/')) {
                            navigate('/chat');
                          }
                        } catch (err) {
                          setWsSwitchError(err.message || 'Could not switch workspace.');
                        } finally {
                          setWsSwitchingId(null);
                        }
                      }}
                      style={{
                        display: 'flex',
                        alignItems: 'center',
                        justifyContent: 'space-between',
                        gap: '6px',
                        width: '100%',
                        padding: '6px 8px',
                        borderRadius: '0.375rem',
                        border: 'none',
                        background: isActive ? 'var(--color-surface-container-high)' : 'transparent',
                        color: 'var(--color-on-surface)',
                        fontSize: '0.8125rem',
                        fontWeight: isActive ? 600 : 500,
                        cursor: 'pointer',
                        fontFamily: 'var(--font-sans)',
                        textAlign: 'left',
                      }}
                    >
                      <span style={{ overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
                        {isBusy ? `Switching to ${ws.name}...` : ws.name}
                      </span>
                      {isActive && (
                        <span className="material-symbols-outlined" style={{ fontSize: '15px', color: 'var(--color-primary)', flexShrink: 0 }}>
                          check
                        </span>
                      )}
                    </button>
                  );
                })}
                {wsSwitchError && (
                  <div style={{ padding: '4px 8px', fontSize: '0.75rem', color: 'var(--color-error)' }}>
                    {wsSwitchError}
                  </div>
                )}
                <div style={{ height: '1px', background: 'var(--color-border)', margin: '4px 0' }} />
                <button
                  type="button"
                  role="menuitem"
                  onClick={() => {
                    setWsMenuOpen(false);
                    navigate('/workspaces');
                  }}
                  style={{
                    display: 'flex',
                    alignItems: 'center',
                    gap: '6px',
                    width: '100%',
                    padding: '6px 8px',
                    borderRadius: '0.375rem',
                    border: 'none',
                    background: 'transparent',
                    color: 'var(--color-primary)',
                    fontSize: '0.75rem',
                    fontWeight: 600,
                    cursor: 'pointer',
                    fontFamily: 'var(--font-sans)',
                    textAlign: 'left',
                  }}
                >
                  <span className="material-symbols-outlined" style={{ fontSize: '15px' }}>add_circle</span>
                  <span>Create or join workspace</span>
                </button>
              </div>
            )}
          </div>
          <div className="search-box">
            <span className="material-symbols-outlined search-icon">search</span>
            <input type="text" placeholder="Search (Cmd+K)" />
            <kbd className="search-kbd">⌘K</kbd>
          </div>
        </div>

        {/* Navigation */}
        <nav className="sidebar-nav">
          <Link to="/chat" className={`nav-item ${path === '/chat' ? 'active' : ''}`}>
            <div className="nav-left">
              <span className="material-symbols-outlined" style={{ fontSize: '18px' }}>chat_bubble</span>
              <span>Chats</span>
            </div>
          </Link>
          <Link to="/groups" className={`nav-item ${path === '/groups' ? 'active' : ''}`}>
            <div className="nav-left">
              <span className="material-symbols-outlined" style={{ fontSize: '18px' }}>groups</span>
              <span>Groups</span>
            </div>
          </Link>
          <Link to="/meetings" className={`nav-item ${path.startsWith('/meetings') ? 'active' : ''}`}>
            <div className="nav-left">
              <span className="material-symbols-outlined" style={{ fontSize: '18px' }}>video_camera_front</span>
              <span>Meetings</span>
            </div>
          </Link>
          <Link to="/tasks" className={`nav-item ${path === '/tasks' ? 'active' : ''}`}>
            <div className="nav-left">
              <span className="material-symbols-outlined" style={{ fontSize: '18px' }}>check_circle</span>
              <span>Tasks</span>
            </div>
          </Link>
          <Link to="/reminders" className={`nav-item ${path === '/reminders' ? 'active' : ''}`}>
            <div className="nav-left">
              <span className="material-symbols-outlined" style={{ fontSize: '18px' }}>schedule</span>
              <span>Reminders</span>
            </div>
          </Link>
          <Link to="/notifications" className={`nav-item ${path === '/notifications' ? 'active' : ''}`}>
            <div className="nav-left">
              <span className="material-symbols-outlined" style={{ fontSize: '18px' }}>notifications</span>
              <span>Notifications</span>
            </div>
            {unreadNotifications > 0 && <span className="dm-unread">{unreadNotifications}</span>}
          </Link>
          <Link to="/settings" className={`nav-item ${path === '/settings' ? 'active' : ''}`}>
            <div className="nav-left">
              <span className="material-symbols-outlined" style={{ fontSize: '18px' }}>settings</span>
              <span>Settings</span>
            </div>
          </Link>
        </nav>

        {/* Direct Messages */}
        <div className="dm-section">
          <div className="dm-label">
            <Link to="/dm" style={{ display: 'flex', alignItems: 'center', gap: '4px', textDecoration: 'none', color: 'inherit' }}>
              <span className="material-symbols-outlined" style={{ fontSize: '14px' }}>chat</span>Direct Messages
            </Link>
            <Link to="/dm?new=true" className="icon-btn" style={{ padding: 0 }} title="New Direct Message">
              <span className="material-symbols-outlined" style={{ fontSize: '16px' }}>add</span>
            </Link>
          </div>
          <div className="dm-list">
            {conversations.length === 0 ? (
              <Link to="/dm" className="dm-item" style={{ fontSize: '0.75rem', color: 'var(--color-outline)' }}>
                <span>Start a conversation</span>
              </Link>
            ) : (
              conversations.slice(0, 8).map((conv) => {
                const peer = conv.participants?.find((p) => p.id !== user?.id) || conv.participants?.[0];
                const peerName = peer?.fullName || peer?.displayName || peer?.email || 'Direct Message';
                const peerInitials = peer?.initials || 'DM';
                const avatarStyle = peer?.avatarColor
                  ? { background: peer.avatarColor, color: '#FFFFFF' }
                  : undefined;
                const isActive = path === '/dm' && location.search.includes(`id=${conv.id}`);
                const isPeerOnline = peer?.id ? isUserOnline(peer.id) : false;

                return (
                  <Link
                    key={conv.id}
                    to={`/dm?id=${conv.id}`}
                    className={`dm-item ${isActive ? 'active' : ''}`}
                    title={`${peerName} (${isPeerOnline ? 'Online' : 'Offline'})`}
                  >
                    <div style={{ display: 'flex', alignItems: 'center', gap: '8px', minWidth: 0 }}>
                      <div className="dm-avatar-wrap">
                        {peer?.avatarUrl ? (
                          <img
                            src={`${BASE_URL}${peer.avatarUrl}`}
                            alt={peerInitials}
                            className="dm-avatar"
                            style={{ objectFit: 'cover' }}
                          />
                        ) : (
                          <div className="dm-avatar" style={avatarStyle}>
                            {peerInitials}
                          </div>
                        )}
                        <div
                          className={`status-dot ${isPeerOnline ? 'status-online' : 'status-offline'}`}
                          title={isPeerOnline ? 'Online' : 'Offline'}
                        />
                      </div>
                      <span style={{ whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis' }}>
                        {peerName}
                      </span>
                    </div>
                    {conv.unreadCount > 0 && <span className="dm-unread">{conv.unreadCount}</span>}
                  </Link>
                );
              })
            )}
          </div>
        </div>
      </div>

      {/* User Footer */}
      <div className="sidebar-footer">
        <div className="user-card">
          <div className="user-info">
            <div className="user-avatar-wrap">
              {user?.avatarUrl ? (
                <img
                  src={`${BASE_URL}${user.avatarUrl}`}
                  alt="Avatar"
                  className="user-avatar"
                  style={{ width: '32px', height: '32px', borderRadius: '50%', objectFit: 'cover' }}
                />
              ) : (
                <div
                  className="user-avatar"
                  style={user?.avatarColor ? { background: user.avatarColor, color: '#FFFFFF' } : undefined}
                >
                  {user?.initials || 'U'}
                </div>
              )}
              <div
                className={`status-dot ${isConnected ? 'status-online' : 'status-offline'}`}
                title={isConnected ? 'Online' : 'Offline'}
              />
            </div>
            <div style={{ display: 'flex', flexDirection: 'column', minWidth: 0 }}>
              <span className="user-name">{user?.fullName || user?.displayName || user?.name || user?.email || 'User'}</span>
              <span className="user-role">{user?.role || 'Member'}</span>
            </div>
          </div>
          <div className="user-actions">
            <Link to="/settings" className="icon-btn" title="Profile Settings"><span className="material-symbols-outlined" style={{ fontSize: '18px' }}>settings</span></Link>
          </div>
        </div>
      </div>
    </aside>
  );
}
