import { useState, useEffect, useCallback } from 'react';
import { channelService } from '../services/channelService';
import { getWorkspaceMembers } from '../services/workspaceService';

export default function ChannelMembersModal({
  channel,
  workspaceId,
  isOpen,
  onClose,
  currentUser,
}) {
  const [members, setMembers] = useState([]);
  const [workspaceMembers, setWorkspaceMembers] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const [successMsg, setSuccessMsg] = useState('');
  const [searchQuery, setSearchQuery] = useState('');
  const [addSearchQuery, setAddSearchQuery] = useState('');
  const [selectedUserIdToAdd, setSelectedUserIdToAdd] = useState('');
  const [isAdding, setIsAdding] = useState(false);
  const [removingUserId, setRemovingUserId] = useState(null);
  const [showAddSection, setShowAddSection] = useState(false);

  const loadData = useCallback(async () => {
    if (!workspaceId || !channel?.id) return;
    setLoading(true);
    setError(null);
    try {
      const [chanMembers, wsMembers] = await Promise.all([
        channelService.listMembers(workspaceId, channel.id),
        getWorkspaceMembers(workspaceId),
      ]);
      setMembers(Array.isArray(chanMembers) ? chanMembers : []);
      setWorkspaceMembers(Array.isArray(wsMembers) ? wsMembers : []);
    } catch (err) {
      setError(err?.message || 'Failed to load channel members');
    } finally {
      setLoading(false);
    }
  }, [workspaceId, channel]);

  useEffect(() => {
    if (isOpen) {
      loadData();
      setSearchQuery('');
      setAddSearchQuery('');
      setSelectedUserIdToAdd('');
      setShowAddSection(false);
      setSuccessMsg('');
    }
  }, [isOpen, loadData]);

  if (!isOpen || !channel) return null;

  // Determine permissions
  const isOwnerOrAdmin = currentUser?.role === 'OWNER' || currentUser?.role === 'ADMIN';
  const isCreator = channel.createdBy?.id === currentUser?.id;
  const canManage = isOwnerOrAdmin || isCreator;

  // Eligible teammates to add: workspace members who are not yet in the channel
  const memberIdSet = new Set(members.map((m) => m.id));
  const candidateMembers = workspaceMembers.filter((wm) => !memberIdSet.has(wm.id));
  const filteredCandidates = candidateMembers.filter((m) => {
    if (!addSearchQuery.trim()) return true;
    const q = addSearchQuery.toLowerCase();
    const name = (m.fullName || m.displayName || m.email || '').toLowerCase();
    return name.includes(q) || m.email.toLowerCase().includes(q);
  });

  // Filter current channel members
  const filteredMembers = members.filter((m) => {
    if (!searchQuery.trim()) return true;
    const q = searchQuery.toLowerCase();
    const name = (m.fullName || m.displayName || m.email || '').toLowerCase();
    return name.includes(q) || m.email.toLowerCase().includes(q);
  });

  const handleAddMember = async (userId) => {
    const targetId = userId || selectedUserIdToAdd;
    if (!targetId) return;
    setIsAdding(true);
    setError(null);
    setSuccessMsg('');
    try {
      await channelService.addMember(workspaceId, channel.id, Number(targetId));
      setSuccessMsg('Member added successfully');
      setSelectedUserIdToAdd('');
      setTimeout(() => setSuccessMsg(''), 2500);
      await loadData();
    } catch (err) {
      setError(err?.message || 'Failed to add member to channel');
    } finally {
      setIsAdding(false);
    }
  };

  const handleRemoveMember = async (userId) => {
    if (!window.confirm('Are you sure you want to remove this member from the channel?')) {
      return;
    }
    setRemovingUserId(userId);
    setError(null);
    setSuccessMsg('');
    try {
      await channelService.removeMember(workspaceId, channel.id, userId);
      setSuccessMsg('Member removed from channel');
      setTimeout(() => setSuccessMsg(''), 2500);
      await loadData();
    } catch (err) {
      setError(err?.message || 'Failed to remove member');
    } finally {
      setRemovingUserId(null);
    }
  };

  return (
    <div
      className="modal-backdrop"
      onClick={(e) => {
        if (e.target === e.currentTarget) onClose();
      }}
    >
      <div className="modal" style={{ maxWidth: '520px', width: '100%', maxHeight: '85vh', display: 'flex', flexDirection: 'column' }}>
        {/* Header */}
        <div className="modal-header" style={{ marginBottom: '12px' }}>
          <div>
            <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
              <span className="material-symbols-outlined" style={{ fontSize: '20px', color: 'var(--color-primary)' }}>
                {channel.isPrivate ? 'lock' : 'tag'}
              </span>
              <h2 className="modal-title" style={{ margin: 0 }}>
                {channel.name}
              </h2>
              <span
                style={{
                  fontSize: '0.6875rem',
                  padding: '2px 8px',
                  borderRadius: '99px',
                  fontWeight: 600,
                  background: channel.isPrivate ? 'var(--color-surface-container-high)' : 'var(--color-primary-fixed)',
                  color: channel.isPrivate ? 'var(--color-on-surface-variant)' : 'var(--color-primary)',
                }}
              >
                {channel.isPrivate ? 'Private Channel' : 'Public Channel'}
              </span>
            </div>
            <p style={{ margin: '4px 0 0', fontSize: '0.75rem', color: 'var(--color-on-surface-variant)' }}>
              {members.length} {members.length === 1 ? 'member' : 'members'} • {channel.topic || 'No topic'}
            </p>
          </div>
          <button className="icon-btn" onClick={onClose} title="Close">
            <span className="material-symbols-outlined">close</span>
          </button>
        </div>

        {/* Feedback Alerts */}
        {error && (
          <div style={{ padding: '8px 12px', background: '#FEE2E2', color: '#B91C1C', borderRadius: '4px', fontSize: '0.8125rem', marginBottom: '10px' }}>
            {error}
          </div>
        )}
        {successMsg && (
          <div style={{ padding: '8px 12px', background: '#DCFCE7', color: '#15803D', borderRadius: '4px', fontSize: '0.8125rem', marginBottom: '10px' }}>
            {successMsg}
          </div>
        )}

        {/* Manage / Add Section for Admins & Creators */}
        {canManage && (
          <div style={{ marginBottom: '14px', borderBottom: '1px solid var(--color-border)', paddingBottom: '12px' }}>
            {!showAddSection ? (
              <button
                type="button"
                className="btn btn-secondary"
                onClick={() => setShowAddSection(true)}
                style={{ width: '100%', justifyContent: 'center', gap: '6px', fontSize: '0.8125rem' }}
              >
                <span className="material-symbols-outlined" style={{ fontSize: '18px' }}>person_add</span>
                Add Members to #{channel.name}
              </button>
            ) : (
              <div style={{ background: 'var(--color-surface-container-low)', padding: '12px', borderRadius: '0.5rem' }}>
                <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', marginBottom: '8px' }}>
                  <span style={{ fontSize: '0.8125rem', fontWeight: 600, color: 'var(--color-on-surface)' }}>
                    Add Teammates from Workspace
                  </span>
                  <button
                    type="button"
                    onClick={() => setShowAddSection(false)}
                    style={{ background: 'none', border: 'none', cursor: 'pointer', fontSize: '0.75rem', color: 'var(--color-outline)' }}
                  >
                    Cancel
                  </button>
                </div>

                {candidateMembers.length === 0 ? (
                  <p style={{ margin: 0, fontSize: '0.8125rem', color: 'var(--color-outline)' }}>
                    All workspace members are already in this channel.
                  </p>
                ) : (
                  <>
                    <input
                      type="text"
                      className="select-input"
                      placeholder="Filter teammates to add..."
                      value={addSearchQuery}
                      onChange={(e) => setAddSearchQuery(e.target.value)}
                      style={{ marginBottom: '8px', padding: '6px 10px', fontSize: '0.8125rem' }}
                    />
                    <div style={{ maxHeight: '140px', overflowY: 'auto', display: 'flex', flexDirection: 'column', gap: '4px' }}>
                      {filteredCandidates.map((cand) => (
                        <div
                          key={cand.id}
                          style={{
                            display: 'flex',
                            alignItems: 'center',
                            justifyContent: 'space-between',
                            padding: '6px 8px',
                            borderRadius: '0.375rem',
                            background: 'var(--color-surface-container-lowest)',
                          }}
                        >
                          <div style={{ display: 'flex', alignItems: 'center', gap: '8px', minWidth: 0 }}>
                            <div
                              style={{
                                width: '28px',
                                height: '28px',
                                borderRadius: '50%',
                                background: cand.avatarColor || 'var(--color-primary)',
                                color: '#FFFFFF',
                                display: 'flex',
                                alignItems: 'center',
                                justifyContent: 'center',
                                fontSize: '0.75rem',
                                fontWeight: 700,
                                flexShrink: 0,
                              }}
                            >
                              {cand.initials || 'U'}
                            </div>
                            <div style={{ overflow: 'hidden' }}>
                              <p style={{ margin: 0, fontSize: '0.8125rem', fontWeight: 600, overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
                                {cand.fullName || cand.displayName || cand.email}
                              </p>
                              <p style={{ margin: 0, fontSize: '0.6875rem', color: 'var(--color-outline)', overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
                                {cand.email}
                              </p>
                            </div>
                          </div>
                          <button
                            type="button"
                            className="btn btn-primary"
                            style={{ padding: '3px 8px', fontSize: '0.75rem' }}
                            disabled={isAdding}
                            onClick={() => handleAddMember(cand.id)}
                          >
                            Add
                          </button>
                        </div>
                      ))}
                    </div>
                  </>
                )}
              </div>
            )}
          </div>
        )}

        {/* Search Members List */}
        <div style={{ marginBottom: '10px' }}>
          <div style={{ position: 'relative' }}>
            <span
              className="material-symbols-outlined"
              style={{ position: 'absolute', left: '10px', top: '50%', transform: 'translateY(-50%)', fontSize: '18px', color: 'var(--color-outline)' }}
            >
              search
            </span>
            <input
              type="text"
              className="select-input"
              placeholder="Search channel members..."
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              style={{ paddingLeft: '34px', fontSize: '0.8125rem' }}
            />
          </div>
        </div>

        {/* Members Directory */}
        <div style={{ flex: 1, overflowY: 'auto', maxHeight: '320px', display: 'flex', flexDirection: 'column', gap: '6px' }}>
          {loading ? (
            <div style={{ padding: '2rem', textAlign: 'center', color: 'var(--color-outline)', fontSize: '0.875rem' }}>
              Loading channel members...
            </div>
          ) : filteredMembers.length === 0 ? (
            <div style={{ padding: '2rem', textAlign: 'center', color: 'var(--color-outline)', fontSize: '0.875rem' }}>
              {searchQuery ? 'No members match your search.' : 'No members in this channel.'}
            </div>
          ) : (
            filteredMembers.map((m) => {
              const isSelf = m.id === currentUser?.id;
              const isChanCreator = channel.createdBy?.id === m.id;
              const isMemberOwner = m.role === 'OWNER';
              const canRemove = canManage && !isSelf && !isChanCreator && !isMemberOwner;

              return (
                <div
                  key={m.id}
                  style={{
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'space-between',
                    padding: '8px 10px',
                    borderRadius: '0.5rem',
                    background: 'var(--color-surface-container-low)',
                    gap: '10px',
                  }}
                >
                  <div style={{ display: 'flex', alignItems: 'center', gap: '10px', minWidth: 0, flex: 1 }}>
                    <div
                      style={{
                        width: '36px',
                        height: '36px',
                        borderRadius: '50%',
                        background: m.avatarColor || 'var(--color-primary)',
                        color: '#FFFFFF',
                        display: 'flex',
                        alignItems: 'center',
                        justifyContent: 'center',
                        fontWeight: 700,
                        fontSize: '0.875rem',
                        flexShrink: 0,
                      }}
                    >
                      {m.initials || 'U'}
                    </div>
                    <div style={{ minWidth: 0, flex: 1 }}>
                      <div style={{ display: 'flex', alignItems: 'center', gap: '6px', flexWrap: 'wrap' }}>
                        <span style={{ fontSize: '0.875rem', fontWeight: 600, color: 'var(--color-on-surface)' }}>
                          {m.fullName || m.displayName || m.email}
                        </span>
                        {isSelf && (
                          <span style={{ fontSize: '0.6875rem', color: 'var(--color-outline)', fontWeight: 500 }}>(You)</span>
                        )}
                        {isChanCreator && (
                          <span
                            style={{
                              fontSize: '0.625rem',
                              padding: '1px 6px',
                              borderRadius: '4px',
                              fontWeight: 700,
                              background: 'var(--color-tertiary-container, #e0f2fe)',
                              color: 'var(--color-on-tertiary-container, #0369a1)',
                            }}
                          >
                            Creator
                          </span>
                        )}
                        {m.role && (
                          <span
                            style={{
                              fontSize: '0.625rem',
                              padding: '1px 6px',
                              borderRadius: '4px',
                              fontWeight: 700,
                              background: m.role === 'OWNER' ? 'var(--color-primary-container, #dbeafe)' : 'var(--color-surface-container-high)',
                              color: m.role === 'OWNER' ? 'var(--color-primary)' : 'var(--color-on-surface-variant)',
                            }}
                          >
                            {m.role}
                          </span>
                        )}
                      </div>
                      <p style={{ margin: '2px 0 0', fontSize: '0.75rem', color: 'var(--color-outline)', overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
                        {m.email}
                      </p>
                    </div>
                  </div>

                  {canRemove && (
                    <button
                      type="button"
                      className="btn btn-secondary"
                      style={{ padding: '3px 8px', fontSize: '0.75rem', color: 'var(--color-error)' }}
                      disabled={removingUserId === m.id}
                      onClick={() => handleRemoveMember(m.id)}
                      title="Remove from channel"
                    >
                      {removingUserId === m.id ? 'Removing...' : 'Remove'}
                    </button>
                  )}
                </div>
              );
            })
          )}
        </div>

        {/* Footer */}
        <div className="modal-actions" style={{ marginTop: '14px', justifyContent: 'flex-end' }}>
          <button type="button" className="btn btn-secondary" onClick={onClose}>
            Close
          </button>
        </div>
      </div>
    </div>
  );
}
