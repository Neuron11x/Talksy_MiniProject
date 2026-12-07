import { Fragment, useState, useEffect, useRef, useCallback, useMemo } from 'react';
import { useNavigate, useLocation } from 'react-router-dom';
import Sidebar from '../components/Sidebar';
import ConnectionStatusBadge from '../components/ConnectionStatusBadge';
import ActionSuggestionCard from '../components/ActionSuggestionCard';
import ConversationSummaryPanel from '../components/ConversationSummaryPanel';
import { insightService } from '../services/insightService';
import { useAuth } from '../hooks/useAuth';
import { useRealtime } from '../hooks/useRealtime';
import { useTypingIndicator } from '../hooks/useTypingIndicator';
import { useConversationActionSuggestions } from '../hooks/useConversationActionSuggestions';
import { channelService } from '../services/channelService';
import { getWorkspaceMembers } from '../services/workspaceService';
import ChannelMembersModal from '../components/ChannelMembersModal';
import { formatTime } from '../utils/chatUtils';
import { groupSuggestionsByAnchor, jumpToConversationMessage } from '../utils/suggestionAnchor';
import { apiRequest } from '../services/apiClient';

const BASE_URL = (import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080').replace(/\/+$/, '');

const EMOJI_LIST = ['😀', '😂', '😍', '🥳', '😎', '🤔', '👍', '👏', '🙌', '💀', '❤️', '🔥', '✅', '⚡', '🚀', '💡', '📌', '⚠️', '🎉'];
function SimpleEmojiPicker({ onSelect, onClose }) {
  return (
    <div style={{ position: 'absolute', bottom: '100%', left: 0, background: 'var(--color-surface-container-lowest)', border: '1px solid var(--color-border)', borderRadius: '0.5rem', padding: '8px', display: 'flex', flexWrap: 'wrap', gap: '4px', width: '220px', boxShadow: '0 4px 16px rgba(0,0,0,0.2)', zIndex: 100 }}>
      {EMOJI_LIST.map(e => (
        <button key={e} onClick={() => { onSelect(e); onClose(); }} style={{ background: 'none', border: 'none', cursor: 'pointer', fontSize: '20px', padding: '2px', borderRadius: '4px', lineHeight: 1 }} title={e}>{e}</button>
      ))}
    </div>
  );
}

const categories = ['All', 'Public', 'Private'];

export default function GroupsPage() {
  const { user } = useAuth();
  const {
    subscribeToChannel,
    sendChannelMessage,
    isConnected,
    subscribeToChannelTyping,
    sendChannelTyping,
  } = useRealtime();
  const workspaceId = user?.workspace?.id;
  const navigate = useNavigate();
  const location = useLocation();

  const [channels, setChannels] = useState([]);
  const [activeCategory, setActiveCategory] = useState('All');
  const [activeChannel, setActiveChannel] = useState(null);
  const [searchQuery, setSearchQuery] = useState('');
  const [loadingChannels, setLoadingChannels] = useState(true);
  const [channelsError, setChannelsError] = useState(null);

  const [messages, setMessages] = useState([]);
  const [loadingMessages, setLoadingMessages] = useState(false);
  const [messagesError, setMessagesError] = useState(null);
  const [chatInput, setChatInput] = useState('');
  const [isSending, setIsSending] = useState(false);
  const [sendError, setSendError] = useState(null);

  // Attachment + emoji state
  const [pendingAttachment, setPendingAttachment] = useState(null);
  const [attachmentUploading, setAttachmentUploading] = useState(false);
  const [attachmentError, setAttachmentError] = useState(null);
  const [showEmojiPicker, setShowEmojiPicker] = useState(false);
  const fileInputRef = useRef(null);

  // Modal state
  const [showNewChannel, setShowNewChannel] = useState(false);
  const [newChannelName, setNewChannelName] = useState('');
  const [newChannelTopic, setNewChannelTopic] = useState('');
  const [newChannelPrivate, setNewChannelPrivate] = useState(false);
  const [workspaceMembers, setWorkspaceMembers] = useState([]);
  const [selectedMemberIds, setSelectedMemberIds] = useState(new Set());
  const [memberSearch, setMemberSearch] = useState('');
  const [createError, setCreateError] = useState(null);
  const [isCreating, setIsCreating] = useState(false);

  // Channel members modal
  const [showMembersModal, setShowMembersModal] = useState(false);

  // Load workspace members (also used for suggestion edit controls & channel modal)
  const [allWorkspaceMembers, setAllWorkspaceMembers] = useState([]);
  useEffect(() => {
    if (!workspaceId) return;
    getWorkspaceMembers(workspaceId)
      .then((members) => {
        const list = Array.isArray(members) ? members : [];
        setAllWorkspaceMembers(list);
        setWorkspaceMembers(list.filter((m) => m.id !== user?.id));
      })
      .catch(() => { });
  }, [workspaceId, user?.id]);

  const streamRef = useRef(null);
  const [showSummaryPanel, setShowSummaryPanel] = useState(false);
  const [summaryData, setSummaryData] = useState(null);
  const [summaryLoading, setSummaryLoading] = useState(false);
  const [summaryError, setSummaryError] = useState(null);
  const [summaryStale, setSummaryStale] = useState(false);

  const handleLoadGroupSummary = useCallback(async () => {
    if (!workspaceId || !activeChannel?.id) return;
    setSummaryLoading(true);
    setSummaryError(null);
    try {
      const data = await insightService.generateChannelConversationSummary(workspaceId, activeChannel.id);
      setSummaryData(data || null);
      setSummaryStale(false);
    } catch (err) {
      setSummaryError(err.message || 'Failed to generate summary');
    } finally {
      setSummaryLoading(false);
    }
  }, [workspaceId, activeChannel?.id]);

  const {
    suggestions: groupSuggestions,
    inFlightIds: groupSuggestionInFlightIds,
    errorsById: groupSuggestionErrors,
    updateSuggestion: updateGroupSuggestion,
    acceptSuggestion: acceptGroupSuggestion,
    rejectSuggestion: rejectGroupSuggestion,
  } = useConversationActionSuggestions({
    mode: 'channel',
    workspaceId,
    channelId: activeChannel?.id,
  });

  const { byMessageId: groupSuggestionsByMsgId, unanchored: groupUnanchoredSuggestions } = useMemo(
    () => groupSuggestionsByAnchor(groupSuggestions, messages),
    [groupSuggestions, messages]
  );

  // Typing indicator hook for the active channel
  const {
    isAnyoneTyping,
    typingLabel,
    notifyTyping,
    stopTypingImmediately,
  } = useTypingIndicator({
    conversationId: activeChannel?.id,
    subscribeTyping: useCallback(
      (channelId, cb) => subscribeToChannelTyping(workspaceId, channelId, cb),
      [subscribeToChannelTyping, workspaceId]
    ),
    sendTyping: useCallback(
      (channelId, isTyping) => sendChannelTyping(workspaceId, channelId, isTyping),
      [sendChannelTyping, workspaceId]
    ),
    currentUserId: user?.id,
  });

  // Load channels for the workspace
  useEffect(() => {
    let active = true;
    if (!workspaceId) {
      return;
    }

    const params = new URLSearchParams(location.search);
    const channelIdFromUrl = params.get('channelId');

    async function initChannels() {
      try {
        const data = await channelService.listChannels(workspaceId);
        if (!active) return;
        const list = Array.isArray(data) ? data : [];
        setChannels(list);

        if (list.length > 0) {
          const found = channelIdFromUrl
            ? list.find((c) => String(c.id) === String(channelIdFromUrl))
            : null;
          setActiveChannel((prev) => found || (prev && list.find((c) => c.id === prev.id)) || list[0]);
        } else {
          setActiveChannel(null);
        }
      } catch (err) {
        if (active) setChannelsError(err.message || 'Failed to load channels');
      } finally {
        if (active) setLoadingChannels(false);
      }
    }

    initChannels();
    return () => {
      active = false;
    };
  }, [workspaceId, location.search]);

  // Load messages whenever activeChannel changes
  useEffect(() => {
    let active = true;
    if (!workspaceId || !activeChannel?.id) {
      return;
    }

    async function initMessages() {
      try {
        const data = await channelService.getMessages(workspaceId, activeChannel.id);
        if (!active) return;
        setMessages(Array.isArray(data) ? data : []);
      } catch (err) {
        if (active) setMessagesError(err.message || 'Failed to load messages');
      } finally {
        if (active) setLoadingMessages(false);
      }
    }

    initMessages();
    return () => {
      active = false;
    };
  }, [workspaceId, activeChannel?.id]);

  // Real-time STOMP subscription for the selected channel
  useEffect(() => {
    setSummaryData(null);
    setSummaryError(null);
    setSummaryStale(false);
    if (!workspaceId || !activeChannel?.id) return;
    const currentChannelId = activeChannel.id;
    const unsub = subscribeToChannel(workspaceId, currentChannelId, (incoming) => {
      if (activeChannel?.id !== currentChannelId) return;
      setMessages((prev) => {
        if (prev.some((m) => m.id === incoming.id)) return prev;
        return [...prev, incoming];
      });
      setSummaryStale(true);
    });
    return () => {
      unsub();
    };
  }, [workspaceId, activeChannel?.id, subscribeToChannel]);

  // Reconcile messages on reconnect
  const prevConnectedRef = useRef(isConnected);
  useEffect(() => {
    if (!prevConnectedRef.current && isConnected && workspaceId && activeChannel?.id) {
      channelService
        .getMessages(workspaceId, activeChannel.id)
        .then((data) => {
          if (Array.isArray(data)) {
            setMessages((prev) => {
              const map = new Map();
              prev.forEach((m) => map.set(m.id, m));
              data.forEach((m) => map.set(m.id, m));
              return Array.from(map.values()).sort(
                (a, b) => new Date(a.createdAt || 0) - new Date(b.createdAt || 0)
              );
            });
          }
        })
        .catch(() => { });
    }
    prevConnectedRef.current = isConnected;
  }, [isConnected, workspaceId, activeChannel?.id]);

  const reloadChannels = useCallback(async () => {
    if (!workspaceId) return;
    setLoadingChannels(true);
    setChannelsError(null);
    try {
      const data = await channelService.listChannels(workspaceId);
      const list = Array.isArray(data) ? data : [];
      setChannels(list);
      if (list.length > 0) {
        setActiveChannel((prev) => (prev && list.find((c) => c.id === prev.id)) || list[0]);
      } else {
        setActiveChannel(null);
      }
    } catch (err) {
      setChannelsError(err.message || 'Failed to load channels');
    } finally {
      setLoadingChannels(false);
    }
  }, [workspaceId]);

  const reloadMessages = useCallback(async () => {
    if (!workspaceId || !activeChannel?.id) return;
    setLoadingMessages(true);
    setMessagesError(null);
    try {
      const data = await channelService.getMessages(workspaceId, activeChannel.id);
      setMessages(Array.isArray(data) ? data : []);
    } catch (err) {
      setMessagesError(err.message || 'Failed to load messages');
    } finally {
      setLoadingMessages(false);
    }
  }, [workspaceId, activeChannel]);

  // Auto-scroll messages to bottom
  useEffect(() => {
    if (streamRef.current) {
      streamRef.current.scrollTop = streamRef.current.scrollHeight;
    }
  }, [messages]);

  // Send message via real-time STOMP transport
  const handleSend = async () => {
    const text = chatInput.trim();
    if (!text && !pendingAttachment) return;
    if (isSending || !activeChannel?.id || !workspaceId) return;

    stopTypingImmediately();
    setIsSending(true);
    setSendError(null);
    try {
      await sendChannelMessage(workspaceId, activeChannel.id, text || (pendingAttachment?.name ?? ''), pendingAttachment ? {
        attachmentUrl: pendingAttachment.url,
        attachmentName: pendingAttachment.name,
        attachmentType: pendingAttachment.type,
        attachmentSize: pendingAttachment.size,
      } : undefined);
      setChatInput('');
      setPendingAttachment(null);
      setAttachmentError(null);
    } catch (err) {
      setSendError(err.message || 'Failed to send message. Please try again.');
    } finally {
      setIsSending(false);
    }
  };

  const handleFileSelect = async (e) => {
    const file = e.target.files?.[0];
    if (!file || !workspaceId || !activeChannel?.id) return;
    setAttachmentError(null);
    setAttachmentUploading(true);
    try {
      const form = new FormData();
      form.append('file', file);
      const result = await apiRequest(
        `/api/workspaces/${workspaceId}/channels/${activeChannel.id}/attachments`,
        { method: 'POST', body: form }
      );
      setPendingAttachment({
        url: result.downloadUrl,
        name: result.originalFilename,
        type: result.contentType,
        size: result.fileSize,
      });
    } catch (err) {
      setAttachmentError(err?.message || 'File upload failed.');
    } finally {
      setAttachmentUploading(false);
      if (fileInputRef.current) fileInputRef.current.value = '';
    }
  };

  const handleKeyDown = (e) => {
    if (e.key === 'Enter' && !e.shiftKey) {
      e.preventDefault();
      handleSend();
    }
  };

  // Create Channel
  const handleCreateChannel = async (e) => {
    e.preventDefault();
    const cleanName = newChannelName.trim().toLowerCase().replace(/\s+/g, '-');
    if (!cleanName) {
      setCreateError('Channel name is required');
      return;
    }
    if (!workspaceId) {
      setCreateError('No active workspace found');
      return;
    }

    setIsCreating(true);
    setCreateError(null);
    try {
      const created = await channelService.createChannel(workspaceId, {
        name: cleanName,
        topic: newChannelTopic.trim() || undefined,
        isPrivate: newChannelPrivate,
        memberIds: Array.from(selectedMemberIds).map(Number),
      });

      setChannels((prev) => [...prev, created]);
      setActiveChannel(created);
      setShowNewChannel(false);
      setNewChannelName('');
      setNewChannelTopic('');
      setNewChannelPrivate(false);
      setSelectedMemberIds(new Set());
      setMemberSearch('');
    } catch (err) {
      setCreateError(err.message || 'Failed to create channel');
    } finally {
      setIsCreating(false);
    }
  };

  // Filter channels
  const filteredChannels = channels.filter((ch) => {
    const matchesCategory =
      activeCategory === 'All'
        ? true
        : activeCategory === 'Private'
          ? ch.isPrivate === true
          : ch.isPrivate !== true;

    const matchesSearch =
      !searchQuery.trim() ||
      ch.name.toLowerCase().includes(searchQuery.toLowerCase()) ||
      (ch.topic && ch.topic.toLowerCase().includes(searchQuery.toLowerCase()));

    return matchesCategory && matchesSearch;
  });

  return (
    <div className="app-layout">
      <Sidebar />
      <main className="main-content groups-layout">
        {/* Channel Browser Panel */}
        <div className="groups-channel-list">
          <div style={{ padding: '1rem', borderBottom: '1px solid #E2E8F0', display: 'flex', flexDirection: 'column', gap: '10px' }}>
            <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
              <h1 style={{ margin: 0, fontSize: '1rem', fontWeight: 700, color: 'var(--color-on-surface)' }}>
                Groups & Channels
              </h1>
              <button
                className="btn btn-primary"
                style={{ padding: '4px 10px', fontSize: '0.75rem', gap: '4px' }}
                onClick={() => {
                  setCreateError(null);
                  setShowNewChannel(true);
                }}
              >
                <span className="material-symbols-outlined" style={{ fontSize: '16px' }}>add</span>New
              </button>
            </div>

            <div style={{ position: 'relative' }}>
              <span
                className="material-symbols-outlined"
                style={{ position: 'absolute', left: '8px', top: '7px', fontSize: '16px', color: 'var(--color-outline)' }}
              >
                search
              </span>
              <input
                type="text"
                placeholder="Search channels..."
                value={searchQuery}
                onChange={(e) => setSearchQuery(e.target.value)}
                style={{
                  width: '100%',
                  padding: '6px 12px 6px 28px',
                  background: 'var(--color-surface)',
                  border: '1px solid #E2E8F0',
                  borderRadius: '0.25rem',
                  fontFamily: 'var(--font-sans)',
                  fontSize: '0.8125rem',
                  outline: 'none',
                  color: 'var(--color-on-surface)',
                }}
              />
            </div>

            <div style={{ display: 'flex', gap: '4px', overflowX: 'auto' }}>
              {categories.map((cat) => (
                <button
                  key={cat}
                  onClick={() => setActiveCategory(cat)}
                  style={{
                    padding: '3px 10px',
                    borderRadius: '99px',
                    border: 'none',
                    cursor: 'pointer',
                    fontFamily: 'var(--font-sans)',
                    fontSize: '0.75rem',
                    fontWeight: 600,
                    whiteSpace: 'nowrap',
                    background: activeCategory === cat ? 'var(--color-primary)' : 'var(--color-surface-container-low)',
                    color: activeCategory === cat ? 'var(--color-on-primary)' : 'var(--color-on-surface-variant)',
                    transition: 'all 0.15s',
                  }}
                >
                  {cat}
                </button>
              ))}
            </div>
          </div>

          <div style={{ flex: 1, minHeight: 0, overflowY: 'auto', padding: '0.5rem' }}>
            {loadingChannels ? (
              <div style={{ padding: '2rem 1rem', textAlign: 'center', color: 'var(--color-on-surface-variant)', fontSize: '0.8125rem' }}>
                Loading channels...
              </div>
            ) : channelsError ? (
              <div style={{ padding: '1.5rem 1rem', textAlign: 'center' }}>
                <p style={{ color: 'var(--color-error, #ef4444)', fontSize: '0.8125rem', marginBottom: '8px' }}>
                  {channelsError}
                </p>
                <button className="btn btn-secondary" style={{ padding: '4px 10px', fontSize: '0.75rem' }} onClick={reloadChannels}>
                  Retry
                </button>
              </div>
            ) : filteredChannels.length === 0 ? (
              <div style={{ padding: '2rem 1rem', textAlign: 'center', color: 'var(--color-outline)', fontSize: '0.8125rem' }}>
                {searchQuery ? 'No matching channels found' : 'No channels in this workspace'}
              </div>
            ) : (
              filteredChannels.map((ch) => {
                const isSelected = activeChannel?.id === ch.id;
                return (
                  <div
                    key={ch.id}
                    onClick={() => setActiveChannel(ch)}
                    style={{
                      display: 'flex',
                      alignItems: 'center',
                      gap: '10px',
                      padding: '8px 10px',
                      borderRadius: '0.5rem',
                      background: isSelected ? 'var(--color-surface-container)' : 'transparent',
                      cursor: 'pointer',
                      transition: 'background 0.15s',
                      marginBottom: '2px',
                    }}
                    onMouseEnter={(e) => {
                      if (!isSelected) e.currentTarget.style.background = 'var(--color-surface-container-low)';
                    }}
                    onMouseLeave={(e) => {
                      if (!isSelected) e.currentTarget.style.background = 'transparent';
                    }}
                  >
                    <div
                      style={{
                        width: '32px',
                        height: '32px',
                        borderRadius: '0.5rem',
                        background: 'var(--color-surface-container-high)',
                        display: 'flex',
                        alignItems: 'center',
                        justifyContent: 'center',
                        fontWeight: 700,
                        color: 'var(--color-on-surface-variant)',
                        flexShrink: 0,
                      }}
                    >
                      {ch.isPrivate ? (
                        <span className="material-symbols-outlined" style={{ fontSize: '16px' }}>lock</span>
                      ) : (
                        '#'
                      )}
                    </div>
                    <div style={{ flex: 1, minWidth: 0 }}>
                      <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
                        <span
                          style={{
                            fontSize: '0.8125rem',
                            fontWeight: 600,
                            color: 'var(--color-on-surface)',
                            overflow: 'hidden',
                            textOverflow: 'ellipsis',
                            whiteSpace: 'nowrap',
                          }}
                        >
                          {ch.name}
                        </span>
                      </div>
                      <div style={{ display: 'flex', alignItems: 'center', gap: '6px', marginTop: '2px' }}>
                        <span
                          style={{
                            fontSize: '0.6875rem',
                            color: 'var(--color-tertiary)',
                            padding: '0 4px',
                            background: 'var(--color-surface-container-low)',
                            borderRadius: '3px',
                          }}
                        >
                          {ch.isPrivate ? 'Private' : 'Public'}
                        </span>
                        {ch.topic && (
                          <span
                            style={{
                              fontSize: '0.6875rem',
                              color: 'var(--color-outline)',
                              overflow: 'hidden',
                              textOverflow: 'ellipsis',
                              whiteSpace: 'nowrap',
                            }}
                          >
                            {ch.topic}
                          </span>
                        )}
                      </div>
                    </div>
                  </div>
                );
              })
            )}
          </div>
        </div>

        {/* Chat Area */}
        <div className="groups-chat-area">
          {activeChannel ? (
            <>
              <div className="chat-header">
                <div className="channel-title">
                  <div className="channel-hash">
                    {activeChannel.isPrivate ? (
                      <span className="material-symbols-outlined" style={{ fontSize: '18px' }}>lock</span>
                    ) : (
                      '#'
                    )}
                  </div>
                  <div>
                    <h1 className="channel-name">{activeChannel.name}</h1>
                    <p className="channel-meta">
                      {activeChannel.topic || 'No topic set'}
                      {activeChannel.createdBy?.fullName ? ` • Created by ${activeChannel.createdBy.fullName}` : ''}
                    </p>
                  </div>
                </div>
                <div className="chat-actions">
                  <ConnectionStatusBadge />
                  <button
                    className={`icon-btn ${showSummaryPanel ? 'active' : ''}`}
                    title="Conversation Summary"
                    onClick={() => setShowSummaryPanel((prev) => !prev)}
                  >
                    <span className="material-symbols-outlined" style={{ fontSize: '18px' }}>summarize</span>
                  </button>
                  <button
                    className="icon-btn"
                    title="Channel Members"
                    onClick={() => setShowMembersModal(true)}
                  >
                    <span className="material-symbols-outlined" style={{ fontSize: '18px' }}>group</span>
                  </button>
                  <button
                    className="icon-btn"
                    title="Open in Full Chat"
                    onClick={() => navigate(`/chat?channelId=${activeChannel.id}`)}
                  >
                    <span className="material-symbols-outlined" style={{ fontSize: '18px' }}>open_in_new</span>
                  </button>
                </div>
              </div>

              <div className="message-stream" ref={streamRef}>
                <div className="date-divider">
                  <span className="date-label">Today</span>
                </div>

                {loadingMessages ? (
                  <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'center', flex: 1, color: 'var(--color-on-surface-variant)', fontSize: '0.875rem' }}>
                    Loading message history...
                  </div>
                ) : messagesError ? (
                  <div style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', justifyContent: 'center', flex: 1, gap: '8px' }}>
                    <p style={{ color: 'var(--color-error, #ef4444)', fontSize: '0.875rem' }}>{messagesError}</p>
                    <button className="btn btn-secondary" onClick={reloadMessages}>Retry</button>
                  </div>
                ) : messages.length === 0 ? (
                  <div
                    style={{
                      display: 'flex',
                      flexDirection: 'column',
                      alignItems: 'center',
                      justifyContent: 'center',
                      flex: 1,
                      padding: '3rem',
                      textAlign: 'center',
                      color: 'var(--color-on-surface-variant)',
                    }}
                  >
                    <span className="material-symbols-outlined" style={{ fontSize: '48px', color: 'var(--color-outline)', marginBottom: '12px' }}>
                      chat_bubble_outline
                    </span>
                    <p style={{ fontWeight: 600, fontSize: '1rem', color: 'var(--color-on-surface)', margin: '0 0 4px' }}>
                      No messages yet
                    </p>
                    <p style={{ fontSize: '0.875rem', margin: 0 }}>
                      Be the first to say hello in #{activeChannel.name}!
                    </p>
                  </div>
                ) : (
                  messages.map((msg, idx) => {
                    const sender = msg.sender || {};
                    const senderId = sender.id || msg.senderId;
                    const isOwn = !!(user?.id && senderId && String(senderId) === String(user.id));
                    const senderName = sender.fullName || sender.displayName || sender.email || 'Member';
                    const initials = sender.initials || senderName.charAt(0).toUpperCase() || '?';
                    const avatarBg = sender.avatarColor || 'var(--color-secondary-fixed)';

                    const prevMsg = messages[idx - 1];
                    const prevSenderId = prevMsg?.sender?.id || prevMsg?.senderId;
                    const isGrouped = !!(prevSenderId && senderId && String(prevSenderId) === String(senderId));
                    const anchored = groupSuggestionsByMsgId.get(String(msg.id)) || [];

                    return (
                      <Fragment key={msg.id}>
                        <article
                          id={`group-msg-${msg.id}`}
                          className={[
                            'message',
                            isOwn ? 'message-own' : 'message-other',
                            isGrouped ? 'message-grouped' : '',
                          ].join(' ')}
                        >
                          {/* Avatar column — left-aligned messages only */}
                          {!isOwn && (
                            <div className="message-avatar-wrap">
                              {!isGrouped ? (
                                sender?.avatarUrl ? (
                                  <img
                                    src={`${BASE_URL}${sender.avatarUrl}`}
                                    alt={initials}
                                    className="message-avatar"
                                    style={{ objectFit: 'cover' }}
                                  />
                                ) : (
                                  <div className="message-avatar" style={{ background: avatarBg, color: '#fff' }}>
                                    {initials}
                                  </div>
                                )
                              ) : (
                                <div className="message-avatar message-avatar-ghost" />
                              )}
                            </div>
                          )}

                          {/* Bubble */}
                          <div className="message-body">
                            {!isGrouped && !isOwn && (
                              <div className="message-meta-row">
                                <span className="message-author">{senderName}</span>
                                {sender.role && <span className="message-role">{sender.role}</span>}
                              </div>
                            )}
                            <div className={`message-bubble ${isOwn ? 'bubble-own' : 'bubble-other'}`}>
                              {msg.content && <p className="message-text">{msg.content}</p>}
                              {msg.attachmentUrl && (
                                msg.attachmentType?.startsWith('image/') ? (
                                  <a
                                    href={`${BASE_URL}${msg.attachmentUrl}`}
                                    target="_blank"
                                    rel="noreferrer"
                                    style={{ display: 'block', marginTop: msg.content ? '6px' : '0' }}
                                  >
                                    <img
                                      src={`${BASE_URL}${msg.attachmentUrl}`}
                                      alt={msg.attachmentName || 'Attachment'}
                                      className="message-img-attach"
                                    />
                                  </a>
                                ) : (
                                  <a
                                    href={`${BASE_URL}${msg.attachmentUrl}`}
                                    target="_blank"
                                    rel="noreferrer"
                                    className={`attachment-pill ${isOwn ? 'attachment-pill-own' : ''}`}
                                  >
                                    <span className="material-symbols-outlined" style={{ fontSize: '15px', flexShrink: 0 }}>attach_file</span>
                                    <span className="attachment-pill-name">{msg.attachmentName}</span>
                                  </a>
                                )
                              )}
                            </div>
                            <div className={`message-footer-row ${isOwn ? 'message-footer-own' : ''}`}>
                              {(msg.isEdited || msg.edited) && (
                                <span className="message-edited-tag">(edited)</span>
                              )}
                              <span className="message-time">{formatTime(msg.createdAt)}</span>
                            </div>
                          </div>
                        </article>
                        {anchored.length > 0 && (
                          <div className="action-suggestions-stack">
                            {anchored.map((sug) => (
                              <ActionSuggestionCard
                                key={sug.id}
                                suggestion={sug}
                                workspaceMembers={allWorkspaceMembers}
                                inFlight={groupSuggestionInFlightIds.has(sug.id)}
                                error={groupSuggestionErrors[sug.id]}
                                onAccept={acceptGroupSuggestion}
                                onEdit={updateGroupSuggestion}
                                onReject={rejectGroupSuggestion}
                                onJumpToMessage={(id) => jumpToConversationMessage('group-msg-', id)}
                              />
                            ))}
                          </div>
                        )}
                      </Fragment>
                    );
                  })
                )}
                {groupUnanchoredSuggestions.length > 0 && (
                  <div className="action-suggestions-stack">
                    {groupUnanchoredSuggestions.map((sug) => (
                      <ActionSuggestionCard
                        key={sug.id}
                        suggestion={sug}
                        workspaceMembers={allWorkspaceMembers}
                        inFlight={groupSuggestionInFlightIds.has(sug.id)}
                        error={groupSuggestionErrors[sug.id]}
                        onAccept={acceptGroupSuggestion}
                        onEdit={updateGroupSuggestion}
                        onReject={rejectGroupSuggestion}
                        onJumpToMessage={(id) => jumpToConversationMessage('group-msg-', id)}
                      />
                    ))}
                  </div>
                )}
              </div>

              {sendError && (
                <div style={{ padding: '6px 1.5rem', background: '#fee2e2', color: '#b91c1c', fontSize: '0.75rem', display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
                  <span>{sendError}</span>
                  <button className="icon-btn" onClick={() => setSendError(null)}>
                    <span className="material-symbols-outlined" style={{ fontSize: '14px' }}>close</span>
                  </button>
                </div>
              )}

              {/* Typing indicator */}
              {isAnyoneTyping && (
                <div
                  className="typing-indicator"
                  style={{
                    padding: '4px 1.5rem',
                    fontSize: '0.75rem',
                    color: 'var(--color-outline)',
                    fontStyle: 'italic',
                    display: 'flex',
                    alignItems: 'center',
                    gap: '6px',
                  }}
                >
                  <span style={{ letterSpacing: '2px', fontWeight: 700, color: 'var(--color-primary)' }}>•••</span>
                  <span>{typingLabel}</span>
                </div>
              )}

              <footer className="composer">
                <div className="composer-box">
                  {pendingAttachment && (
                    <div style={{ display: 'flex', alignItems: 'center', gap: '8px', padding: '6px 10px', background: 'var(--color-surface-container)', borderRadius: '0.375rem', marginBottom: '6px', fontSize: '0.8125rem' }}>
                      {pendingAttachment.type?.startsWith('image/') ? (
                        <img src={`${BASE_URL}${pendingAttachment.url}`} alt="preview" style={{ height: '40px', borderRadius: '4px', objectFit: 'cover' }} />
                      ) : (
                        <span className="material-symbols-outlined" style={{ fontSize: '20px', color: 'var(--color-primary)' }}>attach_file</span>
                      )}
                      <span style={{ flex: 1, overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>{pendingAttachment.name}</span>
                      <button onClick={() => setPendingAttachment(null)} style={{ background: 'none', border: 'none', cursor: 'pointer', color: 'var(--color-error)', padding: '2px' }}>
                        <span className="material-symbols-outlined" style={{ fontSize: '16px' }}>close</span>
                      </button>
                    </div>
                  )}
                  {attachmentError && <p style={{ margin: '0 0 4px', fontSize: '0.75rem', color: 'var(--color-error)' }}>{attachmentError}</p>}
                  <textarea
                    className="composer-textarea"
                    placeholder={`Message #${activeChannel.name}...`}
                    rows="2"
                    value={chatInput}
                    onChange={(e) => {
                      setChatInput(e.target.value);
                      notifyTyping();
                    }}
                    onKeyDown={handleKeyDown}
                    disabled={isSending}
                  ></textarea>
                  <div className="composer-toolbar">
                    <div className="composer-tools" style={{ position: 'relative' }}>
                      <input ref={fileInputRef} type="file" style={{ display: 'none' }} accept="image/*,.pdf,.txt,.csv,.doc,.docx,.zip" onChange={handleFileSelect} />
                      <button className="icon-btn" title="Attach file" onClick={() => fileInputRef.current?.click()} disabled={attachmentUploading}>
                        <span className="material-symbols-outlined text-[18px]">{attachmentUploading ? 'hourglass_empty' : 'attach_file'}</span>
                      </button>
                      <button className="icon-btn" title="Emoji" onClick={() => setShowEmojiPicker(p => !p)}>
                        <span className="material-symbols-outlined text-[18px]">sentiment_satisfied</span>
                      </button>
                      {showEmojiPicker && (
                        <SimpleEmojiPicker
                          onSelect={(emoji) => setChatInput(prev => prev + emoji)}
                          onClose={() => setShowEmojiPicker(false)}
                        />
                      )}
                    </div>
                    <div className="composer-send">
                      <button
                        className="send-btn"
                        onClick={handleSend}
                        disabled={isSending || (!chatInput.trim() && !pendingAttachment)}
                        style={{ opacity: isSending || (!chatInput.trim() && !pendingAttachment) ? 0.6 : 1 }}
                      >
                        <span>{isSending ? 'Sending...' : 'Send'}</span>
                        <span className="material-symbols-outlined" style={{ fontSize: '16px' }}>send</span>
                      </button>
                    </div>
                  </div>
                </div>
              </footer>
            </>
          ) : (
            <div
              style={{
                display: 'flex',
                flexDirection: 'column',
                alignItems: 'center',
                justifyContent: 'center',
                flex: 1,
                padding: '3rem',
                textAlign: 'center',
                color: 'var(--color-on-surface-variant)',
              }}
            >
              <span className="material-symbols-outlined" style={{ fontSize: '56px', color: 'var(--color-outline)', marginBottom: '16px' }}>
                groups
              </span>
              <h2 style={{ fontSize: '1.25rem', fontWeight: 700, color: 'var(--color-on-surface)', margin: '0 0 8px' }}>
                No Channel Selected
              </h2>
              <p style={{ maxWidth: '360px', fontSize: '0.875rem', marginBottom: '1.5rem' }}>
                {channels.length === 0
                  ? 'There are no channels in this workspace yet. Create the first channel to start communicating.'
                  : 'Select a channel from the left sidebar to view messages and collaborate.'}
              </p>
              <button
                className="btn btn-primary"
                onClick={() => {
                  setCreateError(null);
                  setShowNewChannel(true);
                }}
              >
                <span className="material-symbols-outlined" style={{ fontSize: '18px' }}>add</span>
                Create Channel
              </button>
            </div>
          )}
        </div>

        {showSummaryPanel && (
          <aside className="context-panel" style={{ width: '320px', minWidth: '280px', borderLeft: '1px solid var(--color-border)', background: 'var(--color-surface)', display: 'flex', flexDirection: 'column', overflow: 'hidden' }}>
            <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', padding: '0.875rem 1rem', borderBottom: '1px solid var(--color-border)' }}>
              <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
                <span className="material-symbols-outlined" style={{ fontSize: '18px', color: 'var(--color-primary)' }}>summarize</span>
                <span style={{ fontWeight: 600, fontSize: '0.9375rem', color: 'var(--color-on-surface)' }}>Conversation Summary</span>
              </div>
              <button className="icon-btn" onClick={() => setShowSummaryPanel(false)} title="Close Summary">
                <span className="material-symbols-outlined" style={{ fontSize: '18px' }}>close</span>
              </button>
            </div>
            <div style={{ flex: 1, overflowY: 'auto', padding: '0.875rem 1rem' }}>
              <ConversationSummaryPanel
                summary={summaryData}
                loading={summaryLoading}
                error={summaryError}
                stale={summaryStale}
                onGenerate={handleLoadGroupSummary}
                hasSelection={Boolean(activeChannel)}
                emptySelectionLabel="Select a channel first."
              />
            </div>
          </aside>
        )}

        {/* New Channel Modal */}
        {showNewChannel && (
          <div
            className="modal-backdrop"
            onClick={(e) => {
              if (e.target === e.currentTarget && !isCreating) setShowNewChannel(false);
            }}
          >
            <div className="modal">
              <div className="modal-header">
                <h2 className="modal-title">Create a Channel</h2>
                <button className="icon-btn" onClick={() => setShowNewChannel(false)} disabled={isCreating}>
                  <span className="material-symbols-outlined">close</span>
                </button>
              </div>

              {createError && (
                <div style={{ padding: '8px 12px', background: '#fee2e2', color: '#b91c1c', borderRadius: '4px', fontSize: '0.8125rem', marginBottom: '12px' }}>
                  {createError}
                </div>
              )}

              <form className="modal-form" onSubmit={handleCreateChannel}>
                <div style={{ display: 'flex', flexDirection: 'column', gap: '4px' }}>
                  <label style={{ fontSize: '0.8125rem', fontWeight: 600 }}>Channel Name *</label>
                  <div style={{ display: 'flex', alignItems: 'center', gap: 0 }}>
                    <div
                      style={{
                        padding: '8px 10px',
                        background: 'var(--color-surface-container-low)',
                        border: '1px solid #E2E8F0',
                        borderRight: 'none',
                        borderRadius: '0.25rem 0 0 0.25rem',
                        color: 'var(--color-outline)',
                      }}
                    >
                      #
                    </div>
                    <input
                      className="select-input"
                      placeholder="e.g. general, announcements"
                      value={newChannelName}
                      onChange={(e) => setNewChannelName(e.target.value.toLowerCase().replace(/\s+/g, '-'))}
                      style={{ borderRadius: '0 0.25rem 0.25rem 0' }}
                      required
                      autoFocus
                    />
                  </div>
                </div>

                <div style={{ display: 'flex', flexDirection: 'column', gap: '4px' }}>
                  <label style={{ fontSize: '0.8125rem', fontWeight: 600 }}>Topic (optional)</label>
                  <input
                    className="select-input"
                    placeholder="What is this channel about?"
                    value={newChannelTopic}
                    onChange={(e) => setNewChannelTopic(e.target.value)}
                  />
                </div>

                <div style={{ display: 'flex', flexDirection: 'column', gap: '6px' }}>
                  <label style={{ fontSize: '0.8125rem', fontWeight: 600 }}>
                    Add Initial Members ({selectedMemberIds.size} selected)
                  </label>
                  {workspaceMembers.length > 0 ? (
                    <>
                      <input
                        type="text"
                        className="select-input"
                        placeholder="Search workspace members..."
                        value={memberSearch}
                        onChange={(e) => setMemberSearch(e.target.value)}
                        style={{ padding: '6px 10px', fontSize: '0.8125rem' }}
                      />
                      <div style={{ maxHeight: '120px', overflowY: 'auto', display: 'flex', flexDirection: 'column', gap: '3px', border: '1px solid var(--color-border)', borderRadius: '0.375rem', padding: '4px' }}>
                        {workspaceMembers
                          .filter((m) => {
                            if (!memberSearch.trim()) return true;
                            const q = memberSearch.toLowerCase();
                            return (m.fullName || m.displayName || m.email || '').toLowerCase().includes(q) || m.email.toLowerCase().includes(q);
                          })
                          .map((m) => {
                            const isChecked = selectedMemberIds.has(m.id);
                            return (
                              <div
                                key={m.id}
                                onClick={() => {
                                  setSelectedMemberIds((prev) => {
                                    const next = new Set(prev);
                                    if (next.has(m.id)) next.delete(m.id);
                                    else next.add(m.id);
                                    return next;
                                  });
                                }}
                                style={{
                                  display: 'flex',
                                  alignItems: 'center',
                                  justifyContent: 'space-between',
                                  padding: '5px 8px',
                                  borderRadius: '0.25rem',
                                  cursor: 'pointer',
                                  background: isChecked ? 'var(--color-primary-container, #e0e7ff)' : 'transparent',
                                  transition: 'background 0.15s',
                                }}
                              >
                                <div style={{ display: 'flex', alignItems: 'center', gap: '8px', minWidth: 0 }}>
                                  <div
                                    style={{
                                      width: '24px',
                                      height: '24px',
                                      borderRadius: '50%',
                                      background: m.avatarColor || 'var(--color-primary)',
                                      color: '#FFFFFF',
                                      display: 'flex',
                                      alignItems: 'center',
                                      justifyContent: 'center',
                                      fontSize: '0.6875rem',
                                      fontWeight: 700,
                                      flexShrink: 0,
                                    }}
                                  >
                                    {m.initials || 'U'}
                                  </div>
                                  <span style={{ fontSize: '0.8125rem', color: 'var(--color-on-surface)', overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
                                    {m.fullName || m.displayName || m.email}
                                  </span>
                                </div>
                                <span className="material-symbols-outlined" style={{ fontSize: '18px', color: isChecked ? 'var(--color-primary)' : 'var(--color-outline)' }}>
                                  {isChecked ? 'check_box' : 'check_box_outline_blank'}
                                </span>
                              </div>
                            );
                          })}
                      </div>
                    </>
                  ) : (
                    <p style={{ margin: 0, fontSize: '0.75rem', color: 'var(--color-outline)' }}>
                      No other workspace members available to add yet.
                    </p>
                  )}
                </div>

                <div style={{ display: 'flex', flexDirection: 'column', gap: '4px' }}>
                  <label style={{ fontSize: '0.8125rem', fontWeight: 600 }}>Visibility</label>
                  <select
                    className="select-input"
                    value={newChannelPrivate ? 'private' : 'public'}
                    onChange={(e) => setNewChannelPrivate(e.target.value === 'private')}
                  >
                    <option value="public">Public — anyone in workspace can view and join</option>
                    <option value="private">Private — invite-only</option>
                  </select>
                </div>

                <div className="modal-actions" style={{ marginTop: '12px' }}>
                  <button
                    type="submit"
                    className="btn btn-primary"
                    style={{ flex: 1, justifyContent: 'center' }}
                    disabled={isCreating || !newChannelName.trim()}
                  >
                    {isCreating ? 'Creating...' : 'Create Channel'}
                  </button>
                  <button
                    type="button"
                    className="btn btn-secondary"
                    onClick={() => setShowNewChannel(false)}
                    disabled={isCreating}
                  >
                    Cancel
                  </button>
                </div>
              </form>
            </div>
          </div>
        )}

        {/* Channel Members Management Modal */}
        <ChannelMembersModal
          channel={activeChannel}
          workspaceId={workspaceId}
          isOpen={showMembersModal}
          onClose={() => setShowMembersModal(false)}
          currentUser={user}
        />
      </main>
    </div>
  );
}
