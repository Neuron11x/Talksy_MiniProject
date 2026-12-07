import { useState, useRef, useEffect, useCallback } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { useAuth } from '../hooks/useAuth';
import { useAppearance } from '../hooks/useAppearance';
import Sidebar from '../components/Sidebar';
import { apiRequest } from '../services/apiClient';
import {
  getWorkspaceMembers,
  searchUsersToAdd,
  addWorkspaceMember,
  removeWorkspaceMember,
  createInvitation,
  listInvitations,
} from '../services/workspaceService';

const BASE_URL = (import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080').replace(/\/+$/, '');

const TABS = ['Profile', 'Account & Security', 'Notifications', 'Appearance', 'Integrations', 'Workspace'];

function Toggle({ checked, onChange }) {
  return (
    <button type="button" onClick={() => onChange(!checked)} style={{
      width: '44px', height: '24px', borderRadius: '99px', border: 'none', cursor: 'pointer', padding: '2px',
      background: checked ? 'var(--color-primary)' : 'var(--color-surface-container-high)', transition: 'background 0.2s', flexShrink: 0, display: 'flex', alignItems: 'center'
    }}>
      <div style={{ width: '20px', height: '20px', borderRadius: '50%', background: 'white', transform: checked ? 'translateX(20px)' : 'translateX(0)', transition: 'transform 0.2s', boxShadow: '0 1px 3px rgba(0,0,0,0.2)' }}></div>
    </button>
  );
}

function SettingRow({ label, sub, children }) {
  return (
    <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', padding: '14px 0', borderBottom: '1px solid var(--color-border)', gap: '1rem' }}>
      <div style={{ flex: 1 }}>
        <p style={{ margin: 0, fontWeight: 600, fontSize: '0.875rem', color: 'var(--color-on-surface)' }}>{label}</p>
        {sub && <p style={{ margin: '2px 0 0', fontSize: '0.75rem', color: 'var(--color-on-surface-variant)' }}>{sub}</p>}
      </div>
      {children}
    </div>
  );
}

export default function SettingsPage({ defaultTab }) {
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const { user, logout, refreshUser } = useAuth();

  const isOwnerOrAdmin = user?.role === 'OWNER' || user?.role === 'ADMIN';

  const initialTab = defaultTab || searchParams.get('tab') || 'Profile';
  const [activeTab, setActiveTab] = useState(initialTab);
  const [signingOut, setSigningOut] = useState(false);
  const [displayName, setDisplayName] = useState(user?.fullName || user?.displayName || user?.name || 'Talksy User');
  const [bio, setBio] = useState(user?.bio || '');
  const [emailNotifs, setEmailNotifs] = useState(true);
  const [pushNotifs, setPushNotifs] = useState(true);
  const [aiExtract, setAiExtract] = useState(true);
  const { theme, setTheme, density, setDensity, fontSize, setFontSize } = useAppearance();
  const [saved, setSaved] = useState(false);
  const [saveError, setSaveError] = useState('');
  const [profileSaving, setProfileSaving] = useState(false);
  const [avatarUploading, setAvatarUploading] = useState(false);
  const [avatarError, setAvatarError] = useState('');
  const avatarFileRef = useRef(null);
  const [userStatus, setUserStatus] = useState('online');

  // Workspace tab state
  const workspaceId = user?.workspace?.id;

  const [workspaceMembers, setWorkspaceMembers] = useState([]);
  const [loadingWorkspace, setLoadingWorkspace] = useState(false);
  const [workspaceError, setWorkspaceError] = useState('');
  const [memberFilter, setMemberFilter] = useState('');

  const [invitations, setInvitations] = useState([]);
  const [creatingInvite, setCreatingInvite] = useState(false);
  const [copiedCode, setCopiedCode] = useState(false);

  const [searchUserQuery, setSearchUserQuery] = useState('');
  const [searchUserResults, setSearchUserResults] = useState([]);
  const [isSearchingUsers, setIsSearchingUsers] = useState(false);
  const [searchUserError, setSearchUserError] = useState('');

  const [workspaceSuccessMsg, setWorkspaceSuccessMsg] = useState('');
  const [workspaceActionError, setWorkspaceActionError] = useState('');
  const [actingUserId, setActingUserId] = useState(null);

  const loadWorkspaceData = useCallback(async () => {
    if (!workspaceId) return;
    setLoadingWorkspace(true);
    setWorkspaceError('');
    try {
      const [members, invites] = await Promise.all([
        getWorkspaceMembers(workspaceId),
        isOwnerOrAdmin ? listInvitations(workspaceId).catch(() => []) : Promise.resolve([]),
      ]);
      setWorkspaceMembers(Array.isArray(members) ? members : []);
      setInvitations(Array.isArray(invites) ? invites : []);
    } catch (err) {
      setWorkspaceError(err?.message || 'Failed to load workspace data');
    } finally {
      setLoadingWorkspace(false);
    }
  }, [workspaceId, isOwnerOrAdmin]);

  useEffect(() => {
    if (activeTab === 'Workspace') {
      loadWorkspaceData();
    }
  }, [activeTab, loadWorkspaceData]);

  const handleGenerateInvite = async () => {
    if (!workspaceId) return;
    setCreatingInvite(true);
    setWorkspaceActionError('');
    try {
      const inv = await createInvitation(workspaceId, { role: 'MEMBER' });
      setInvitations((prev) => [inv, ...prev]);
      const inviteUrl = `${window.location.origin}/register?invite=${inv.invitationCode}`;
      await navigator.clipboard.writeText(inviteUrl);
      setCopiedCode(true);
      setWorkspaceSuccessMsg(`Invite link created: ${inv.invitationCode} (Copied to clipboard!)`);
      setTimeout(() => {
        setCopiedCode(false);
        setWorkspaceSuccessMsg('');
      }, 3000);
    } catch (err) {
      setWorkspaceActionError(err?.message || 'Failed to create invitation');
    } finally {
      setCreatingInvite(false);
    }
  };

  const handleCopyInviteLink = async (code) => {
    const inviteUrl = `${window.location.origin}/register?invite=${code}`;
    try {
      await navigator.clipboard.writeText(inviteUrl);
      setCopiedCode(true);
      setWorkspaceSuccessMsg('Invite link copied to clipboard!');
      setTimeout(() => {
        setCopiedCode(false);
        setWorkspaceSuccessMsg('');
      }, 2500);
    } catch {
      setWorkspaceSuccessMsg(`Invite Code: ${code}`);
    }
  };

  const handleSearchUsers = async (e) => {
    e?.preventDefault();
    if (!searchUserQuery.trim() || !workspaceId) return;
    setIsSearchingUsers(true);
    setSearchUserError('');
    try {
      const results = await searchUsersToAdd(workspaceId, searchUserQuery.trim());
      setSearchUserResults(Array.isArray(results) ? results : []);
    } catch (err) {
      setSearchUserError(err?.message || 'User search failed');
    } finally {
      setIsSearchingUsers(false);
    }
  };

  const handleAddWorkspaceMember = async (targetUser) => {
    if (!workspaceId) return;
    setActingUserId(targetUser.id);
    setWorkspaceActionError('');
    try {
      await addWorkspaceMember(workspaceId, targetUser.id, 'MEMBER');
      setWorkspaceSuccessMsg(`${targetUser.fullName || targetUser.displayName || targetUser.email} added to workspace!`);
      setTimeout(() => setWorkspaceSuccessMsg(''), 3000);
      setSearchUserResults((prev) => prev.filter((u) => u.id !== targetUser.id));
      await loadWorkspaceData();
    } catch (err) {
      setWorkspaceActionError(err?.message || 'Failed to add member to workspace');
    } finally {
      setActingUserId(null);
    }
  };

  const handleRemoveWorkspaceMember = async (targetUser) => {
    if (!window.confirm(`Are you sure you want to remove ${targetUser.fullName || targetUser.email} from this workspace?`)) {
      return;
    }
    setActingUserId(targetUser.id);
    setWorkspaceActionError('');
    try {
      await removeWorkspaceMember(workspaceId, targetUser.id);
      setWorkspaceSuccessMsg(`${targetUser.fullName || targetUser.email} removed from workspace.`);
      setTimeout(() => setWorkspaceSuccessMsg(''), 3000);
      await loadWorkspaceData();
    } catch (err) {
      setWorkspaceActionError(err?.message || 'Failed to remove member');
    } finally {
      setActingUserId(null);
    }
  };

  const handleSignOut = async () => {
    setSigningOut(true);
    try {
      await logout();
    } finally {
      navigate('/login', { replace: true });
    }
  };

  const saveProfile = async () => {
    setProfileSaving(true);
    setSaveError('');
    try {
      await apiRequest('/api/users/profile', {
        method: 'PUT',
        body: JSON.stringify({
          displayName: displayName.trim(),
          fullName: displayName.trim(),
          bio: bio.trim(),
        }),
      });
      await refreshUser();
      setSaved(true);
      setTimeout(() => setSaved(false), 2500);
    } catch (err) {
      setSaveError(err?.message || 'Failed to save profile.');
    } finally {
      setProfileSaving(false);
    }
  };

  const handleAvatarFileChange = async (e) => {
    const file = e.target.files?.[0];
    if (!file) return;
    setAvatarError('');
    setAvatarUploading(true);
    try {
      const form = new FormData();
      form.append('file', file);
      await apiRequest('/api/users/profile/avatar', { method: 'POST', body: form });
      await refreshUser();
    } catch (err) {
      setAvatarError(err?.message || 'Avatar upload failed.');
    } finally {
      setAvatarUploading(false);
      if (avatarFileRef.current) avatarFileRef.current.value = '';
    }
  };

  const handleRemoveAvatar = async () => {
    setAvatarError('');
    setAvatarUploading(true);
    try {
      await apiRequest('/api/users/profile/avatar', { method: 'DELETE' });
      await refreshUser();
    } catch (err) {
      setAvatarError(err?.message || 'Failed to remove avatar.');
    } finally {
      setAvatarUploading(false);
    }
  };

  return (
    <div className="app-layout">
      <Sidebar />
      <main className="main-content" style={{ overflow: 'hidden', display: 'flex', flexDirection: 'column' }}>
        <header className="top-header">
          <div className="header-left">
            <span className="material-symbols-outlined" style={{ fontSize: '22px', color: 'var(--color-on-surface-variant)' }}>settings</span>
            <h1 style={{ margin: 0, fontSize: '1rem', fontWeight: 700 }}>Settings</h1>
          </div>
        </header>

        <div style={{ flex: 1, overflow: 'hidden', display: 'flex' }}>
          {/* Settings sidebar */}
          <div style={{ width: '220px', flexShrink: 0, borderRight: '1px solid var(--color-border)', padding: '1rem 0.5rem', overflow: 'auto', background: 'var(--color-surface-container-lowest)' }}>
            {TABS.map(tab => (
              <button key={tab} onClick={() => setActiveTab(tab)} style={{
                display: 'block', width: '100%', textAlign: 'left', padding: '8px 12px', borderRadius: '0.5rem', border: 'none', cursor: 'pointer',
                fontFamily: 'var(--font-sans)', fontSize: '0.875rem', fontWeight: activeTab === tab ? 700 : 500,
                background: activeTab === tab ? 'var(--color-surface-container)' : 'none',
                color: activeTab === tab ? 'var(--color-primary)' : 'var(--color-on-surface-variant)',
                transition: 'all 0.15s', marginBottom: '2px'
              }}>
                {tab}
              </button>
            ))}
            <div style={{ margin: '12px 0', height: '1px', background: 'var(--color-border)' }}></div>
            <button
              type="button"
              onClick={handleSignOut}
              disabled={signingOut}
              style={{ display: 'flex', alignItems: 'center', gap: '8px', width: '100%', textAlign: 'left', padding: '8px 12px', borderRadius: '0.5rem', border: 'none', cursor: signingOut ? 'not-allowed' : 'pointer', fontFamily: 'var(--font-sans)', fontSize: '0.875rem', fontWeight: 500, background: 'none', color: 'var(--color-error)', transition: 'background 0.15s' }}
              onMouseEnter={e => e.currentTarget.style.background = 'var(--color-error-container)'}
              onMouseLeave={e => e.currentTarget.style.background = 'none'}
            >
              {signingOut && <span className="material-symbols-outlined spin" style={{ fontSize: '16px' }}>progress_activity</span>}
              <span>{signingOut ? 'Signing out...' : 'Sign out'}</span>
            </button>
          </div>

          {/* Settings content */}
          <div style={{ flex: 1, overflow: 'auto', padding: '2rem', maxWidth: '680px' }}>
            {activeTab === 'Profile' && (
              <div>
                <h2 style={{ margin: '0 0 1.5rem', fontSize: '1.125rem', fontWeight: 700 }}>Profile Settings</h2>
                {/* Avatar */}
                <div style={{ display: 'flex', alignItems: 'center', gap: '1.5rem', marginBottom: '1.5rem', padding: '1.5rem', background: 'var(--color-surface-container-lowest)', borderRadius: '0.5rem', border: '1px solid var(--color-border)' }}>
                  <div style={{ position: 'relative' }}>
                    {user?.avatarUrl ? (
                      <img
                        src={`${BASE_URL}${user.avatarUrl}`}
                        alt="Avatar"
                        style={{ width: '72px', height: '72px', borderRadius: '50%', objectFit: 'cover', border: '2px solid var(--color-border)' }}
                      />
                    ) : (
                      <div style={{
                        width: '72px', height: '72px', borderRadius: '50%',
                        background: user?.avatarColor || 'var(--color-primary)',
                        color: '#FFFFFF', display: 'flex', alignItems: 'center', justifyContent: 'center',
                        fontSize: '1.5rem', fontWeight: 700
                      }}>
                        {user?.initials || 'U'}
                      </div>
                    )}
                    <button
                      onClick={() => avatarFileRef.current?.click()}
                      disabled={avatarUploading}
                      title="Change photo"
                      style={{ position: 'absolute', bottom: 0, right: 0, width: '24px', height: '24px', borderRadius: '50%', background: 'var(--color-surface-container-high)', border: '2px solid white', cursor: 'pointer', display: 'flex', alignItems: 'center', justifyContent: 'center' }}
                    >
                      <span className="material-symbols-outlined" style={{ fontSize: '14px', color: 'var(--color-on-surface)' }}>edit</span>
                    </button>
                  </div>
                  <div>
                    <p style={{ margin: '0 0 2px', fontWeight: 700, fontSize: '1rem' }}>{user?.fullName || user?.displayName || user?.name || 'Talksy User'}</p>
                    <p style={{ margin: '0 0 8px', fontSize: '0.8125rem', color: 'var(--color-on-surface-variant)' }}>{user?.email || ''}</p>
                    <div style={{ display: 'flex', gap: '6px', alignItems: 'center' }}>
                      <input ref={avatarFileRef} type="file" accept="image/jpeg,image/png,image/webp,image/gif" style={{ display: 'none' }} onChange={handleAvatarFileChange} />
                      <button className="btn btn-secondary" style={{ padding: '4px 12px', fontSize: '0.75rem' }} onClick={() => avatarFileRef.current?.click()} disabled={avatarUploading}>
                        {avatarUploading ? 'Uploading...' : 'Change Photo'}
                      </button>
                      {user?.avatarUrl && (
                        <button className="btn btn-ghost" style={{ padding: '4px 12px', fontSize: '0.75rem', color: 'var(--color-error)' }} onClick={handleRemoveAvatar} disabled={avatarUploading}>
                          Remove
                        </button>
                      )}
                    </div>
                    {avatarError && <p style={{ margin: '4px 0 0', fontSize: '0.75rem', color: 'var(--color-error)' }}>{avatarError}</p>}
                  </div>
                </div>

                <div style={{ background: 'var(--color-surface-container-lowest)', borderRadius: '0.5rem', border: '1px solid var(--color-border)', padding: '0 1.5rem' }}>
                  <SettingRow label="Display Name" sub="Shown across all workspaces">
                    <input value={displayName} onChange={e => setDisplayName(e.target.value)} style={{ padding: '6px 12px', background: 'var(--color-surface)', border: '1px solid var(--color-border)', borderRadius: '0.25rem', fontFamily: 'var(--font-sans)', fontSize: '0.875rem', outline: 'none', width: '220px' }} />
                  </SettingRow>
                  <SettingRow label="Status" sub="Your current availability">
                    <select value={userStatus} onChange={e => setUserStatus(e.target.value)} style={{ padding: '6px 12px', background: 'var(--color-surface)', border: '1px solid var(--color-border)', borderRadius: '0.25rem', fontFamily: 'var(--font-sans)', fontSize: '0.875rem', outline: 'none' }}>
                      <option value="online">🟢 Online</option>
                      <option value="away">🟡 Away</option>
                      <option value="dnd">🔴 Do not disturb</option>
                      <option value="offline">⚫ Invisible</option>
                    </select>
                  </SettingRow>
                  <SettingRow label="Bio / Status Message" sub="Up to 100 characters">
                    <input value={bio} onChange={e => setBio(e.target.value)} style={{ padding: '6px 12px', background: 'var(--color-surface)', border: '1px solid var(--color-border)', borderRadius: '0.25rem', fontFamily: 'var(--font-sans)', fontSize: '0.875rem', outline: 'none', width: '280px' }} />
                  </SettingRow>
                </div>
                <button className="btn btn-primary" style={{ marginTop: '1.5rem', padding: '8px 24px' }} onClick={saveProfile} disabled={profileSaving}>
                  {saved ? (<><span className="material-symbols-outlined" style={{ fontSize: '18px' }}>check</span> Saved!</>) : profileSaving ? 'Saving...' : 'Save Profile'}
                </button>
                {saveError && <p style={{ marginTop: '8px', fontSize: '0.8125rem', color: 'var(--color-error)' }}>{saveError}</p>}
              </div>
            )}

            {activeTab === 'Notifications' && (
              <div>
                <h2 style={{ margin: '0 0 1.5rem', fontSize: '1.125rem', fontWeight: 700 }}>Notification Preferences</h2>
                <div style={{ background: 'var(--color-surface-container-lowest)', borderRadius: '0.5rem', border: '1px solid var(--color-border)', padding: '0 1.5rem' }}>
                  <SettingRow label="Email Notifications" sub="Receive digest emails when you're offline"><Toggle checked={emailNotifs} onChange={setEmailNotifs} /></SettingRow>
                  <SettingRow label="Push Notifications" sub="Browser and mobile push alerts"><Toggle checked={pushNotifs} onChange={setPushNotifs} /></SettingRow>
                  <SettingRow label="AI Task Extraction Alerts" sub="Get notified when Talksy AI extracts a task from your conversations"><Toggle checked={aiExtract} onChange={setAiExtract} /></SettingRow>
                  <SettingRow label="Mention Notifications" sub="Always notify for @mentions">
                    <select style={{ padding: '6px 12px', background: 'var(--color-surface)', border: '1px solid var(--color-border)', borderRadius: '0.25rem', fontFamily: 'var(--font-sans)', fontSize: '0.875rem', outline: 'none' }}>
                      <option>All @mentions</option>
                      <option>Direct @me only</option>
                      <option>Never</option>
                    </select>
                  </SettingRow>
                  <SettingRow label="Quiet Hours" sub="Suppress notifications during these hours">
                    <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
                      <input type="time" defaultValue="22:00" style={{ padding: '6px 8px', border: '1px solid var(--color-border)', borderRadius: '0.25rem', fontFamily: 'var(--font-mono)', fontSize: '0.8125rem', background: 'var(--color-surface)', outline: 'none' }} />
                      <span style={{ color: 'var(--color-outline)', fontSize: '0.8125rem' }}>to</span>
                      <input type="time" defaultValue="08:00" style={{ padding: '6px 8px', border: '1px solid var(--color-border)', borderRadius: '0.25rem', fontFamily: 'var(--font-mono)', fontSize: '0.8125rem', background: 'var(--color-surface)', outline: 'none' }} />
                    </div>
                  </SettingRow>
                </div>
              </div>
            )}

            {activeTab === 'Appearance' && (
              <div>
                <h2 style={{ margin: '0 0 1.5rem', fontSize: '1.125rem', fontWeight: 700 }}>Appearance</h2>
                <div style={{ background: 'var(--color-surface-container-lowest)', borderRadius: '0.5rem', border: '1px solid var(--color-border)', padding: '0 1.5rem' }}>
                  <SettingRow label="Theme" sub="Workspace color scheme">
                    <div style={{ display: 'flex', gap: '8px' }}>
                      {['light', 'dark', 'system'].map(t => (
                        <button
                          key={t}
                          type="button"
                          onClick={() => setTheme(t)}
                          style={{
                            padding: '6px 14px',
                            borderRadius: '0.5rem',
                            border: `2px solid ${theme === t ? 'var(--color-primary)' : 'var(--color-border)'}`,
                            background: theme === t ? 'var(--color-surface-container-high)' : 'var(--color-surface)',
                            fontFamily: 'var(--font-sans)',
                            fontSize: '0.8125rem',
                            fontWeight: 600,
                            cursor: 'pointer',
                            color: theme === t ? 'var(--color-primary)' : 'var(--color-on-surface-variant)',
                            transition: 'all 0.15s',
                            textTransform: 'capitalize',
                          }}
                        >
                          {t}
                        </button>
                      ))}
                    </div>
                  </SettingRow>
                  <SettingRow label="Message Density" sub="Controls spacing between messages">
                    <div style={{ display: 'flex', gap: '8px' }}>
                      {['compact', 'comfortable', 'spacious'].map(d => (
                        <button
                          key={d}
                          type="button"
                          onClick={() => setDensity(d)}
                          style={{
                            padding: '6px 14px',
                            borderRadius: '0.5rem',
                            border: `2px solid ${density === d ? 'var(--color-primary)' : 'var(--color-border)'}`,
                            background: density === d ? 'var(--color-surface-container-high)' : 'var(--color-surface)',
                            fontFamily: 'var(--font-sans)',
                            fontSize: '0.8125rem',
                            fontWeight: 600,
                            cursor: 'pointer',
                            color: density === d ? 'var(--color-primary)' : 'var(--color-on-surface-variant)',
                            transition: 'all 0.15s',
                            textTransform: 'capitalize',
                          }}
                        >
                          {d}
                        </button>
                      ))}
                    </div>
                  </SettingRow>
                  <SettingRow label="Font Size" sub="Adjust message text size">
                    <select
                      value={fontSize}
                      onChange={(e) => setFontSize(e.target.value)}
                      style={{
                        padding: '6px 12px',
                        background: 'var(--color-surface)',
                        color: 'var(--color-on-surface)',
                        border: '1px solid var(--color-border)',
                        borderRadius: '0.25rem',
                        fontFamily: 'var(--font-sans)',
                        fontSize: '0.875rem',
                        outline: 'none',
                        cursor: 'pointer',
                      }}
                    >
                      <option value="small">Small (13px)</option>
                      <option value="default">Default (14px)</option>
                      <option value="large">Large (16px)</option>
                    </select>
                  </SettingRow>
                </div>
              </div>
            )}

            {activeTab === 'Integrations' && (
              <div>
                <h2 style={{ margin: '0 0 1.5rem', fontSize: '1.125rem', fontWeight: 700 }}>Integrations</h2>
                {[
                  { name: 'Jira Software', icon: 'J', color: 'var(--color-secondary)', desc: 'Sync tasks with Jira issues automatically.', connected: true },
                  { name: 'Linear', icon: 'L', color: 'var(--color-primary)', desc: 'Push extracted tasks to Linear issues.', connected: false },
                  { name: 'GitHub', icon: 'G', color: '#1B1F23', desc: 'Get PR and commit notifications in channels.', connected: true },
                  { name: 'Google Calendar', icon: 'Cal', color: '#4285F4', desc: 'Create calendar events from chat messages.', connected: false },
                  { name: 'Slack Import', icon: 'S', color: '#4A154B', desc: 'Import your Slack workspace history.', connected: false },
                ].map(int => (
                  <div key={int.name} style={{ display: 'flex', alignItems: 'center', gap: '1rem', padding: '1rem', marginBottom: '8px', background: 'var(--color-surface-container-lowest)', borderRadius: '0.5rem', border: '1px solid var(--color-border)' }}>
                    <div style={{ width: '40px', height: '40px', borderRadius: '0.5rem', background: int.color, color: 'white', display: 'flex', alignItems: 'center', justifyContent: 'center', fontWeight: 700, fontSize: '0.875rem', flexShrink: 0 }}>{int.icon}</div>
                    <div style={{ flex: 1 }}>
                      <p style={{ margin: 0, fontWeight: 700, fontSize: '0.875rem', color: 'var(--color-on-surface)' }}>{int.name}</p>
                      <p style={{ margin: '2px 0 0', fontSize: '0.75rem', color: 'var(--color-on-surface-variant)' }}>{int.desc}</p>
                    </div>
                    <span style={{ fontSize: '0.75rem', color: 'var(--color-outline)', background: 'var(--color-surface)', border: '1px solid var(--color-border)', padding: '4px 10px', borderRadius: '4px', fontWeight: 600 }}>
                      Coming Soon
                    </span>
                  </div>
                ))}
              </div>
            )}

            {activeTab === 'Workspace' && (
              <div style={{ display: 'flex', flexDirection: 'column', gap: '1.5rem' }}>
                {/* Workspace Header */}
                <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', paddingBottom: '1rem', borderBottom: '1px solid var(--color-border)' }}>
                  <div>
                    <h2 style={{ margin: 0, fontSize: '1.125rem', fontWeight: 700, color: 'var(--color-on-surface)' }}>
                      {user?.workspace?.name || 'Workspace Management'}
                    </h2>
                    <p style={{ margin: '2px 0 0', fontSize: '0.8125rem', color: 'var(--color-on-surface-variant)' }}>
                      Workspace URL: <code>talksy.com/{user?.workspace?.slug}</code> • Your role: <strong>{user?.role || 'MEMBER'}</strong>
                    </p>
                  </div>
                  <button
                    type="button"
                    className="btn btn-secondary"
                    onClick={loadWorkspaceData}
                    disabled={loadingWorkspace}
                    title="Refresh workspace members"
                    style={{ fontSize: '0.8125rem', display: 'flex', alignItems: 'center', gap: '4px' }}
                  >
                    <span className="material-symbols-outlined" style={{ fontSize: '16px' }}>refresh</span>
                    Refresh
                  </button>
                </div>

                {/* Status Banners */}
                {workspaceError && (
                  <div style={{ padding: '8px 12px', background: '#FEE2E2', color: '#B91C1C', borderRadius: '4px', fontSize: '0.8125rem' }}>
                    {workspaceError}
                  </div>
                )}
                {workspaceActionError && (
                  <div style={{ padding: '8px 12px', background: '#FEE2E2', color: '#B91C1C', borderRadius: '4px', fontSize: '0.8125rem' }}>
                    {workspaceActionError}
                  </div>
                )}
                {workspaceSuccessMsg && (
                  <div style={{ padding: '8px 12px', background: '#DCFCE7', color: '#15803D', borderRadius: '4px', fontSize: '0.8125rem' }}>
                    {workspaceSuccessMsg}
                  </div>
                )}

                {/* Section 1: Invitation Links / Codes */}
                <div style={{ background: 'var(--color-surface-container-lowest)', padding: '1.25rem', borderRadius: '0.5rem', border: '1px solid var(--color-border)' }}>
                  <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', marginBottom: '8px' }}>
                    <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
                      <span className="material-symbols-outlined" style={{ color: 'var(--color-primary)', fontSize: '20px' }}>link</span>
                      <h3 style={{ margin: 0, fontSize: '0.9375rem', fontWeight: 600, color: 'var(--color-on-surface)' }}>
                        Workspace Invitation Link
                      </h3>
                    </div>
                    {isOwnerOrAdmin && (
                      <button
                        type="button"
                        className="btn btn-primary"
                        onClick={handleGenerateInvite}
                        disabled={creatingInvite}
                        style={{ fontSize: '0.75rem', padding: '4px 10px', display: 'flex', alignItems: 'center', gap: '4px' }}
                      >
                        <span className="material-symbols-outlined" style={{ fontSize: '16px' }}>add_link</span>
                        {creatingInvite ? 'Generating...' : 'Generate New Link'}
                      </button>
                    )}
                  </div>
                  <p style={{ margin: '0 0 12px', fontSize: '0.8125rem', color: 'var(--color-on-surface-variant)' }}>
                    Share an invitation link with colleagues. They can register and automatically join this workspace without admin approval.
                  </p>

                  {invitations.length > 0 ? (
                    <div style={{ display: 'flex', flexDirection: 'column', gap: '6px' }}>
                      {invitations.slice(0, 3).map((inv) => (
                        <div
                          key={inv.id || inv.invitationCode}
                          style={{
                            display: 'flex',
                            alignItems: 'center',
                            justifyContent: 'space-between',
                            padding: '8px 12px',
                            background: 'var(--color-surface-container-low)',
                            borderRadius: '0.375rem',
                            gap: '8px',
                          }}
                        >
                          <div style={{ display: 'flex', alignItems: 'center', gap: '8px', minWidth: 0 }}>
                            <span style={{ fontFamily: 'monospace', fontWeight: 700, fontSize: '0.875rem', color: 'var(--color-primary)' }}>
                              {inv.invitationCode}
                            </span>
                            <span style={{ fontSize: '0.75rem', color: 'var(--color-outline)' }}>
                              ({inv.usesCount || 0} used)
                            </span>
                          </div>
                          <button
                            type="button"
                            className="btn btn-secondary"
                            onClick={() => handleCopyInviteLink(inv.invitationCode)}
                            style={{ padding: '3px 8px', fontSize: '0.75rem', display: 'flex', alignItems: 'center', gap: '4px' }}
                          >
                            <span className="material-symbols-outlined" style={{ fontSize: '14px' }}>content_copy</span>
                            {copiedCode ? 'Copied!' : 'Copy Link'}
                          </button>
                        </div>
                      ))}
                    </div>
                  ) : (
                    <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', padding: '8px 12px', background: 'var(--color-surface-container-low)', borderRadius: '0.375rem' }}>
                      <span style={{ fontSize: '0.8125rem', color: 'var(--color-outline)' }}>
                        {isOwnerOrAdmin ? 'No active invitation links.' : 'Workspace invitations are managed by workspace administrators.'}
                      </span>
                      {isOwnerOrAdmin && (
                        <button
                          type="button"
                          className="btn btn-primary"
                          onClick={handleGenerateInvite}
                          disabled={creatingInvite}
                          style={{ padding: '4px 10px', fontSize: '0.75rem' }}
                        >
                          Create Invite Link
                        </button>
                      )}
                    </div>
                  )}
                </div>

                {/* Section 2: Add Existing Users (Admins/Owners only) */}
                {isOwnerOrAdmin && (
                  <div style={{ background: 'var(--color-surface-container-lowest)', padding: '1.25rem', borderRadius: '0.5rem', border: '1px solid var(--color-border)' }}>
                    <div style={{ display: 'flex', alignItems: 'center', gap: '8px', marginBottom: '8px' }}>
                      <span className="material-symbols-outlined" style={{ color: 'var(--color-primary)', fontSize: '20px' }}>person_add</span>
                      <h3 style={{ margin: 0, fontSize: '0.9375rem', fontWeight: 600, color: 'var(--color-on-surface)' }}>
                        Add Existing Talksy User
                      </h3>
                    </div>
                    <p style={{ margin: '0 0 10px', fontSize: '0.8125rem', color: 'var(--color-on-surface-variant)' }}>
                      Search registered Talksy users by name or email who are not yet in this workspace.
                    </p>

                    <form onSubmit={handleSearchUsers} style={{ display: 'flex', gap: '8px', marginBottom: '10px' }}>
                      <input
                        type="text"
                        className="select-input"
                        placeholder="Search by name or email (e.g. Charlie, user@talksy.local)..."
                        value={searchUserQuery}
                        onChange={(e) => setSearchUserQuery(e.target.value)}
                        style={{ flex: 1, fontSize: '0.8125rem' }}
                      />
                      <button
                        type="submit"
                        className="btn btn-secondary"
                        disabled={isSearchingUsers || !searchUserQuery.trim()}
                        style={{ fontSize: '0.8125rem', display: 'flex', alignItems: 'center', gap: '4px' }}
                      >
                        <span className="material-symbols-outlined" style={{ fontSize: '16px' }}>search</span>
                        {isSearchingUsers ? 'Searching...' : 'Search'}
                      </button>
                    </form>

                    {searchUserError && (
                      <p style={{ margin: '4px 0', fontSize: '0.75rem', color: 'var(--color-error)' }}>{searchUserError}</p>
                    )}

                    {searchUserResults.length > 0 && (
                      <div style={{ display: 'flex', flexDirection: 'column', gap: '4px', border: '1px solid var(--color-border)', borderRadius: '0.375rem', padding: '6px' }}>
                        <span style={{ fontSize: '0.6875rem', fontWeight: 700, color: 'var(--color-outline)', textTransform: 'uppercase', marginBottom: '4px' }}>
                          Search Results ({searchUserResults.length})
                        </span>
                        {searchUserResults.map((u) => (
                          <div
                            key={u.id}
                            style={{
                              display: 'flex',
                              alignItems: 'center',
                              justifyContent: 'space-between',
                              padding: '6px 8px',
                              background: 'var(--color-surface-container-low)',
                              borderRadius: '0.25rem',
                            }}
                          >
                            <div style={{ display: 'flex', alignItems: 'center', gap: '8px', minWidth: 0 }}>
                              <div
                                style={{
                                  width: '28px',
                                  height: '28px',
                                  borderRadius: '50%',
                                  background: u.avatarColor || 'var(--color-primary)',
                                  color: '#FFFFFF',
                                  display: 'flex',
                                  alignItems: 'center',
                                  justifyContent: 'center',
                                  fontSize: '0.75rem',
                                  fontWeight: 700,
                                  flexShrink: 0,
                                }}
                              >
                                {u.initials || 'U'}
                              </div>
                              <div style={{ minWidth: 0 }}>
                                <p style={{ margin: 0, fontSize: '0.8125rem', fontWeight: 600 }}>
                                  {u.fullName || u.displayName || u.email}
                                </p>
                                <p style={{ margin: 0, fontSize: '0.6875rem', color: 'var(--color-outline)' }}>
                                  {u.email}
                                </p>
                              </div>
                            </div>
                            <button
                              type="button"
                              className="btn btn-primary"
                              disabled={actingUserId === u.id}
                              onClick={() => handleAddWorkspaceMember(u)}
                              style={{ padding: '3px 8px', fontSize: '0.75rem' }}
                            >
                              {actingUserId === u.id ? 'Adding...' : 'Add to Workspace'}
                            </button>
                          </div>
                        ))}
                      </div>
                    )}
                  </div>
                )}

                {/* Section 3: Current Workspace Members Directory */}
                <div style={{ background: 'var(--color-surface-container-lowest)', padding: '1.25rem', borderRadius: '0.5rem', border: '1px solid var(--color-border)' }}>
                  <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', marginBottom: '12px' }}>
                    <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
                      <span className="material-symbols-outlined" style={{ color: 'var(--color-primary)', fontSize: '20px' }}>group</span>
                      <h3 style={{ margin: 0, fontSize: '0.9375rem', fontWeight: 600, color: 'var(--color-on-surface)' }}>
                        Workspace Members ({workspaceMembers.length})
                      </h3>
                    </div>
                    <div style={{ width: '220px' }}>
                      <input
                        type="text"
                        className="select-input"
                        placeholder="Filter members..."
                        value={memberFilter}
                        onChange={(e) => setMemberFilter(e.target.value)}
                        style={{ padding: '4px 8px', fontSize: '0.75rem' }}
                      />
                    </div>
                  </div>

                  {loadingWorkspace ? (
                    <div style={{ padding: '2rem', textAlign: 'center', color: 'var(--color-outline)', fontSize: '0.8125rem' }}>
                      Loading workspace members...
                    </div>
                  ) : workspaceMembers.length === 0 ? (
                    <div style={{ padding: '2rem', textAlign: 'center', color: 'var(--color-outline)', fontSize: '0.8125rem' }}>
                      No members found in this workspace.
                    </div>
                  ) : (
                    <div style={{ display: 'flex', flexDirection: 'column', gap: '6px' }}>
                      {workspaceMembers
                        .filter((m) => {
                          if (!memberFilter.trim()) return true;
                          const q = memberFilter.toLowerCase();
                          const name = (m.fullName || m.displayName || m.email || '').toLowerCase();
                          return name.includes(q) || m.email.toLowerCase().includes(q);
                        })
                        .map((m) => {
                          const isSelf = m.id === user?.id;
                          const isOwner = m.role === 'OWNER';
                          const canRemove = isOwnerOrAdmin && !isSelf && !isOwner;

                          return (
                            <div
                              key={m.id}
                              style={{
                                display: 'flex',
                                alignItems: 'center',
                                justifyContent: 'space-between',
                                padding: '8px 12px',
                                background: 'var(--color-surface-container-low)',
                                borderRadius: '0.375rem',
                              }}
                            >
                              <div style={{ display: 'flex', alignItems: 'center', gap: '10px', minWidth: 0 }}>
                                <div
                                  style={{
                                    width: '34px',
                                    height: '34px',
                                    borderRadius: '50%',
                                    background: m.avatarColor || 'var(--color-primary)',
                                    color: '#FFFFFF',
                                    display: 'flex',
                                    alignItems: 'center',
                                    justifyContent: 'center',
                                    fontSize: '0.8125rem',
                                    fontWeight: 700,
                                    flexShrink: 0,
                                  }}
                                >
                                  {m.initials || 'U'}
                                </div>
                                <div style={{ minWidth: 0 }}>
                                  <div style={{ display: 'flex', alignItems: 'center', gap: '6px' }}>
                                    <span style={{ fontSize: '0.875rem', fontWeight: 600, color: 'var(--color-on-surface)' }}>
                                      {m.fullName || m.displayName || m.email}
                                    </span>
                                    {isSelf && (
                                      <span style={{ fontSize: '0.6875rem', color: 'var(--color-outline)' }}>(You)</span>
                                    )}
                                    {m.role && (
                                      <span
                                        style={{
                                          fontSize: '0.625rem',
                                          padding: '1px 6px',
                                          borderRadius: '4px',
                                          fontWeight: 700,
                                          background: m.role === 'OWNER' ? 'var(--color-primary)' : 'var(--color-surface-container-high)',
                                          color: m.role === 'OWNER' ? '#FFFFFF' : 'var(--color-on-surface-variant)',
                                        }}
                                      >
                                        {m.role}
                                      </span>
                                    )}
                                  </div>
                                  <p style={{ margin: '1px 0 0', fontSize: '0.75rem', color: 'var(--color-outline)' }}>
                                    {m.email}
                                  </p>
                                </div>
                              </div>

                              {canRemove && (
                                <button
                                  type="button"
                                  className="btn btn-secondary"
                                  disabled={actingUserId === m.id}
                                  onClick={() => handleRemoveWorkspaceMember(m)}
                                  style={{ padding: '3px 8px', fontSize: '0.75rem', color: 'var(--color-error)' }}
                                  title="Remove from workspace"
                                >
                                  {actingUserId === m.id ? 'Removing...' : 'Remove'}
                                </button>
                              )}
                            </div>
                          );
                        })}
                    </div>
                  )}
                </div>
              </div>
            )}

            {!['Profile', 'Notifications', 'Appearance', 'Integrations', 'Workspace'].includes(activeTab) && (
              <div style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', justifyContent: 'center', padding: '5rem', textAlign: 'center', color: 'var(--color-on-surface-variant)' }}>
                <span className="material-symbols-outlined" style={{ fontSize: '48px', color: 'var(--color-outline)', marginBottom: '12px' }}>construction</span>
                <p style={{ fontWeight: 700, fontSize: '1rem', color: 'var(--color-on-surface)', margin: '0 0 4px' }}>{activeTab} settings</p>
                <p style={{ fontSize: '0.875rem', margin: 0 }}>Coming soon in the next sprint.</p>
              </div>
            )}
          </div>
        </div>
      </main>
    </div>
  );
}
