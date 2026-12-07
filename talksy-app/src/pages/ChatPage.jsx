import { Fragment, useState, useRef, useEffect, useCallback, useMemo } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';
import Sidebar from '../components/Sidebar';
import ConnectionStatusBadge from '../components/ConnectionStatusBadge';
import ActionSuggestionCard from '../components/ActionSuggestionCard';
import ConversationSummaryPanel from '../components/ConversationSummaryPanel';
import { useAuth } from '../hooks/useAuth';
import { useRealtime } from '../hooks/useRealtime';
import { useTypingIndicator } from '../hooks/useTypingIndicator';
import { useConversationActionSuggestions } from '../hooks/useConversationActionSuggestions';
import { channelService } from '../services/channelService';
import { insightService } from '../services/insightService';
import { getWorkspaceMembers } from '../services/workspaceService';
import ChannelMembersModal from '../components/ChannelMembersModal';
import { formatTime } from '../utils/chatUtils';
import { groupSuggestionsByAnchor, jumpToConversationMessage } from '../utils/suggestionAnchor';
import { apiRequest } from '../services/apiClient';

const BASE_URL = (import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080').replace(/\/+$/, '');

// Simple inline emoji picker (no external dependency)
const EMOJI_LIST = ['😀', '😂', '😍', '🥳', '😎', '🤔', '👍', '👏', '🙌', '❤️', '🔥', '✅', '⚡', '🚀', '💡', '📌', '⚠️', '🎉'];
function SimpleEmojiPicker({ onSelect, onClose }) {
  return (
    <div style={{ position: 'absolute', bottom: '100%', left: 0, background: 'var(--color-surface-container-lowest)', border: '1px solid var(--color-border)', borderRadius: '0.5rem', padding: '8px', display: 'flex', flexWrap: 'wrap', gap: '4px', width: '220px', boxShadow: '0 4px 16px rgba(0,0,0,0.2)', zIndex: 100 }}>
      {EMOJI_LIST.map(e => (
        <button key={e} onClick={() => { onSelect(e); onClose(); }} style={{ background: 'none', border: 'none', cursor: 'pointer', fontSize: '20px', padding: '2px', borderRadius: '4px', lineHeight: 1 }} title={e}>{e}</button>
      ))}
    </div>
  );
}

export default function ChatPage() {
  const { user } = useAuth();
  const {
    subscribeToChannel,
    sendChannelMessage,
    isConnected,
    subscribeToChannelTyping,
    sendChannelTyping,
    subscribeToChannelInsights,
  } = useRealtime();
  const workspaceId = user?.workspace?.id;
  const location = useLocation();
  const navigate = useNavigate();

  const [channels, setChannels] = useState([]);
  const [activeChannel, setActiveChannel] = useState(null);
  const [loadingChannels, setLoadingChannels] = useState(true);
  const [channelsError, setChannelsError] = useState(null);

  const [messages, setMessages] = useState([]);
  const [loadingMessages, setLoadingMessages] = useState(false);
  const [messagesError, setMessagesError] = useState(null);
  const [page, setPage] = useState(0);
  const [hasMore, setHasMore] = useState(false);
  const [loadingMore, setLoadingMore] = useState(false);

  const [inputText, setInputText] = useState('');
  const [isSending, setIsSending] = useState(false);
  const [sendError, setSendError] = useState(null);
  const [showInsights, setShowInsights] = useState(true);
  const [showChannelDropdown, setShowChannelDropdown] = useState(false);
  const [showMembersModal, setShowMembersModal] = useState(false);

  // Attachment + emoji state
  const [pendingAttachment, setPendingAttachment] = useState(null); // {url, name, type, size}
  const [attachmentUploading, setAttachmentUploading] = useState(false);
  const [attachmentError, setAttachmentError] = useState(null);
  const [showEmojiPicker, setShowEmojiPicker] = useState(false);
  const fileInputRef = useRef(null);

  // ── Insights state ──────────────────────────────────────────────────────────
  const [insights, setInsights] = useState([]);
  const [insightLoading, setInsightLoading] = useState(false);
  const [activeInsightTab, setActiveInsightTab] = useState('insights'); // 'insights' | 'summary'
  const [summaryData, setSummaryData] = useState(null);
  const [summaryLoading, setSummaryLoading] = useState(false);
  const [summaryError, setSummaryError] = useState(null);
  // reviewError: map of insightId → error string (shown inline under the card)
  const [reviewError, setReviewError] = useState({});
  // inFlightReviews: Set of insightIds currently being submitted (prevents double-submit)
  const [inFlightReviews, setInFlightReviews] = useState(() => new Set());
  // summaryStale: true when new messages have arrived since last summary fetch
  const [summaryStale, setSummaryStale] = useState(false);

  const streamRef = useRef(null);
  const prevConnectedRef = useRef(isConnected);
  const [workspaceMembers, setWorkspaceMembers] = useState([]);

  useEffect(() => {
    if (!workspaceId) return;
    let active = true;
    getWorkspaceMembers(workspaceId)
      .then((list) => { if (active) setWorkspaceMembers(Array.isArray(list) ? list : []); })
      .catch(() => { });
    return () => { active = false; };
  }, [workspaceId]);

  const {
    suggestions: actionSuggestions,
    inFlightIds: suggestionInFlightIds,
    errorsById: suggestionErrors,
    updateSuggestion,
    acceptSuggestion,
    rejectSuggestion,
  } = useConversationActionSuggestions({
    mode: 'channel',
    workspaceId,
    channelId: activeChannel?.id,
  });

  const { byMessageId: suggestionsByMsgId, unanchored: unanchoredSuggestions } = useMemo(
    () => groupSuggestionsByAnchor(actionSuggestions, messages),
    [actionSuggestions, messages]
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
    const desiredChannelId = params.get('channelId') || location.state?.channelId;

    async function fetchChannels() {
      try {
        const data = await channelService.listChannels(workspaceId);
        if (!active) return;
        const list = Array.isArray(data) ? data : [];
        setChannels(list);

        if (list.length > 0) {
          const found = desiredChannelId
            ? list.find((c) => String(c.id) === String(desiredChannelId))
            : null;
          setActiveChannel(found || list[0]);
        } else {
          setActiveChannel(null);
        }
      } catch (err) {
        if (active) setChannelsError(err.message || 'Failed to load workspace channels');
      } finally {
        if (active) setLoadingChannels(false);
      }
    }

    fetchChannels();
    return () => {
      active = false;
    };
  }, [workspaceId, location.search, location.state]);

  // Load messages for the active channel
  useEffect(() => {
    let active = true;
    if (!workspaceId || !activeChannel?.id) return;

    // Reset insights when channel switches
    setInsights([]);
    setSummaryData(null);
    setSummaryError(null);
    setSummaryStale(false);
    setReviewError({});
    setInFlightReviews(new Set());

    async function fetchInitialMessages() {
      setLoadingMessages(true);
      setMessagesError(null);
      try {
        const pageSize = 50;
        const data = await channelService.getMessages(workspaceId, activeChannel.id, 0, pageSize);
        if (!active) return;
        const list = Array.isArray(data) ? data : [];
        setMessages(list);
        setHasMore(list.length === pageSize);
        setPage(0);
      } catch (err) {
        if (active) setMessagesError(err.message || 'Failed to load channel messages');
      } finally {
        if (active) setLoadingMessages(false);
      }
    }

    fetchInitialMessages();
    return () => { active = false; };
  }, [workspaceId, activeChannel?.id]);

  // Real-time STOMP subscription for the active channel
  useEffect(() => {
    if (!workspaceId || !activeChannel?.id) {
      return;
    }

    const currentChannelId = activeChannel.id;
    const unsub = subscribeToChannel(workspaceId, currentChannelId, (incoming) => {
      // Guard against late events from a previously selected channel
      if (activeChannel?.id !== currentChannelId) return;
      setMessages((prev) => {
        if (prev.some((m) => m.id === incoming.id)) {
          return prev; // deduplicate
        }
        return [...prev, incoming];
      });
      // Mark the cached summary as stale — do NOT auto-regenerate
      setSummaryStale(true);
    });

    return () => {
      unsub();
    };
  }, [workspaceId, activeChannel?.id, subscribeToChannel]);

  // Load insights from REST when channel changes
  useEffect(() => {
    let active = true;
    if (!workspaceId || !activeChannel?.id) return;
    setInsightLoading(true);
    insightService.getChannelInsights(workspaceId, activeChannel.id)
      .then((data) => { if (active) setInsights(Array.isArray(data) ? data : []); })
      .catch(() => { if (active) setInsights([]); })
      .finally(() => { if (active) setInsightLoading(false); });
    return () => { active = false; };
  }, [workspaceId, activeChannel?.id]);

  // STOMP: subscribe to live insight push for the active channel
  useEffect(() => {
    if (!workspaceId || !activeChannel?.id) return;
    const unsub = subscribeToChannelInsights(workspaceId, activeChannel.id, (_event) => {
      // event is the STOMP payload: { insightId, insightType, title, confidenceLabel, confidenceScore, sourceType, reviewStatus }
      // Refresh full list from REST to get complete DTO
      insightService.getChannelInsights(workspaceId, activeChannel.id)
        .then((data) => setInsights(Array.isArray(data) ? data : []))
        .catch(() => { });
    });
    return unsub;
  }, [workspaceId, activeChannel?.id, subscribeToChannelInsights]);

  // Reconcile missed messages when connection restores
  useEffect(() => {
    if (!prevConnectedRef.current && isConnected && workspaceId && activeChannel?.id) {
      channelService
        .getMessages(workspaceId, activeChannel.id, 0, 50)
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

  // Scroll to + highlight a source message when navigated via location.state.highlightMessageId
  useEffect(() => {
    const targetId = location.state?.highlightMessageId;
    if (!targetId || loadingMessages) return;
    // Wait one tick for the DOM to settle
    const timer = setTimeout(() => {
      const el = document.getElementById(`msg-${targetId}`);
      if (el) {
        el.scrollIntoView({ behavior: 'smooth', block: 'center' });
        el.classList.add('msg-highlight');
        setTimeout(() => el.classList.remove('msg-highlight'), 2500);
        // Clear the state so refreshing doesn't re-trigger
        navigate(location.pathname + location.search, { replace: true, state: {} });
      }
    }, 150);
    return () => clearTimeout(timer);
  }, [location.state?.highlightMessageId, loadingMessages, navigate, location.pathname, location.search]);

  const loadMoreMessages = async () => {
    if (!workspaceId || !activeChannel?.id || loadingMore || !hasMore) return;
    setLoadingMore(true);
    const nextPage = page + 1;
    try {
      const pageSize = 50;
      const data = await channelService.getMessages(workspaceId, activeChannel.id, nextPage, pageSize);
      const list = Array.isArray(data) ? data : [];
      setHasMore(list.length === pageSize);
      setPage(nextPage);

      const prevHeight = streamRef.current?.scrollHeight || 0;
      setMessages((prev) => [...list, ...prev]);
      setTimeout(() => {
        if (streamRef.current) {
          const newHeight = streamRef.current.scrollHeight;
          streamRef.current.scrollTop = newHeight - prevHeight;
        }
      }, 0);
    } catch (err) {
      setMessagesError(err.message || 'Failed to load earlier messages');
    } finally {
      setLoadingMore(false);
    }
  };

  const reloadChannels = useCallback(async () => {
    if (!workspaceId) return;
    setLoadingChannels(true);
    try {
      const data = await channelService.listChannels(workspaceId);
      setChannels(Array.isArray(data) ? data : []);
    } catch (err) {
      setChannelsError(err.message || 'Failed to load workspace channels');
    } finally {
      setLoadingChannels(false);
    }
  }, [workspaceId]);

  const reloadActiveMessages = useCallback(async () => {
    if (!workspaceId || !activeChannel?.id) return;
    setLoadingMessages(true);
    setMessagesError(null);
    try {
      const data = await channelService.getMessages(workspaceId, activeChannel.id, 0, 50);
      setMessages(Array.isArray(data) ? data : []);
      setPage(0);
      setHasMore(Array.isArray(data) && data.length === 50);
    } catch (err) {
      setMessagesError(err.message || 'Failed to load channel messages');
    } finally {
      setLoadingMessages(false);
    }
  }, [workspaceId, activeChannel]);

  // Auto-scroll to bottom on new message if near bottom or initial load
  useEffect(() => {
    if (streamRef.current && !loadingMore) {
      streamRef.current.scrollTop = streamRef.current.scrollHeight;
    }
  }, [messages, loadingMore]);

  // Send message via real-time STOMP transport
  const handleSend = async () => {
    const text = inputText.trim();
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
      setInputText('');
      setPendingAttachment(null);
      setAttachmentError(null);
    } catch (err) {
      setSendError(err.message || 'Unable to send message. Please retry.');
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

  const handleChannelSwitch = (channel) => {
    setActiveChannel(channel);
    setShowChannelDropdown(false);
    navigate(`/chat?channelId=${channel.id}`, { replace: true });
  };

  // ── Insight helpers ─────────────────────────────────────────────────────────

  /**
   * Dismiss or accept an insight.
   * - Prevents duplicate submissions via inFlightReviewsRef.
   * - Shows server error inline below the card.
   * - Reconciles list from server after success (server state is authoritative).
   */
  const handleDismissInsight = async (insightId) => {
    if (inFlightReviews.has(insightId)) return;
    setInFlightReviews((prev) => new Set(prev).add(insightId));
    setReviewError((prev) => ({ ...prev, [insightId]: null }));
    try {
      await insightService.updateStatus(insightId, 'DISMISSED');
      // Reconcile from server to confirm persistent state
      const data = await insightService.getChannelInsights(workspaceId, activeChannel.id);
      setInsights(Array.isArray(data) ? data : []);
    } catch (err) {
      setReviewError((prev) => ({ ...prev, [insightId]: err?.message || 'Failed to dismiss' }));
    } finally {
      setInFlightReviews((prev) => {
        const next = new Set(prev);
        next.delete(insightId);
        return next;
      });
    }
  };

  const handleAcceptInsight = async (insightId) => {
    if (inFlightReviews.has(insightId)) return;
    setInFlightReviews((prev) => new Set(prev).add(insightId));
    setReviewError((prev) => ({ ...prev, [insightId]: null }));
    try {
      await insightService.updateStatus(insightId, 'ACCEPTED');
      // Reconcile from server — do NOT locally create a task, server handles that
      const data = await insightService.getChannelInsights(workspaceId, activeChannel.id);
      setInsights(Array.isArray(data) ? data : []);
    } catch (err) {
      setReviewError((prev) => ({ ...prev, [insightId]: err?.message || 'Failed to accept' }));
    } finally {
      setInFlightReviews((prev) => {
        const next = new Set(prev);
        next.delete(insightId);
        return next;
      });
    }
  };

  const handleLoadSummary = async () => {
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
  };

  /**
   * Navigate to the source message of an insight.
   * - For channel insights: stays on ChatPage and scrolls to that message.
   * - If the message is not in the current page, navigate with messageId in state
   *   so the page can highlight it after loading.
   */
  const handleNavigateToSource = useCallback((insight) => {
    const srcId = insight.sourceChannelMessageId;
    if (!srcId) return;
    // Try to find it in already-loaded messages
    const el = document.getElementById(`msg-${srcId}`);
    if (el) {
      el.scrollIntoView({ behavior: 'smooth', block: 'center' });
      el.classList.add('msg-highlight');
      setTimeout(() => el.classList.remove('msg-highlight'), 2500);
      return;
    }
    // Not in current view — navigate to the chat page with the channel and highlight target
    navigate(`/chat?channelId=${activeChannel?.id}`, { state: { highlightMessageId: srcId } });
  }, [navigate, activeChannel?.id]);

  // Insight type → display config
  const INSIGHT_META = {
    TASK: { icon: 'task_alt', color: 'var(--color-primary)', label: 'Task' },
    DEADLINE: { icon: 'schedule', color: '#ef4444', label: 'Deadline' },
    MEETING: { icon: 'groups', color: '#8b5cf6', label: 'Meeting' },
    EVENT: { icon: 'event', color: '#f59e0b', label: 'Event' },
    DECISION: { icon: 'gavel', color: '#10b981', label: 'Decision' },
    SUMMARY: { icon: 'summarize', color: 'var(--color-tertiary)', label: 'Summary' },
  };


  return (
    <div className="app-layout">
      <Sidebar />
      <main className="main-content chat-layout">
        <section className="chat-center">
          {/* Header */}
          <header className="chat-header">
            <div className="channel-title" style={{ position: 'relative' }}>
              <div className="channel-hash">
                {activeChannel?.isPrivate ? (
                  <span className="material-symbols-outlined" style={{ fontSize: '18px' }}>lock</span>
                ) : (
                  '#'
                )}
              </div>
              <div style={{ display: 'flex', flexDirection: 'column', minWidth: 0, justifyContent: 'center' }}>
                <div style={{ display: 'flex', alignItems: 'center', gap: '6px' }}>
                  <h1
                    className="channel-name"
                    style={{ margin: 0, cursor: channels.length > 1 ? 'pointer' : 'default', display: 'flex', alignItems: 'center', gap: '4px' }}
                    onClick={() => channels.length > 1 && setShowChannelDropdown((prev) => !prev)}
                    title={channels.length > 1 ? 'Click to switch channel' : undefined}
                  >
                    {activeChannel?.name || (loadingChannels ? 'Loading...' : 'No Channel')}
                    {channels.length > 1 && (
                      <span className="material-symbols-outlined" style={{ fontSize: '18px', color: 'var(--color-on-surface-variant)', lineHeight: 1 }}>
                        {showChannelDropdown ? 'expand_less' : 'expand_more'}
                      </span>
                    )}
                  </h1>
                </div>
                <p className="channel-meta" style={{ margin: 0 }}>
                  {activeChannel?.topic || (activeChannel ? 'General channel discussion' : 'Select a channel to begin')}
                </p>
              </div>

              {/* Channel switcher dropdown */}
              {showChannelDropdown && channels.length > 1 && (
                <div
                  style={{
                    position: 'absolute',
                    top: '100%',
                    left: 0,
                    marginTop: '8px',
                    width: '240px',
                    background: 'var(--color-surface-container-lowest)',
                    border: '1px solid #E2E8F0',
                    borderRadius: '0.5rem',
                    boxShadow: '0 4px 16px rgba(0,0,0,0.12)',
                    zIndex: 20,
                    padding: '4px',
                    maxHeight: '280px',
                    overflowY: 'auto',
                  }}
                >
                  <div style={{ padding: '6px 8px', fontSize: '0.6875rem', fontWeight: 700, color: 'var(--color-outline)', textTransform: 'uppercase' }}>
                    Switch Channel
                  </div>
                  {channels.map((ch) => (
                    <div
                      key={ch.id}
                      onClick={() => handleChannelSwitch(ch)}
                      style={{
                        display: 'flex',
                        alignItems: 'center',
                        gap: '8px',
                        padding: '6px 8px',
                        borderRadius: '0.25rem',
                        cursor: 'pointer',
                        fontSize: '0.8125rem',
                        fontWeight: ch.id === activeChannel?.id ? 600 : 400,
                        background: ch.id === activeChannel?.id ? 'var(--color-surface-container)' : 'transparent',
                      }}
                      onMouseEnter={(e) => {
                        if (ch.id !== activeChannel?.id) e.currentTarget.style.background = 'var(--color-surface-container-low)';
                      }}
                      onMouseLeave={(e) => {
                        if (ch.id !== activeChannel?.id) e.currentTarget.style.background = 'transparent';
                      }}
                    >
                      <span style={{ color: 'var(--color-outline)', fontWeight: 700 }}>
                        {ch.isPrivate ? '🔒' : '#'}
                      </span>
                      <span style={{ overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
                        {ch.name}
                      </span>
                    </div>
                  ))}
                </div>
              )}
            </div>

            <div className="chat-actions">
              <ConnectionStatusBadge />
              <div className="header-divider hidden sm:block"></div>
              <button
                className="icon-btn"
                title="Channel members"
                onClick={() => setShowMembersModal(true)}
              >
                <span className="material-symbols-outlined" style={{ fontSize: '18px' }}>group</span>
              </button>
              <div className="header-divider hidden sm:block"></div>
              <button
                className="icon-btn"
                title="Browse all channels"
                onClick={() => navigate('/groups')}
              >
                <span className="material-symbols-outlined" style={{ fontSize: '18px' }}>groups</span>
              </button>
              <div className="header-divider hidden sm:block"></div>
              <button
                className="icon-btn"
                title={showInsights ? 'Hide Insights' : 'Show Insights'}
                onClick={() => setShowInsights((prev) => !prev)}
              >
                <span className="material-symbols-outlined" style={{ fontSize: '18px' }}>summarize</span>
              </button>
            </div>
          </header>

          {/* Message Stream */}
          <div className="message-stream" ref={streamRef}>
            {loadingChannels ? (
              <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'center', flex: 1, color: 'var(--color-on-surface-variant)', fontSize: '0.875rem' }}>
                Loading channels...
              </div>
            ) : channelsError ? (
              <div style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', justifyContent: 'center', flex: 1, gap: '8px' }}>
                <p style={{ color: 'var(--color-error, #ef4444)', fontSize: '0.875rem' }}>{channelsError}</p>
                <button className="btn btn-secondary" onClick={reloadChannels}>Retry</button>
              </div>
            ) : !activeChannel ? (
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
                  forum
                </span>
                <h2 style={{ fontSize: '1.25rem', fontWeight: 700, color: 'var(--color-on-surface)', margin: '0 0 8px' }}>
                  No Channels Available
                </h2>
                <p style={{ maxWidth: '360px', fontSize: '0.875rem', marginBottom: '1.5rem' }}>
                  There are no channels in this workspace yet. Head over to Groups to create one.
                </p>
                <button className="btn btn-primary" onClick={() => navigate('/groups')}>
                  Go to Groups & Channels
                </button>
              </div>
            ) : (
              <>
                {/* Earlier messages button */}
                {hasMore && (
                  <div style={{ textAlign: 'center', margin: '0.5rem 0' }}>
                    <button
                      className="btn btn-secondary"
                      style={{ padding: '4px 12px', fontSize: '0.75rem' }}
                      onClick={loadMoreMessages}
                      disabled={loadingMore}
                    >
                      {loadingMore ? 'Loading earlier messages...' : 'Load earlier messages'}
                    </button>
                  </div>
                )}

                <div className="date-divider">
                  <span className="date-label">Today</span>
                </div>

                {loadingMessages ? (
                  <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'center', flex: 1, color: 'var(--color-on-surface-variant)', fontSize: '0.875rem' }}>
                    Loading messages...
                  </div>
                ) : messagesError ? (
                  <div style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', justifyContent: 'center', flex: 1, gap: '8px' }}>
                    <p style={{ color: 'var(--color-error, #ef4444)', fontSize: '0.875rem' }}>{messagesError}</p>
                    <button className="btn btn-secondary" onClick={reloadActiveMessages}>Retry</button>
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
                      Be the first to post in #{activeChannel.name}!
                    </p>
                  </div>
                ) : (
                  messages.map((msg, idx) => {
                    const sender = msg.sender || {};
                    // ── Ownership: compare numeric/string sender.id against authenticated user.id ──
                    const isOwn = !!(user?.id && sender.id && String(sender.id) === String(user.id));
                    const senderName = sender.fullName || sender.displayName || sender.email || 'Member';
                    const initials = sender.initials || senderName.charAt(0).toUpperCase() || '?';
                    const avatarBg = sender.avatarColor || 'var(--color-secondary-fixed)';

                    // Group consecutive messages from the same sender (suppress avatar/name repeat)
                    const prevMsg = messages[idx - 1];
                    const isGrouped = prevMsg?.sender?.id && String(prevMsg.sender.id) === String(sender.id);
                    const anchored = suggestionsByMsgId.get(String(msg.id)) || [];

                    return (
                      <Fragment key={msg.id}>
                      <article
                        id={`msg-${msg.id}`}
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
                              sender?.avatarUrl
                                ? <img src={`${BASE_URL}${sender.avatarUrl}`} alt={initials} className="message-avatar" style={{ objectFit: 'cover' }} />
                                : <div className="message-avatar" style={{ background: avatarBg, color: '#fff' }}>{initials}</div>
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
                              msg.attachmentType?.startsWith('image/')
                                ? (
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
                                )
                                : <a
                                    href={`${BASE_URL}${msg.attachmentUrl}`}
                                    target="_blank"
                                    rel="noreferrer"
                                    className={`attachment-pill ${isOwn ? 'attachment-pill-own' : ''}`}
                                  >
                                    <span className="material-symbols-outlined" style={{ fontSize: '15px', flexShrink: 0 }}>attach_file</span>
                                    <span className="attachment-pill-name">{msg.attachmentName}</span>
                                  </a>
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
                              workspaceMembers={workspaceMembers}
                              inFlight={suggestionInFlightIds.has(sug.id)}
                              error={suggestionErrors[sug.id]}
                              onAccept={acceptSuggestion}
                              onEdit={updateSuggestion}
                              onReject={rejectSuggestion}
                              onJumpToMessage={(id) => jumpToConversationMessage('msg-', id)}
                            />
                          ))}
                        </div>
                      )}
                      </Fragment>
                    );
                  })
                )}
                {unanchoredSuggestions.length > 0 && (
                  <div className="action-suggestions-stack">
                    {unanchoredSuggestions.map((sug) => (
                      <ActionSuggestionCard
                        key={sug.id}
                        suggestion={sug}
                        workspaceMembers={workspaceMembers}
                        inFlight={suggestionInFlightIds.has(sug.id)}
                        error={suggestionErrors[sug.id]}
                        onAccept={acceptSuggestion}
                        onEdit={updateSuggestion}
                        onReject={rejectSuggestion}
                        onJumpToMessage={(id) => jumpToConversationMessage('msg-', id)}
                      />
                    ))}
                  </div>
                )}
              </>
            )}
          </div>

          {/* Error Banner */}
          {sendError && (
            <div style={{ padding: '6px 1.5rem', background: '#fee2e2', color: '#b91c1c', fontSize: '0.75rem', display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
              <span>{sendError}</span>
              <button className="icon-btn" onClick={() => setSendError(null)}>
                <span className="material-symbols-outlined" style={{ fontSize: '14px' }}>close</span>
              </button>
            </div>
          )}

          {/* Composer */}
          {activeChannel && (
            <>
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
                  {/* Attachment preview */}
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
                    value={inputText}
                    onChange={(e) => {
                      setInputText(e.target.value);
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
                          onSelect={(emoji) => setInputText(prev => prev + emoji)}
                          onClose={() => setShowEmojiPicker(false)}
                        />
                      )}
                    </div>
                    <div className="composer-send">
                      <span className="send-hint hidden md:inline">Return to send</span>
                      <button
                        className="send-btn"
                        onClick={handleSend}
                        disabled={isSending || (!inputText.trim() && !pendingAttachment)}
                        style={{ opacity: isSending || (!inputText.trim() && !pendingAttachment) ? 0.6 : 1 }}
                      >
                        <span>{isSending ? 'Sending...' : 'Send'}</span>
                        <span className="material-symbols-outlined" style={{ fontSize: '16px' }}>send</span>
                      </button>
                    </div>
                  </div>
                </div>
              </footer>
            </>
          )}
        </section>

        {/* Conversation Insights Panel */}
        <aside className={`insights-panel ${showInsights ? '' : 'hidden'}`}>
          <header className="insights-header">
            <div style={{ display: 'flex', alignItems: 'center', gap: '8px', minWidth: 0 }}>
              <span className="material-symbols-outlined" style={{ fontSize: '20px', color: 'var(--color-on-surface-variant)' }}>summarize</span>
              <div style={{ minWidth: 0 }}>
                <h2 style={{ fontSize: '0.875rem', fontWeight: 600, margin: 0, color: 'var(--color-on-surface)' }}>Conversation Insights</h2>
                <p style={{ fontSize: '0.6875rem', color: 'var(--color-tertiary)', margin: 0 }}>
                  {activeChannel ? `#${activeChannel.name}` : 'Channel Overview'}
                </p>
              </div>
            </div>
            <div style={{ display: 'flex', alignItems: 'center', gap: '4px', flexShrink: 0 }}>
              <button className="icon-btn" title="Close Panel" onClick={() => setShowInsights(false)}>
                <span className="material-symbols-outlined text-[18px]">close</span>
              </button>
            </div>
          </header>

          {/* Tab switcher */}
          <div style={{ display: 'flex', borderBottom: '1px solid var(--color-outline-variant)', padding: '0 0.75rem', flexShrink: 0 }}>
            {['insights', 'summary'].map((tab) => (
              <button
                key={tab}
                onClick={() => setActiveInsightTab(tab)}
                style={{
                  flex: 1,
                  padding: '8px 0',
                  fontSize: '0.75rem',
                  fontWeight: activeInsightTab === tab ? 700 : 400,
                  color: activeInsightTab === tab ? 'var(--color-primary)' : 'var(--color-on-surface-variant)',
                  borderTop: 'none',
                  borderLeft: 'none',
                  borderRight: 'none',
                  borderBottom: activeInsightTab === tab ? '2px solid var(--color-primary)' : '2px solid transparent',
                  background: 'none',
                  cursor: 'pointer',
                  textTransform: 'capitalize',
                }}
              >
                {tab === 'summary' ? (
                  <span style={{ display: 'flex', alignItems: 'center', justifyContent: 'center', gap: '4px' }}>
                    Summary
                    {summaryStale && <span title="New messages — summary may be outdated" style={{ width: '6px', height: '6px', borderRadius: '50%', background: '#f59e0b', display: 'inline-block' }} />}
                  </span>
                ) : (
                  <span>
                    Insights
                    {insights.filter(i => i.reviewStatus === 'PENDING').length > 0 && (
                      <span style={{ marginLeft: '4px', background: 'var(--color-primary)', color: '#fff', borderRadius: '999px', padding: '1px 5px', fontSize: '0.625rem', fontWeight: 700 }}>
                        {insights.filter(i => i.reviewStatus === 'PENDING').length}
                      </span>
                    )}
                  </span>
                )}
              </button>
            ))}
          </div>

          <div className="insights-body">
            {activeInsightTab === 'insights' ? (
              <>
                {!activeChannel ? (
                  <p style={{ textAlign: 'center', color: 'var(--color-outline)', fontSize: '0.8125rem', marginTop: '2rem' }}>Select a channel to view insights.</p>
                ) : insightLoading ? (
                  <p style={{ textAlign: 'center', color: 'var(--color-outline)', fontSize: '0.8125rem', marginTop: '2rem' }}>Loading insights…</p>
                ) : insights.length === 0 ? (
                  <div style={{ padding: '2rem 1rem', textAlign: 'center', color: 'var(--color-outline)' }}>
                    <span className="material-symbols-outlined" style={{ fontSize: '32px', marginBottom: '8px', color: 'var(--color-outline)' }}>auto_awesome</span>
                    <p style={{ margin: '0 0 4px', fontWeight: 600, color: 'var(--color-on-surface)', fontSize: '0.875rem' }}>No insights yet</p>
                    <p style={{ margin: 0, fontSize: '0.75rem' }}>Insights are extracted as conversations progress.</p>
                  </div>
                ) : (
                  <div style={{ display: 'flex', flexDirection: 'column', gap: '8px' }}>
                    {insights.map((insight) => {
                      const meta = INSIGHT_META[insight.insightType] || INSIGHT_META.TASK;
                      const isPending = insight.reviewStatus === 'PENDING';
                      const isInFlight = inFlightReviews.has(insight.id);
                      const cardError = reviewError[insight.id];
                      const hasSource = !!insight.sourceChannelMessageId;
                      return (
                        <div
                          key={insight.id}
                          style={{
                            background: 'var(--color-surface-container-low)',
                            borderRadius: '0.5rem',
                            padding: '0.625rem 0.75rem',
                            borderLeft: `3px solid ${meta.color}`,
                            opacity: isPending ? 1 : 0.65,
                          }}
                        >
                          <div style={{ display: 'flex', alignItems: 'flex-start', gap: '8px', marginBottom: '4px' }}>
                            <span className="material-symbols-outlined" style={{ fontSize: '16px', color: meta.color, flexShrink: 0, marginTop: '1px' }}>{meta.icon}</span>
                            <div style={{ flex: 1, minWidth: 0 }}>
                              <div style={{ display: 'flex', alignItems: 'center', gap: '4px', marginBottom: '2px' }}>
                                <span style={{ fontSize: '0.625rem', fontWeight: 700, color: meta.color, textTransform: 'uppercase', letterSpacing: '0.04em' }}>{meta.label}</span>
                                <span style={{ fontSize: '0.5625rem', color: 'var(--color-outline)', background: 'var(--color-surface-container)', padding: '1px 4px', borderRadius: '999px' }}>{insight.confidenceLabel}</span>
                                {insight.reviewStatus === 'ACCEPTED' && <span style={{ fontSize: '0.5625rem', color: '#10b981' }}>✓ Accepted</span>}
                              </div>
                              <p style={{ margin: 0, fontSize: '0.8125rem', fontWeight: 500, color: 'var(--color-on-surface)', lineHeight: 1.35 }}>{insight.title}</p>
                              {insight.eventDate && (
                                <p style={{ margin: '2px 0 0', fontSize: '0.6875rem', color: 'var(--color-outline)' }}>
                                  📅 {insight.eventDate}{insight.eventTime ? ` at ${insight.eventTime}` : ''}
                                </p>
                              )}
                              {insight.assignee && (
                                <p style={{ margin: '2px 0 0', fontSize: '0.6875rem', color: 'var(--color-outline)' }}>
                                  👤 {insight.assignee.fullName || insight.assignee.email}
                                </p>
                              )}
                              {insight.sourceQuote && (
                                <p style={{ margin: '4px 0 0', fontSize: '0.6875rem', color: 'var(--color-on-surface-variant)', fontStyle: 'italic', borderLeft: '2px solid var(--color-outline-variant)', paddingLeft: '6px' }}>
                                  "{insight.sourceQuote.length > 80 ? insight.sourceQuote.slice(0, 80) + '…' : insight.sourceQuote}"
                                </p>
                              )}
                            </div>
                          </div>
                          {/* Action row: source navigation + review buttons */}
                          <div style={{ display: 'flex', gap: '6px', justifyContent: 'flex-end', marginTop: '6px', flexWrap: 'wrap' }}>
                            {hasSource && (
                              <button
                                onClick={() => handleNavigateToSource(insight)}
                                title="View original message"
                                style={{ fontSize: '0.625rem', padding: '2px 7px', borderRadius: '4px', border: '1px solid var(--color-outline-variant)', background: 'transparent', cursor: 'pointer', color: 'var(--color-primary)', display: 'flex', alignItems: 'center', gap: '2px' }}
                              >
                                <span className="material-symbols-outlined" style={{ fontSize: '12px' }}>open_in_new</span>
                                View
                              </button>
                            )}
                            {isPending && (
                              <>
                                <button
                                  onClick={() => handleDismissInsight(insight.id)}
                                  disabled={isInFlight}
                                  style={{ fontSize: '0.6875rem', padding: '2px 8px', borderRadius: '4px', border: '1px solid var(--color-outline-variant)', background: 'transparent', cursor: isInFlight ? 'not-allowed' : 'pointer', color: 'var(--color-on-surface-variant)', opacity: isInFlight ? 0.5 : 1 }}
                                >{isInFlight ? '…' : 'Dismiss'}</button>
                                <button
                                  onClick={() => handleAcceptInsight(insight.id)}
                                  disabled={isInFlight}
                                  style={{ fontSize: '0.6875rem', padding: '2px 8px', borderRadius: '4px', border: 'none', background: 'var(--color-primary)', cursor: isInFlight ? 'not-allowed' : 'pointer', color: '#fff', opacity: isInFlight ? 0.5 : 1 }}
                                >{isInFlight ? '…' : 'Accept'}</button>
                              </>
                            )}
                          </div>
                          {cardError && (
                            <p style={{ margin: '4px 0 0', fontSize: '0.625rem', color: 'var(--color-error, #ef4444)' }}>{cardError}</p>
                          )}
                        </div>
                      );
                    })}
                  </div>
                )}
              </>
            ) : (
              /* Summary tab */
              <ConversationSummaryPanel
                summary={summaryData}
                loading={summaryLoading}
                error={summaryError}
                stale={summaryStale}
                onGenerate={handleLoadSummary}
                hasSelection={Boolean(activeChannel)}
                emptySelectionLabel="Select a channel first."
              />
            )}
          </div>
        </aside>

        {/* Channel Members Modal */}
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
