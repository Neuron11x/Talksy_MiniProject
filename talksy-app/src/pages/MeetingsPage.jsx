import { useState, useEffect, useMemo, useCallback, useRef } from 'react';
import { useParams, useNavigate } from 'react-router-dom';
import Sidebar from '../components/Sidebar';
import { useAuth } from '../hooks/useAuth';
import { meetingService } from '../services/meetingService';
import { getWorkspaceMembers } from '../services/workspaceService';

const STATUS_FILTERS = ['All', 'SCHEDULED', 'IN_PROGRESS', 'COMPLETED', 'PAST', 'CANCELLED'];

function formatMeetingDateTime(dateStr) {
  if (!dateStr) return '';
  try {
    const d = new Date(dateStr);
    return d.toLocaleString(undefined, {
      weekday: 'short',
      month: 'short',
      day: 'numeric',
      year: 'numeric',
      hour: '2-digit',
      minute: '2-digit',
    });
  } catch {
    return dateStr;
  }
}

/**
 * Derives the display lifecycle status for a meeting:
 * - Preserves explicit backend states (CANCELLED, COMPLETED, IN_PROGRESS).
 * - Marks SCHEDULED meetings whose scheduled end time has elapsed without starting as PAST.
 * - Keeps transcript processing status strictly separate from meeting lifecycle status.
 */
function getEffectiveMeetingStatus(meeting) {
  if (!meeting) return 'SCHEDULED';
  const rawStatus = meeting.status?.toUpperCase();
  if (rawStatus === 'CANCELLED' || rawStatus === 'COMPLETED' || rawStatus === 'IN_PROGRESS') {
    return rawStatus;
  }

  const endMs = meeting.scheduledEndTime ? new Date(meeting.scheduledEndTime).getTime() : NaN;
  if (!Number.isNaN(endMs) && endMs < Date.now()) {
    return 'PAST';
  }
  return rawStatus || 'SCHEDULED';
}

function getStatusBadgeStyle(status) {
  switch (status?.toUpperCase()) {
    case 'SCHEDULED':
      return { background: 'var(--color-primary-fixed)', color: 'var(--color-on-primary-fixed)', border: '1px solid var(--color-primary)' };
    case 'IN_PROGRESS':
      return { background: 'var(--color-success-container)', color: 'var(--color-on-success-container)', border: '1px solid var(--color-success)' };
    case 'COMPLETED':
      return { background: 'var(--color-surface-container-high)', color: 'var(--color-on-surface-variant)', border: '1px solid var(--color-outline-variant)' };
    case 'PAST':
      return { background: 'var(--color-warning-container)', color: 'var(--color-on-warning-container)', border: '1px solid var(--color-warning)' };
    case 'CANCELLED':
      return { background: 'var(--color-error-container)', color: 'var(--color-on-error-container)', border: '1px solid var(--color-error)' };
    default:
      return { background: 'var(--color-surface-container)', color: 'var(--color-on-surface)', border: '1px solid var(--color-border)' };
  }
}

function getInsightTypeStyle(type) {
  switch (type?.toUpperCase()) {
    case 'TASK':
      return { background: 'var(--color-info-container)', color: 'var(--color-on-info-container)', border: '1px solid var(--color-info)' };
    case 'DEADLINE':
      return { background: 'var(--color-warning-container)', color: 'var(--color-on-warning-container)', border: '1px solid var(--color-warning)' };
    case 'DECISION':
      return { background: 'var(--color-decision-container)', color: 'var(--color-on-decision-container)', border: '1px solid var(--color-decision)' };
    case 'EVENT':
      return { background: 'var(--color-success-container)', color: 'var(--color-on-success-container)', border: '1px solid var(--color-success)' };
    default:
      return { background: 'var(--color-surface-container)', color: 'var(--color-on-surface)', border: '1px solid var(--color-border)' };
  }
}

export default function MeetingsPage() {
  const { user } = useAuth();
  const workspaceId = user?.workspace?.id;
  const { id: urlMeetingId } = useParams();
  const navigate = useNavigate();

  // Meetings list state
  const [meetings, setMeetings] = useState([]);
  const [loadingMeetings, setLoadingMeetings] = useState(true);
  const [meetingError, setMeetingError] = useState(null);
  const [selectedStatus, setSelectedStatus] = useState('All');
  const [searchQuery, setSearchQuery] = useState('');

  // Active meeting detail state
  const [activeMeeting, setActiveMeeting] = useState(null);
  const [loadingDetail, setLoadingDetail] = useState(false);
  const [activeTab, setActiveTab] = useState('overview'); // overview | participants | transcript | insights | summary

  // Workspace members state (for participant selector)
  const [workspaceMembers, setWorkspaceMembers] = useState([]);

  // Sub-resource states for active meeting
  const [participants, setParticipants] = useState([]);
  const [transcript, setTranscript] = useState(null);
  const [transcriptSegments, setTranscriptSegments] = useState([]);
  const [insights, setInsights] = useState([]);
  const [segmentSearch, setSegmentSearch] = useState('');

  // AI Meeting Summary state
  const [aiSummary, setAiSummary] = useState(null);
  const [loadingAiSummary, setLoadingAiSummary] = useState(false);
  const [aiSummaryError, setAiSummaryError] = useState(null);

  // AI Meeting Insights state
  const [generatingInsights, setGeneratingInsights] = useState(false);
  const [insightsError, setInsightsError] = useState(null);

  // Modals & form state
  const [showScheduleModal, setShowScheduleModal] = useState(false);
  const [scheduleForm, setScheduleForm] = useState({
    title: '',
    description: '',
    scheduledStartTime: '',
    scheduledEndTime: '',
    timezone: Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC',
    meetingUrl: '',
    participantIds: [],
  });
  const [isSubmittingSchedule, setIsSubmittingSchedule] = useState(false);
  const [scheduleError, setScheduleError] = useState(null);

  // Participant management
  const [showAddParticipant, setShowAddParticipant] = useState(false);
  const [selectedAddUserId, setSelectedAddUserId] = useState('');
  const [selectedAddRole, setSelectedAddRole] = useState('ATTENDEE');
  const [isAddingParticipant, setIsAddingParticipant] = useState(false);

  // Transcript ingestion state
  const [transcriptInputMode, setTranscriptInputMode] = useState('paste'); // paste | file | media | url
  const [pastedText, setPastedText] = useState('');
  const [selectedFile, setSelectedFile] = useState(null);
  const [selectedMediaFile, setSelectedMediaFile] = useState(null);
  const [recordingUrl, setRecordingUrl] = useState('');
  const [recordingUrlTitle, setRecordingUrlTitle] = useState('');
  const [isIngestingTranscript, setIsIngestingTranscript] = useState(false);
  const [transcriptError, setTranscriptError] = useState(null);
  const [showReplaceTranscript, setShowReplaceTranscript] = useState(false);

  // Audio/Video recording & transcription job state
  const [mediaList, setMediaList] = useState([]);
  const [activeMedia, setActiveMedia] = useState(null);
  const [activeJob, setActiveJob] = useState(null);
  const [isUploadingMedia, setIsUploadingMedia] = useState(false);
  const [isImportingUrl, setIsImportingUrl] = useState(false);
  const [mediaError, setMediaError] = useState(null);

  // Speaker diarization & mapping state
  const [speakers, setSpeakers] = useState([]);
  const [mappingSpeakerLabel, setMappingSpeakerLabel] = useState(null);
  const [mappingParticipantId, setMappingParticipantId] = useState('');
  const [mappingCustomName, setMappingCustomName] = useState('');
  const [isSavingMapping, setIsSavingMapping] = useState(false);
  const [isRetryingDiarization, setIsRetryingDiarization] = useState(false);

  // Load workspace members
  useEffect(() => {
    if (!workspaceId) return;
    getWorkspaceMembers(workspaceId)
      .then((members) => {
        if (Array.isArray(members)) setWorkspaceMembers(members);
      })
      .catch(() => {});
  }, [workspaceId]);

  const loadedMeetingKeyRef = useRef(null);
  const activeDetailRequestIdRef = useRef(0);

  // Load meetings list
  const fetchMeetings = useCallback(async () => {
    if (!workspaceId) return;
    setLoadingMeetings(true);
    setMeetingError(null);
    try {
      const data = await meetingService.listMeetings(workspaceId, {
        search: searchQuery.trim() || undefined,
      });
      setMeetings(Array.isArray(data) ? data : []);
    } catch (err) {
      setMeetingError(err.message || 'Failed to load meetings');
    } finally {
      setLoadingMeetings(false);
    }
  }, [workspaceId, searchQuery]);

  const filteredMeetings = useMemo(() => {
    if (selectedStatus === 'All') return meetings;
    return meetings.filter((m) => getEffectiveMeetingStatus(m) === selectedStatus);
  }, [meetings, selectedStatus]);

  useEffect(() => {
    fetchMeetings();
  }, [fetchMeetings]);

  // Load active meeting detail
  const loadMeetingDetails = useCallback(async (meetingId) => {
    if (!workspaceId || !meetingId) return;
    const requestId = ++activeDetailRequestIdRef.current;
    const isStale = () => activeDetailRequestIdRef.current !== requestId;

    loadedMeetingKeyRef.current = `${workspaceId}:${meetingId}`;
    setLoadingDetail(true);
    setTranscriptError(null);
    setAiSummaryError(null);
    setInsightsError(null);
    setMediaError(null);
    setParticipants([]);
    setInsights([]);
    setTranscript(null);
    setTranscriptSegments([]);
    setSpeakers([]);
    setAiSummary(null);
    setMediaList([]);
    setActiveMedia(null);
    setActiveJob(null);
    setRecordingUrl('');
    setRecordingUrlTitle('');
    setShowReplaceTranscript(false);

    try {
      const [m, parts, ins] = await Promise.all([
        meetingService.getMeeting(workspaceId, meetingId),
        meetingService.listParticipants(workspaceId, meetingId).catch(() => []),
        meetingService.getMeetingInsights(workspaceId, meetingId).catch(() => []),
      ]);
      if (isStale()) return;

      setActiveMeeting(m);
      setParticipants(Array.isArray(parts) ? parts : []);
      setInsights(Array.isArray(ins) ? ins : []);

      // Try fetching transcript
      try {
        const trans = await meetingService.getTranscript(workspaceId, meetingId);
        if (isStale()) return;
        setTranscript(trans);
        if (trans && trans.id) {
          const [segs, spks] = await Promise.all([
            meetingService.getTranscriptSegments(workspaceId, meetingId).catch(() => []),
            meetingService.getSpeakers(workspaceId, meetingId).catch(() => []),
          ]);
          if (isStale()) return;
          setTranscriptSegments(Array.isArray(segs) ? segs : []);
          setSpeakers(Array.isArray(spks) ? spks : []);
        } else {
          setTranscriptSegments([]);
          setSpeakers([]);
        }
      } catch {
        if (isStale()) return;
        setTranscript(null);
        setTranscriptSegments([]);
        setSpeakers([]);
      }

      // Try fetching existing AI summary
      try {
        const sum = await meetingService.getMeetingSummary(workspaceId, meetingId);
        if (isStale()) return;
        setAiSummary(sum);
      } catch {
        if (isStale()) return;
        setAiSummary(null);
      }

      // Try fetching media items
      try {
        const medias = await meetingService.listMedia(workspaceId, meetingId);
        if (isStale()) return;
        const list = Array.isArray(medias) ? medias : [];
        setMediaList(list);
        if (list.length > 0) {
          const latest = list[0];
          setActiveMedia(latest);
          setActiveJob(latest.latestJob || null);
        } else {
          setActiveMedia(null);
          setActiveJob(null);
        }
      } catch {
        if (isStale()) return;
        setMediaList([]);
        setActiveMedia(null);
        setActiveJob(null);
      }
    } catch (err) {
      if (isStale()) return;
      setMeetingError(err.message || 'Failed to load meeting details');
    } finally {
      if (!isStale()) {
        setLoadingDetail(false);
      }
    }
  }, [workspaceId]);

  // Select meeting from URL or list
  useEffect(() => {
    if (!workspaceId || !urlMeetingId) return;
    const key = `${workspaceId}:${urlMeetingId}`;
    if (loadedMeetingKeyRef.current !== key) {
      loadMeetingDetails(urlMeetingId);
    }
  }, [workspaceId, urlMeetingId, loadMeetingDetails]);

  const handleSelectMeeting = (m) => {
    setActiveMeeting(m);
    navigate(`/meetings/${m.id}`);
  };

  // Schedule meeting handler
  const handleScheduleSubmit = async (e) => {
    e.preventDefault();
    if (!scheduleForm.title.trim()) {
      setScheduleError('Title is required');
      return;
    }
    if (!scheduleForm.scheduledStartTime || !scheduleForm.scheduledEndTime) {
      setScheduleError('Start and end times are required');
      return;
    }
    if (new Date(scheduleForm.scheduledStartTime) >= new Date(scheduleForm.scheduledEndTime)) {
      setScheduleError('Start time must be before end time');
      return;
    }

    setIsSubmittingSchedule(true);
    setScheduleError(null);

    // datetime-local inputs produce "yyyy-MM-ddTHH:mm" (no seconds).
    // The backend @JsonFormat requires "yyyy-MM-ddTHH:mm:ss". Append :00.
    const toIsoWithSeconds = (dt) => {
      if (!dt) return dt;
      return dt.length === 16 ? dt + ':00' : dt;
    };

    try {
      const payload = {
        title: scheduleForm.title.trim(),
        description: scheduleForm.description.trim() || null,
        scheduledStartTime: toIsoWithSeconds(scheduleForm.scheduledStartTime),
        scheduledEndTime: toIsoWithSeconds(scheduleForm.scheduledEndTime),
        timezone: scheduleForm.timezone || Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC',
        meetingUrl: scheduleForm.meetingUrl.trim() || null,
        participantIds: scheduleForm.participantIds,
      };

      const created = await meetingService.createMeeting(workspaceId, payload);
      setShowScheduleModal(false);
      setScheduleForm({
        title: '',
        description: '',
        scheduledStartTime: '',
        scheduledEndTime: '',
        timezone: Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC',
        meetingUrl: '',
        participantIds: [],
      });
      await fetchMeetings();
      handleSelectMeeting(created);
    } catch (err) {
      setScheduleError(err.message || 'Failed to create meeting');
    } finally {
      setIsSubmittingSchedule(false);
    }
  };

  // Cancel meeting handler
  const handleCancelMeeting = async () => {
    if (!activeMeeting || !window.confirm('Are you sure you want to cancel this meeting?')) return;
    try {
      const updated = await meetingService.cancelMeeting(workspaceId, activeMeeting.id);
      setActiveMeeting(updated);
      fetchMeetings();
    } catch (err) {
      alert(err.message || 'Failed to cancel meeting');
    }
  };

  // Add participant handler
  const handleAddParticipant = async (e) => {
    e.preventDefault();
    if (!selectedAddUserId) return;
    setIsAddingParticipant(true);
    try {
      await meetingService.addParticipant(workspaceId, activeMeeting.id, {
        userId: Number(selectedAddUserId),
        role: selectedAddRole,
      });
      setShowAddParticipant(false);
      setSelectedAddUserId('');
      const updatedParticipants = await meetingService.listParticipants(workspaceId, activeMeeting.id);
      setParticipants(updatedParticipants);
    } catch (err) {
      alert(err.message || 'Failed to add participant');
    } finally {
      setIsAddingParticipant(false);
    }
  };

  // Remove participant handler
  const handleRemoveParticipant = async (userId) => {
    if (!window.confirm('Remove this participant from the meeting?')) return;
    try {
      await meetingService.removeParticipant(workspaceId, activeMeeting.id, userId);
      setParticipants((prev) => prev.filter((p) => p.user?.id !== userId));
    } catch (err) {
      alert(err.message || 'Failed to remove participant');
    }
  };

  // Transcript submission handler
  const handleTranscriptSubmit = async (e) => {
    e.preventDefault();
    if (transcriptInputMode === 'paste' && !pastedText.trim()) {
      setTranscriptError('Please paste transcript text');
      return;
    }
    if (transcriptInputMode === 'file' && !selectedFile) {
      setTranscriptError('Please select a .txt, .vtt, or .srt file');
      return;
    }

    setIsIngestingTranscript(true);
    setTranscriptError(null);
    try {
      let result;
      if (transcriptInputMode === 'paste') {
        result = await meetingService.ingestPastedText(workspaceId, activeMeeting.id, {
          text: pastedText.trim(),
          language: 'en',
        });
      } else {
        result = await meetingService.ingestUploadedFile(workspaceId, activeMeeting.id, selectedFile);
      }

      setTranscript(result);
      setPastedText('');
      setSelectedFile(null);
      setShowReplaceTranscript(false);

      // Refresh details and insights
      await loadMeetingDetails(activeMeeting.id);
      await fetchMeetings();
    } catch (err) {
      setTranscriptError(err.message || 'Failed to process transcript');
    } finally {
      setIsIngestingTranscript(false);
    }
  };

  // Polling for active transcription job
  useEffect(() => {
    if (!activeJob || !activeMedia || !workspaceId || !activeMeeting) return;
    const terminalStatuses = ['COMPLETED', 'FAILED'];
    if (terminalStatuses.includes(activeJob.status)) return;

    let cancelled = false;
    const pollingMeetingId = activeMeeting.id;
    const pollingMediaId = activeMedia.id;

    const interval = setInterval(async () => {
      try {
        const media = await meetingService.getMedia(workspaceId, pollingMeetingId, pollingMediaId);
        if (cancelled) return;
        if (media && media.latestJob) {
          setActiveMedia(media);
          setActiveJob(media.latestJob);
          setMediaList((prev) => prev.map((item) => (item.id === media.id ? media : item)));
          if (media.latestJob.status === 'COMPLETED') {
            clearInterval(interval);
            const [trans, ins, spks] = await Promise.all([
              meetingService.getTranscript(workspaceId, pollingMeetingId).catch(() => null),
              meetingService.getMeetingInsights(workspaceId, pollingMeetingId).catch(() => []),
              meetingService.getSpeakers(workspaceId, pollingMeetingId).catch(() => []),
            ]);
            if (cancelled) return;
            setTranscript(trans);
            if (trans && trans.id) {
              const segs = await meetingService.getTranscriptSegments(workspaceId, pollingMeetingId).catch(() => []);
              if (cancelled) return;
              setTranscriptSegments(Array.isArray(segs) ? segs : []);
            }
            setInsights(Array.isArray(ins) ? ins : []);
            setSpeakers(Array.isArray(spks) ? spks : []);
            setShowReplaceTranscript(false);
          } else if (media.latestJob.status === 'FAILED') {
            clearInterval(interval);
          }
        }
      } catch {
        // quiet fail on transient polling errors
      }
    }, 2000);

    return () => {
      cancelled = true;
      clearInterval(interval);
    };
  }, [activeJob, activeMedia, workspaceId, activeMeeting]);

  const urlPreview = useMemo(() => {
    const trimmed = recordingUrl.trim();
    if (!trimmed) {
      return { valid: false, empty: true };
    }
    let parsed;
    try {
      parsed = new URL(trimmed);
    } catch {
      return { valid: false, error: 'Enter a valid URL starting with https://' };
    }
    if (parsed.protocol !== 'https:') {
      return { valid: false, error: 'Only HTTPS recording URLs are supported for security.' };
    }
    if (parsed.username || parsed.password) {
      return { valid: false, error: 'URLs containing embedded credentials are not allowed.' };
    }
    const host = parsed.hostname.toLowerCase();
    if (
      host === 'localhost' ||
      host.endsWith('.localhost') ||
      host.endsWith('.local') ||
      host.endsWith('.internal')
    ) {
      return { valid: false, error: 'Local and internal network URLs are blocked for security.' };
    }

    const pathSegments = parsed.pathname.split('/').filter(Boolean);
    const filename = pathSegments.length > 0 ? decodeURIComponent(pathSegments[pathSegments.length - 1]) : 'remote-recording';
    const extMatch = filename.match(/\.([a-z0-9]+)$/i);
    const ext = extMatch ? extMatch[1].toLowerCase() : '';

    const audioExts = ['mp3', 'wav', 'm4a', 'aac', 'flac', 'ogg', 'opus'];
    const videoExts = ['mp4', 'mov', 'mkv', 'webm', 'avi'];
    const captionExts = ['vtt', 'srt'];

    let provider = 'DIRECT_HTTPS';
    let unsupportedReason = null;
    if (host === 'youtu.be' || host.endsWith('youtube.com') || host.endsWith('youtube-nocookie.com')) {
      provider = 'YOUTUBE';
      unsupportedReason = 'YouTube web URLs do not provide direct unauthenticated media streams. Download the recording and upload it via Upload Recording, or use a direct HTTPS media link.';
    } else if (host === 'drive.google.com' || host === 'docs.google.com') {
      provider = 'GOOGLE_DRIVE';
      unsupportedReason = 'Google Drive share links require Google authentication/confirmation pages. Download the recording file and upload it via Upload Recording, or use a direct HTTPS media link.';
    } else if (host === 'meet.google.com') {
      provider = 'GOOGLE_MEET';
      unsupportedReason = 'Google Meet URLs are live meeting links, not direct recording downloads. Export the MP4/transcript from Drive and upload it.';
    } else if ((host === 'zoom.us' || host.endsWith('.zoom.us')) && !audioExts.includes(ext) && !videoExts.includes(ext) && !captionExts.includes(ext)) {
      provider = 'ZOOM';
      unsupportedReason = 'Zoom web/cloud recording share pages require Zoom authentication or passcodes. Download the MP4/M4A file from Zoom or use a direct media CDN link.';
    }

    let mediaKind = 'Direct HTTPS Stream';
    if (videoExts.includes(ext)) mediaKind = `Video (.${ext.toUpperCase()})`;
    else if (audioExts.includes(ext)) mediaKind = `Audio (.${ext.toUpperCase()})`;
    else if (captionExts.includes(ext)) mediaKind = `Captions (.${ext.toUpperCase()})`;

    return {
      valid: !unsupportedReason,
      error: unsupportedReason,
      provider,
      host,
      filename,
      mediaKind,
    };
  }, [recordingUrl]);

  const handleMediaSubmit = async (e) => {
    e.preventDefault();
    if (!selectedMediaFile) {
      setMediaError('Please select an audio or video file to upload');
      return;
    }

    setIsUploadingMedia(true);
    setMediaError(null);
    try {
      const response = await meetingService.uploadMedia(workspaceId, activeMeeting.id, selectedMediaFile);
      if (response && response.media) {
        setActiveMedia(response.media);
        setActiveJob(response.job);
        setMediaList((prev) => [response.media, ...prev]);
        setSelectedMediaFile(null);
      }
    } catch (err) {
      setMediaError(err.message || 'Failed to upload media recording');
    } finally {
      setIsUploadingMedia(false);
    }
  };

  const handleImportUrlSubmit = async (e) => {
    e.preventDefault();
    const trimmedUrl = recordingUrl.trim();
    if (!trimmedUrl) {
      setMediaError('Please paste a meeting recording URL to import');
      return;
    }
    if (!urlPreview.valid) {
      setMediaError(urlPreview.error || 'Please provide a valid public HTTPS recording URL');
      return;
    }

    setIsImportingUrl(true);
    setMediaError(null);
    try {
      const response = await meetingService.importMediaFromUrl(
        workspaceId,
        activeMeeting.id,
        trimmedUrl,
        recordingUrlTitle
      );
      if (response && response.media) {
        setActiveMedia(response.media);
        setActiveJob(response.job);
        setMediaList((prev) => [response.media, ...prev.filter((item) => item.id !== response.media.id)]);
        setRecordingUrl('');
        setRecordingUrlTitle('');
      }
    } catch (err) {
      setMediaError(err.message || 'Failed to import recording from URL');
    } finally {
      setIsImportingUrl(false);
    }
  };

  const handleRetryJob = async (mediaId) => {
    if (!workspaceId || !activeMeeting || !mediaId) return;
    setMediaError(null);
    try {
      const retriedJob = await meetingService.retryTranscriptionJob(workspaceId, activeMeeting.id, mediaId);
      setActiveJob(retriedJob);
      setMediaList((prev) => prev.map((item) => (
        item.id === mediaId ? { ...item, latestJob: retriedJob } : item
      )));
    } catch (err) {
      setMediaError(err.message || 'Failed to retry transcription');
    }
  };

  const handleRetryDiarization = async (mediaId) => {
    if (!workspaceId || !activeMeeting || !mediaId) return;
    setIsRetryingDiarization(true);
    try {
      const updatedJob = await meetingService.retryDiarization(workspaceId, activeMeeting.id, mediaId);
      setActiveJob(updatedJob);
    } catch (err) {
      alert(err.message || 'Failed to retry diarization');
    } finally {
      setIsRetryingDiarization(false);
    }
  };

  const handleSaveSpeakerMapping = async (speakerLabel) => {
    if (!workspaceId || !activeMeeting || !speakerLabel) return;
    if (!mappingParticipantId && !mappingCustomName.trim()) {
      alert('Please select a meeting participant or enter a custom display name.');
      return;
    }
    setIsSavingMapping(true);
    try {
      await meetingService.saveSpeakerMapping(workspaceId, activeMeeting.id, speakerLabel, {
        participantId: mappingParticipantId ? Number(mappingParticipantId) : null,
        customDisplayLabel: mappingCustomName.trim() || null,
      });
      setMappingSpeakerLabel(null);
      setMappingParticipantId('');
      setMappingCustomName('');

      // Reload speakers, segments and insights
      const [spks, segs, ins] = await Promise.all([
        meetingService.getSpeakers(workspaceId, activeMeeting.id).catch(() => []),
        meetingService.getTranscriptSegments(workspaceId, activeMeeting.id).catch(() => []),
        meetingService.getMeetingInsights(workspaceId, activeMeeting.id).catch(() => []),
      ]);
      setSpeakers(Array.isArray(spks) ? spks : []);
      setTranscriptSegments(Array.isArray(segs) ? segs : []);
      setInsights(Array.isArray(ins) ? ins : []);
    } catch (err) {
      alert(err.message || 'Failed to save speaker mapping');
    } finally {
      setIsSavingMapping(false);
    }
  };

  const handleDeleteSpeakerMapping = async (speakerLabel) => {
    if (!workspaceId || !activeMeeting || !speakerLabel) return;
    if (!window.confirm(`Revert mapping for ${speakerLabel} back to anonymous?`)) return;
    setIsSavingMapping(true);
    try {
      await meetingService.deleteSpeakerMapping(workspaceId, activeMeeting.id, speakerLabel);
      if (mappingSpeakerLabel === speakerLabel) {
        setMappingSpeakerLabel(null);
        setMappingParticipantId('');
        setMappingCustomName('');
      }
      const [spks, segs, ins] = await Promise.all([
        meetingService.getSpeakers(workspaceId, activeMeeting.id).catch(() => []),
        meetingService.getTranscriptSegments(workspaceId, activeMeeting.id).catch(() => []),
        meetingService.getMeetingInsights(workspaceId, activeMeeting.id).catch(() => []),
      ]);
      setSpeakers(Array.isArray(spks) ? spks : []);
      setTranscriptSegments(Array.isArray(segs) ? segs : []);
      setInsights(Array.isArray(ins) ? ins : []);
    } catch (err) {
      alert(err.message || 'Failed to remove speaker mapping');
    } finally {
      setIsSavingMapping(false);
    }
  };

  const handleGenerateSummary = async () => {
    if (!workspaceId || !activeMeeting?.id || loadingAiSummary) return;
    setLoadingAiSummary(true);
    setAiSummaryError(null);
    try {
      const result = await meetingService.generateSummary(workspaceId, activeMeeting.id);
      setAiSummary(result);
    } catch (err) {
      setAiSummaryError(err.message || 'Failed to generate summary.');
    } finally {
      setLoadingAiSummary(false);
    }
  };

  const handleGenerateInsights = async () => {
    if (!workspaceId || !activeMeeting?.id || generatingInsights) return;
    setGeneratingInsights(true);
    setInsightsError(null);
    try {
      const result = await meetingService.generateMeetingInsights(workspaceId, activeMeeting.id);
      setInsights(Array.isArray(result) ? result : []);
    } catch (err) {
      setInsightsError(err.message || 'Failed to generate insights.');
    } finally {
      setGeneratingInsights(false);
    }
  };

  const scrollToSegment = (segmentId) => {
    setActiveTab('transcript');
    setTimeout(() => {
      const el = document.getElementById(`seg-${segmentId}`);
      if (el) {
        el.scrollIntoView({ behavior: 'smooth', block: 'center' });
        el.style.boxShadow = '0 0 0 2px var(--color-primary)';
        setTimeout(() => {
          el.style.boxShadow = 'none';
        }, 2000);
      }
    }, 150);
  };

  // Filtered segments
  const filteredSegments = useMemo(() => {
    if (!segmentSearch.trim()) return transcriptSegments;
    const q = segmentSearch.toLowerCase();
    return transcriptSegments.filter(
      (s) =>
        s.content?.toLowerCase().includes(q) ||
        s.speakerLabel?.toLowerCase().includes(q)
    );
  }, [transcriptSegments, segmentSearch]);

  // Executive summary roll-up
  const summaryDecisions = useMemo(() => {
    return insights.filter((i) => i.insightType === 'DECISION');
  }, [insights]);

  const summaryTasks = useMemo(() => {
    return insights.filter((i) => i.insightType === 'TASK');
  }, [insights]);

  const activeMeetingEffectiveStatus = activeMeeting ? getEffectiveMeetingStatus(activeMeeting) : null;

  return (
    <div className="app-layout">
      <Sidebar />

      <main style={{ marginLeft: '256px', flex: 1, minWidth: 0, display: 'flex', height: '100vh', overflow: 'hidden', background: 'var(--color-surface)' }}>
        {/* Left column: Meetings list */}
        <div
          style={{
            width: '360px',
            flexShrink: 0,
            borderRight: '1px solid var(--color-border)',
            background: 'var(--color-surface-container-lowest)',
            display: 'flex',
            flexDirection: 'column',
            height: '100%',
            minHeight: 0,
          }}
        >
          {/* Header */}
          <div style={{ padding: '1.25rem 1rem 0.75rem', borderBottom: '1px solid var(--color-border)', display: 'flex', flexDirection: 'column', gap: '0.75rem' }}>
            <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
              <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
                <span className="material-symbols-outlined" style={{ fontSize: '22px', color: 'var(--color-primary)' }}>
                  video_camera_front
                </span>
                <h1 style={{ margin: 0, fontSize: '1.125rem', fontWeight: 700, color: 'var(--color-on-surface)' }}>
                  Meetings
                </h1>
              </div>
              <button
                className="btn btn-primary"
                style={{ padding: '6px 12px', fontSize: '0.8125rem', gap: '4px' }}
                onClick={() => {
                  setScheduleError(null);
                  setShowScheduleModal(true);
                }}
              >
                <span className="material-symbols-outlined" style={{ fontSize: '16px' }}>add</span>
                Schedule
              </button>
            </div>

            {/* Search */}
            <div style={{ position: 'relative' }}>
              <span className="material-symbols-outlined" style={{ position: 'absolute', left: '8px', top: '7px', fontSize: '18px', color: 'var(--color-on-surface-variant)' }}>
                search
              </span>
              <input
                type="text"
                placeholder="Search meetings..."
                value={searchQuery}
                onChange={(e) => setSearchQuery(e.target.value)}
                className="meeting-input"
                style={{ padding: '6px 12px 6px 32px' }}
              />
            </div>

            {/* Status filters */}
            <div style={{ display: 'flex', gap: '6px', overflowX: 'auto', paddingBottom: '2px' }}>
              {STATUS_FILTERS.map((st) => (
                <button
                  key={st}
                  onClick={() => setSelectedStatus(st)}
                  style={{
                    padding: '4px 10px',
                    borderRadius: '99px',
                    border: 'none',
                    cursor: 'pointer',
                    fontSize: '0.75rem',
                    fontWeight: 600,
                    whiteSpace: 'nowrap',
                    background: selectedStatus === st ? 'var(--color-primary)' : 'var(--color-surface-container-low)',
                    color: selectedStatus === st ? 'var(--color-on-primary)' : 'var(--color-on-surface-variant)',
                    transition: 'background 0.15s ease, color 0.15s ease',
                  }}
                >
                  {st === 'All' ? 'All' : st.replace('_', ' ')}
                </button>
              ))}
            </div>
          </div>

          {/* List items */}
          <div style={{ flex: 1, minHeight: 0, overflowY: 'auto', padding: '0.5rem' }}>
            {loadingMeetings ? (
              <div style={{ padding: '2rem', textAlign: 'center', color: 'var(--color-on-surface-variant)' }}>
                Loading meetings...
              </div>
            ) : meetingError ? (
              <div style={{ padding: '1rem', color: 'var(--color-error)', fontSize: '0.8125rem' }}>
                {meetingError}
              </div>
            ) : filteredMeetings.length === 0 ? (
              <div style={{ padding: '3rem 1.5rem', textAlign: 'center', color: 'var(--color-on-surface-variant)' }}>
                <span className="material-symbols-outlined" style={{ fontSize: '36px', marginBottom: '8px', opacity: 0.5 }}>
                  event_busy
                </span>
                <p style={{ margin: 0, fontWeight: 600, color: 'var(--color-on-surface)' }}>No meetings found</p>
                <p style={{ margin: '4px 0 0', fontSize: '0.75rem' }}>Schedule a meeting to begin transcribing.</p>
              </div>
            ) : (
              filteredMeetings.map((m) => {
                const isSelected = activeMeeting?.id === m.id;
                const effectiveStatus = getEffectiveMeetingStatus(m);
                const badgeStyle = getStatusBadgeStyle(effectiveStatus);

                return (
                  <div
                    key={m.id}
                    onClick={() => handleSelectMeeting(m)}
                    className={`meeting-list-card ${isSelected ? 'selected' : ''}`}
                  >
                    <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: '8px', marginBottom: '6px' }}>
                      <span style={{ fontWeight: 700, fontSize: '0.875rem', color: 'var(--color-on-surface)', overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap', flex: 1, minWidth: 0 }}>
                        {m.title}
                      </span>
                      <span
                        style={{
                          fontSize: '0.6875rem',
                          fontWeight: 700,
                          padding: '2px 8px',
                          borderRadius: '99px',
                          textTransform: 'uppercase',
                          flexShrink: 0,
                          ...badgeStyle,
                        }}
                      >
                        {effectiveStatus.replace('_', ' ')}
                      </span>
                    </div>

                    <div style={{ display: 'flex', alignItems: 'center', gap: '6px', fontSize: '0.75rem', color: 'var(--color-on-surface-variant)', marginBottom: '6px' }}>
                      <span className="material-symbols-outlined" style={{ fontSize: '14px' }}>schedule</span>
                      <span>{formatMeetingDateTime(m.scheduledStartTime)}</span>
                    </div>

                    <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', fontSize: '0.75rem', color: 'var(--color-on-surface-variant)' }}>
                      <div style={{ display: 'flex', alignItems: 'center', gap: '4px' }}>
                        <span className="material-symbols-outlined" style={{ fontSize: '14px' }}>group</span>
                        <span>{m.participantCount} attendee{m.participantCount !== 1 ? 's' : ''}</span>
                      </div>

                      {m.hasTranscript ? (
                        <span style={{ display: 'flex', alignItems: 'center', gap: '4px', color: 'var(--color-success)', fontWeight: 600 }}>
                          <span className="material-symbols-outlined" style={{ fontSize: '14px' }}>description</span>
                          {m.transcriptStatus || 'Transcript'}
                        </span>
                      ) : (
                        <span style={{ color: 'var(--color-outline)' }}>No transcript</span>
                      )}
                    </div>
                  </div>
                );
              })
            )}
          </div>
        </div>

        {/* Right column: Meeting Detail View */}
        <div style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', height: '100%', overflow: 'hidden' }}>
          {activeMeeting ? (
            <>
              {/* Meeting Header */}
              <div
                style={{
                  padding: '1.25rem 1.5rem',
                  borderBottom: '1px solid var(--color-border)',
                  background: 'var(--color-surface-container-lowest)',
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'space-between',
                  gap: '12px',
                  flexShrink: 0,
                }}
              >
                <div style={{ minWidth: 0 }}>
                  <div style={{ display: 'flex', alignItems: 'center', gap: '10px', marginBottom: '4px', flexWrap: 'wrap' }}>
                    <h2 style={{ margin: 0, fontSize: '1.25rem', fontWeight: 700, color: 'var(--color-on-surface)' }}>
                      {activeMeeting.title}
                    </h2>
                    <span
                      style={{
                        fontSize: '0.75rem',
                        fontWeight: 700,
                        padding: '3px 10px',
                        borderRadius: '99px',
                        ...getStatusBadgeStyle(activeMeetingEffectiveStatus),
                      }}
                    >
                      {activeMeetingEffectiveStatus?.replace('_', ' ')}
                    </span>
                  </div>
                  <div style={{ display: 'flex', alignItems: 'center', gap: '12px', fontSize: '0.8125rem', color: 'var(--color-on-surface-variant)', flexWrap: 'wrap' }}>
                    <span>{formatMeetingDateTime(activeMeeting.scheduledStartTime)} – {formatMeetingDateTime(activeMeeting.scheduledEndTime)} ({activeMeeting.timezone || 'UTC'})</span>
                    {activeMeeting.meetingUrl && (
                      <a
                        href={activeMeeting.meetingUrl}
                        target="_blank"
                        rel="noreferrer"
                        style={{ display: 'flex', alignItems: 'center', gap: '4px', color: 'var(--color-primary)', textDecoration: 'none', fontWeight: 600 }}
                      >
                        <span className="material-symbols-outlined" style={{ fontSize: '15px' }}>open_in_new</span>
                        Join Link
                      </a>
                    )}
                  </div>
                </div>

                <div style={{ display: 'flex', alignItems: 'center', gap: '8px', flexShrink: 0 }}>
                  {activeMeeting.status !== 'CANCELLED' && (
                    <button
                      className="btn"
                      onClick={handleCancelMeeting}
                      style={{ padding: '6px 12px', fontSize: '0.8125rem', background: 'var(--color-error-container)', color: 'var(--color-on-error-container)', border: '1px solid var(--color-error)' }}
                    >
                      Cancel Meeting
                    </button>
                  )}
                  <button
                    className="btn"
                    onClick={() => loadMeetingDetails(activeMeeting.id)}
                    title="Refresh"
                    style={{ padding: '6px', background: 'var(--color-surface-container)', color: 'var(--color-on-surface)', border: '1px solid var(--color-border)' }}
                  >
                    <span className="material-symbols-outlined" style={{ fontSize: '18px' }}>refresh</span>
                  </button>
                </div>
              </div>

              {/* Navigation Tabs */}
              <div
                style={{
                  display: 'flex',
                  gap: '24px',
                  padding: '0 1.5rem',
                  borderBottom: '1px solid var(--color-border)',
                  background: 'var(--color-surface-container-lowest)',
                  flexShrink: 0,
                  overflowX: 'auto',
                }}
              >
                {[
                  { id: 'overview', label: 'Overview', icon: 'info' },
                  { id: 'participants', label: `Participants (${participants.length})`, icon: 'group' },
                  { id: 'transcript', label: transcript ? `Transcript (${transcriptSegments.length})` : 'Transcript', icon: 'description' },
                  { id: 'insights', label: `Insights (${insights.length})`, icon: 'psychology' },
                  { id: 'summary', label: 'Summary', icon: 'summarize' },
                ].map((tab) => {
                  const isActive = activeTab === tab.id;
                  return (
                    <button
                      key={tab.id}
                      onClick={() => setActiveTab(tab.id)}
                      style={{
                        padding: '12px 4px',
                        border: 'none',
                        borderBottom: isActive ? '2px solid var(--color-primary)' : '2px solid transparent',
                        background: 'transparent',
                        cursor: 'pointer',
                        fontSize: '0.875rem',
                        fontWeight: isActive ? 700 : 500,
                        color: isActive ? 'var(--color-primary)' : 'var(--color-on-surface-variant)',
                        display: 'flex',
                        alignItems: 'center',
                        gap: '6px',
                        whiteSpace: 'nowrap',
                      }}
                    >
                      <span className="material-symbols-outlined" style={{ fontSize: '18px' }}>{tab.icon}</span>
                      {tab.label}
                    </button>
                  );
                })}
              </div>

              {/* Tab Content Area */}
              <div style={{ flex: 1, minHeight: 0, overflowY: 'auto', padding: '1.5rem' }}>
                {loadingDetail ? (
                  <div style={{ textAlign: 'center', padding: '3rem', color: 'var(--color-on-surface-variant)' }}>
                    Loading meeting details...
                  </div>
                ) : (
                  <>
                    {/* TAB 1: OVERVIEW */}
                    {activeTab === 'overview' && (
                      <div style={{ display: 'flex', flexDirection: 'column', gap: '1.5rem', maxWidth: '800px' }}>
                        <div className="meeting-panel-card" style={{ padding: '1.25rem' }}>
                          <h3 style={{ margin: '0 0 1rem', fontSize: '1rem', fontWeight: 700, color: 'var(--color-on-surface)' }}>
                            Meeting Details
                          </h3>
                          <div style={{ display: 'grid', gridTemplateColumns: 'repeat(2, 1fr)', gap: '1rem' }}>
                            <div>
                              <div className="meeting-field-label">ORGANIZER</div>
                              <div style={{ fontSize: '0.875rem', fontWeight: 600, color: 'var(--color-on-surface)', marginTop: '4px' }}>
                                {activeMeeting.createdBy?.fullName || activeMeeting.createdBy?.displayName || activeMeeting.createdBy?.email || 'Unknown'}
                              </div>
                            </div>
                            <div>
                              <div className="meeting-field-label">TIMEZONE</div>
                              <div style={{ fontSize: '0.875rem', fontWeight: 600, color: 'var(--color-on-surface)', marginTop: '4px' }}>
                                {activeMeeting.timezone || 'UTC'}
                              </div>
                            </div>
                            <div>
                              <div className="meeting-field-label">SCHEDULED START</div>
                              <div style={{ fontSize: '0.875rem', color: 'var(--color-on-surface)', marginTop: '4px' }}>
                                {formatMeetingDateTime(activeMeeting.scheduledStartTime)}
                              </div>
                            </div>
                            <div>
                              <div className="meeting-field-label">SCHEDULED END</div>
                              <div style={{ fontSize: '0.875rem', color: 'var(--color-on-surface)', marginTop: '4px' }}>
                                {formatMeetingDateTime(activeMeeting.scheduledEndTime)}
                              </div>
                            </div>
                          </div>

                          {activeMeeting.description && (
                            <div style={{ marginTop: '1.25rem', paddingTop: '1rem', borderTop: '1px solid var(--color-border)' }}>
                              <div className="meeting-field-label">DESCRIPTION</div>
                              <div style={{ fontSize: '0.875rem', color: 'var(--color-on-surface)', marginTop: '4px', whiteSpace: 'pre-wrap' }}>
                                {activeMeeting.description}
                              </div>
                            </div>
                          )}
                        </div>

                        {/* Quick Stats Grid */}
                        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(3, 1fr)', gap: '1rem' }}>
                          <div className="meeting-stat-card">
                            <div style={{ fontSize: '1.5rem', fontWeight: 800, color: 'var(--color-primary)' }}>
                              {participants.length}
                            </div>
                            <div style={{ fontSize: '0.75rem', fontWeight: 500, color: 'var(--color-on-surface-variant)', marginTop: '4px' }}>Participants</div>
                          </div>
                          <div className="meeting-stat-card">
                            <div style={{ fontSize: '1.5rem', fontWeight: 800, color: 'var(--color-primary)' }}>
                              {transcriptSegments.length}
                            </div>
                            <div style={{ fontSize: '0.75rem', fontWeight: 500, color: 'var(--color-on-surface-variant)', marginTop: '4px' }}>Transcript Segments</div>
                          </div>
                          <div className="meeting-stat-card">
                            <div style={{ fontSize: '1.5rem', fontWeight: 800, color: 'var(--color-primary)' }}>
                              {insights.length}
                            </div>
                            <div style={{ fontSize: '0.75rem', fontWeight: 500, color: 'var(--color-on-surface-variant)', marginTop: '4px' }}>Actionable Insights</div>
                          </div>
                        </div>
                      </div>
                    )}

                    {/* TAB 2: PARTICIPANTS */}
                    {activeTab === 'participants' && (
                      <div style={{ maxWidth: '800px', display: 'flex', flexDirection: 'column', gap: '1rem' }}>
                        <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
                          <h3 style={{ margin: 0, fontSize: '1rem', fontWeight: 700, color: 'var(--color-on-surface)' }}>
                            Meeting Participants
                          </h3>
                          <button
                            className="btn btn-primary"
                            style={{ padding: '6px 12px', fontSize: '0.8125rem', gap: '4px' }}
                            onClick={() => setShowAddParticipant(true)}
                          >
                            <span className="material-symbols-outlined" style={{ fontSize: '16px' }}>person_add</span>
                            Add Participant
                          </button>
                        </div>

                        {/* Add participant inline panel */}
                        {showAddParticipant && (
                          <form
                            onSubmit={handleAddParticipant}
                            className="meeting-panel-card"
                            style={{
                              padding: '1rem',
                              border: '1.5px solid var(--color-primary)',
                              display: 'flex',
                              alignItems: 'center',
                              gap: '12px',
                            }}
                          >
                            <div style={{ flex: 1 }}>
                              <label style={{ display: 'block', fontSize: '0.75rem', fontWeight: 600, color: 'var(--color-on-surface-variant)', marginBottom: '4px' }}>Select Member</label>
                              <select
                                value={selectedAddUserId}
                                onChange={(e) => setSelectedAddUserId(e.target.value)}
                                className="meeting-input"
                                style={{ padding: '6px 10px' }}
                                required
                              >
                                <option value="">-- Choose Workspace Member --</option>
                                {workspaceMembers
                                  .filter((m) => !participants.some((p) => p.user?.id === m.id))
                                  .map((m) => (
                                    <option key={m.id} value={m.id}>
                                      {m.fullName || m.email} ({m.email})
                                    </option>
                                  ))}
                              </select>
                            </div>

                            <div style={{ width: '140px' }}>
                              <label style={{ display: 'block', fontSize: '0.75rem', fontWeight: 600, color: 'var(--color-on-surface-variant)', marginBottom: '4px' }}>Role</label>
                              <select
                                value={selectedAddRole}
                                onChange={(e) => setSelectedAddRole(e.target.value)}
                                className="meeting-input"
                                style={{ padding: '6px 10px' }}
                              >
                                <option value="ATTENDEE">Attendee</option>
                                <option value="PRESENTER">Presenter</option>
                                <option value="ORGANIZER">Organizer</option>
                              </select>
                            </div>

                            <div style={{ display: 'flex', gap: '6px', alignSelf: 'flex-end' }}>
                              <button
                                type="submit"
                                className="btn btn-primary"
                                style={{ padding: '6px 12px', fontSize: '0.8125rem' }}
                                disabled={isAddingParticipant}
                              >
                                {isAddingParticipant ? 'Adding...' : 'Add'}
                              </button>
                              <button
                                type="button"
                                className="btn btn-secondary"
                                style={{ padding: '6px 12px', fontSize: '0.8125rem' }}
                                onClick={() => setShowAddParticipant(false)}
                              >
                                Cancel
                              </button>
                            </div>
                          </form>
                        )}

                        <div style={{ display: 'flex', flexDirection: 'column', gap: '8px' }}>
                          {participants.map((p) => (
                            <div
                              key={p.id}
                              className="meeting-panel-card"
                              style={{
                                padding: '12px 16px',
                                display: 'flex',
                                alignItems: 'center',
                                justifyContent: 'space-between',
                              }}
                            >
                              <div style={{ display: 'flex', alignItems: 'center', gap: '12px' }}>
                                <div
                                  style={{
                                    width: '36px',
                                    height: '36px',
                                    borderRadius: '50%',
                                    background: p.user?.avatarColor || 'var(--color-primary-fixed)',
                                    color: p.user?.avatarColor ? '#ffffff' : 'var(--color-on-primary-fixed)',
                                    display: 'flex',
                                    alignItems: 'center',
                                    justifyContent: 'center',
                                    fontWeight: 700,
                                    fontSize: '0.875rem',
                                  }}
                                >
                                  {p.user?.initials || p.user?.fullName?.charAt(0) || 'U'}
                                </div>
                                <div>
                                  <div style={{ fontWeight: 600, color: 'var(--color-on-surface)' }}>
                                    {p.user?.fullName || p.user?.displayName || p.user?.email}
                                  </div>
                                  <div style={{ fontSize: '0.75rem', color: 'var(--color-on-surface-variant)' }}>
                                    {p.user?.email}
                                  </div>
                                </div>
                              </div>

                              <div style={{ display: 'flex', alignItems: 'center', gap: '12px' }}>
                                <span
                                  style={{
                                    fontSize: '0.6875rem',
                                    fontWeight: 700,
                                    padding: '2px 8px',
                                    borderRadius: '99px',
                                    background: p.role === 'HOST' ? 'var(--color-primary-fixed)' : 'var(--color-surface-container)',
                                    color: p.role === 'HOST' ? 'var(--color-on-primary-fixed)' : 'var(--color-on-surface-variant)',
                                  }}
                                >
                                  {p.role}
                                </span>

                                {p.role !== 'HOST' && activeMeeting.createdBy?.id === user?.id && (
                                  <button
                                    onClick={() => handleRemoveParticipant(p.user?.id)}
                                    title="Remove participant"
                                    style={{ border: 'none', background: 'transparent', cursor: 'pointer', color: 'var(--color-error)' }}
                                  >
                                    <span className="material-symbols-outlined" style={{ fontSize: '18px' }}>delete</span>
                                  </button>
                                )}
                              </div>
                            </div>
                          ))}
                        </div>
                      </div>
                    )}

                    {/* TAB 3: TRANSCRIPT */}
                    {activeTab === 'transcript' && (
                      <div style={{ maxWidth: '900px', display: 'flex', flexDirection: 'column', gap: '1.5rem' }}>
                        {/* Live transcription job status tracker */}
                        {activeJob && (
                          <div
                            style={{
                              background: activeJob.status === 'FAILED' ? 'var(--color-error-container)' : 'var(--color-surface-container-low)',
                              borderRadius: '0.5rem',
                              border: `1px solid ${activeJob.status === 'FAILED' ? 'var(--color-error)' : 'var(--color-border)'}`,
                              padding: '1rem 1.25rem',
                              display: 'flex',
                              flexDirection: 'column',
                              gap: '0.75rem',
                            }}
                          >
                            <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
                              <div style={{ display: 'flex', alignItems: 'center', gap: '10px' }}>
                                <span
                                  className="material-symbols-outlined"
                                  style={{
                                    fontSize: '22px',
                                    color: activeJob.status === 'FAILED' ? 'var(--color-error)' : activeJob.status === 'COMPLETED' ? 'var(--color-success)' : 'var(--color-primary)',
                                  }}
                                >
                                  {activeJob.status === 'FAILED' ? 'error' : activeJob.status === 'COMPLETED' ? 'check_circle' : 'hourglass_top'}
                                </span>
                                <div>
                                  <div style={{ fontSize: '0.875rem', fontWeight: 700, color: 'var(--color-on-surface)' }}>
                                    {activeJob.status === 'QUEUED' && 'Transcription Job Queued'}
                                    {activeJob.status === 'VALIDATING' && 'Validating Recording Source & Format...'}
                                    {activeJob.status === 'FETCHING_MEDIA' && 'Fetching Recording from Remote URL...'}
                                    {activeJob.status === 'EXTRACTING_AUDIO' && 'Extracting Audio (16kHz Mono WAV via FFmpeg)...'}
                                    {activeJob.status === 'TRANSCRIBING' && 'Running faster-whisper Model Inference...'}
                                    {activeJob.status === 'PERSISTING_TRANSCRIPT' && 'Saving Transcript Segments...'}
                                    {activeJob.status === 'ANALYZING' && 'Analyzing Conversation Intelligence & Tasks...'}
                                    {activeJob.status === 'COMPLETED' && 'Transcription & Analysis Complete'}
                                    {activeJob.status === 'FAILED' && `Processing Failed: ${activeJob.errorCode || 'ERROR'}`}
                                  </div>
                                  <div style={{ fontSize: '0.75rem', color: 'var(--color-on-surface-variant)', marginTop: '2px' }}>
                                    Model: {activeJob.modelName || 'small'}
                                    {activeJob.processingDevice && ` • Device: ${activeJob.processingDevice.toUpperCase()}`}
                                    {activeJob.computeType && ` (${activeJob.computeType})`}
                                    {activeJob.detectedLanguage && ` • Detected Language: ${activeJob.detectedLanguage}`}
                                    {activeJob.attemptCount > 1 && ` • Attempt ${activeJob.attemptCount}`}
                                  </div>
                                </div>
                              </div>

                              {activeJob.status === 'FAILED' && activeMedia && (
                                <button
                                  className="btn btn-primary"
                                  onClick={() => handleRetryJob(activeMedia.id)}
                                  style={{ padding: '6px 14px', fontSize: '0.75rem', fontWeight: 600 }}
                                >
                                  Retry Transcription
                                </button>
                              )}
                            </div>

                            {activeJob.errorMessage && (
                              <div style={{ fontSize: '0.75rem', color: 'var(--color-on-error-container)', background: 'var(--color-surface-container-lowest)', padding: '6px 10px', borderRadius: '4px', border: '1px solid var(--color-error)' }}>
                                {activeJob.errorMessage}
                              </div>
                            )}
                          </div>
                        )}

                        {/* If no transcript OR replace mode requested */}
                        {(!transcript || showReplaceTranscript) ? (
                          <div className="meeting-panel-card" style={{ padding: '1.5rem' }}>
                            <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', marginBottom: '1rem' }}>
                              <div>
                                <h3 style={{ margin: 0, fontSize: '1.125rem', fontWeight: 700, color: 'var(--color-on-surface)' }}>
                                  Import Meeting Transcript
                                </h3>
                                <p style={{ margin: '4px 0 0', fontSize: '0.8125rem', color: 'var(--color-on-surface-variant)' }}>
                                  Supports pasted text or files (.txt, .vtt, .srt). Automatically extracts tasks and decisions.
                                </p>
                              </div>
                              {showReplaceTranscript && (
                                <button
                                  className="btn btn-secondary"
                                  onClick={() => setShowReplaceTranscript(false)}
                                  style={{ padding: '4px 10px', fontSize: '0.75rem' }}
                                >
                                  Cancel
                                </button>
                              )}
                            </div>

                            {/* Mode toggle */}
                            <div style={{ display: 'flex', gap: '10px', marginBottom: '1rem', flexWrap: 'wrap' }}>
                              <button
                                type="button"
                                onClick={() => setTranscriptInputMode('paste')}
                                style={{
                                  padding: '8px 16px',
                                  borderRadius: '0.375rem',
                                  border: '1px solid',
                                  borderColor: transcriptInputMode === 'paste' ? 'var(--color-primary)' : 'var(--color-border)',
                                  background: transcriptInputMode === 'paste' ? 'var(--color-primary-fixed)' : 'var(--color-surface)',
                                  color: transcriptInputMode === 'paste' ? 'var(--color-on-primary-fixed)' : 'var(--color-on-surface-variant)',
                                  fontWeight: 600,
                                  cursor: 'pointer',
                                }}
                              >
                                Paste Transcript Text
                              </button>
                              <button
                                type="button"
                                onClick={() => setTranscriptInputMode('file')}
                                style={{
                                  padding: '8px 16px',
                                  borderRadius: '0.375rem',
                                  border: '1px solid',
                                  borderColor: transcriptInputMode === 'file' ? 'var(--color-primary)' : 'var(--color-border)',
                                  background: transcriptInputMode === 'file' ? 'var(--color-primary-fixed)' : 'var(--color-surface)',
                                  color: transcriptInputMode === 'file' ? 'var(--color-on-primary-fixed)' : 'var(--color-on-surface-variant)',
                                  fontWeight: 600,
                                  cursor: 'pointer',
                                }}
                              >
                                Upload File (.txt, .vtt, .srt)
                              </button>
                              <button
                                type="button"
                                onClick={() => { setTranscriptInputMode('media'); setMediaError(null); setTranscriptError(null); }}
                                style={{
                                  padding: '8px 16px',
                                  borderRadius: '0.375rem',
                                  border: '1px solid',
                                  borderColor: transcriptInputMode === 'media' ? 'var(--color-primary)' : 'var(--color-border)',
                                  background: transcriptInputMode === 'media' ? 'var(--color-primary-fixed)' : 'var(--color-surface)',
                                  color: transcriptInputMode === 'media' ? 'var(--color-on-primary-fixed)' : 'var(--color-on-surface-variant)',
                                  fontWeight: 600,
                                  cursor: 'pointer',
                                }}
                              >
                                Upload Recording (Audio / Video)
                              </button>
                              <button
                                type="button"
                                onClick={() => { setTranscriptInputMode('url'); setMediaError(null); setTranscriptError(null); }}
                                style={{
                                  padding: '8px 16px',
                                  borderRadius: '0.375rem',
                                  border: '1px solid',
                                  borderColor: transcriptInputMode === 'url' ? 'var(--color-primary)' : 'var(--color-border)',
                                  background: transcriptInputMode === 'url' ? 'var(--color-primary-fixed)' : 'var(--color-surface)',
                                  color: transcriptInputMode === 'url' ? 'var(--color-on-primary-fixed)' : 'var(--color-on-surface-variant)',
                                  fontWeight: 600,
                                  cursor: 'pointer',
                                }}
                              >
                                Import Video URL
                              </button>
                            </div>

                            {transcriptError && (
                              <div style={{ padding: '10px', background: 'var(--color-error-container)', color: 'var(--color-on-error-container)', borderRadius: '0.375rem', marginBottom: '1rem', fontSize: '0.8125rem' }}>
                                {transcriptError}
                              </div>
                            )}

                            {mediaError && (
                              <div style={{ padding: '10px', background: 'var(--color-error-container)', color: 'var(--color-on-error-container)', borderRadius: '0.375rem', marginBottom: '1rem', fontSize: '0.8125rem' }}>
                                {mediaError}
                              </div>
                            )}

                            {transcriptInputMode === 'url' ? (
                              <form onSubmit={handleImportUrlSubmit}>
                                <h4 style={{ margin: '0 0 0.5rem', fontSize: '0.95rem', fontWeight: 700, color: 'var(--color-on-surface)' }}>
                                  Import Meeting from Video URL
                                </h4>
                                <div style={{ padding: '12px 14px', background: 'var(--color-info-container)', borderRadius: '0.375rem', border: '1px solid var(--color-info)', marginBottom: '1rem', fontSize: '0.8125rem', color: 'var(--color-on-info-container)' }}>
                                  <div style={{ fontWeight: 600, display: 'flex', alignItems: 'center', gap: '6px' }}>
                                    <span className="material-symbols-outlined" style={{ fontSize: '18px' }}>link</span>
                                    Secure Remote Recording Import & Local Transcription
                                  </div>
                                  <p style={{ margin: '4px 0 0', fontSize: '0.8125rem', lineHeight: '1.4' }}>
                                    Fetches publicly accessible HTTPS audio/video recordings (MP4, WebM, MOV, MKV, AVI, MP3, WAV, M4A, OGG, FLAC, AAC) or captions (VTT, SRT) on-device using <code>faster-whisper</code> and speaker diarization.
                                  </p>
                                  <p style={{ margin: '6px 0 0', fontSize: '0.75rem', opacity: 0.9 }}>
                                    Note: Auth-gated sharing pages (YouTube, Google Drive, Zoom web share, Google Meet) require downloading the recording file first and uploading via Upload Recording.
                                  </p>
                                </div>

                                <div style={{ display: 'flex', flexDirection: 'column', gap: '0.75rem', marginBottom: '1rem' }}>
                                  <div>
                                    <label htmlFor="meeting-recording-url" style={{ display: 'block', fontSize: '0.75rem', fontWeight: 600, color: 'var(--color-on-surface-variant)', marginBottom: '4px' }}>
                                      Recording URL (HTTPS)
                                    </label>
                                    <input
                                      id="meeting-recording-url"
                                      type="url"
                                      placeholder="Paste your meeting recording URL here..."
                                      value={recordingUrl}
                                      onChange={(e) => {
                                        setRecordingUrl(e.target.value);
                                        if (mediaError) setMediaError(null);
                                      }}
                                      className="meeting-input"
                                      style={{ padding: '10px 12px', width: '100%' }}
                                    />
                                  </div>

                                  <div>
                                    <label htmlFor="meeting-recording-title" style={{ display: 'block', fontSize: '0.75rem', fontWeight: 600, color: 'var(--color-on-surface-variant)', marginBottom: '4px' }}>
                                      Recording Label (Optional)
                                    </label>
                                    <input
                                      id="meeting-recording-title"
                                      type="text"
                                      placeholder="e.g. Weekly Engineering Sync Recording"
                                      value={recordingUrlTitle}
                                      onChange={(e) => setRecordingUrlTitle(e.target.value)}
                                      className="meeting-input"
                                      style={{ padding: '8px 12px', width: '100%' }}
                                      maxLength={255}
                                    />
                                  </div>

                                  {!urlPreview.empty && (
                                    urlPreview.valid ? (
                                      <div style={{ padding: '10px 12px', borderRadius: '0.375rem', border: '1px solid var(--color-border)', background: 'var(--color-surface)', display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: '10px', flexWrap: 'wrap', fontSize: '0.75rem' }}>
                                        <div style={{ display: 'flex', alignItems: 'center', gap: '8px', color: 'var(--color-on-surface)' }}>
                                          <span className="material-symbols-outlined" style={{ fontSize: '18px', color: 'var(--color-primary)' }}>verified</span>
                                          <div>
                                            <div style={{ fontWeight: 700 }}>{urlPreview.filename}</div>
                                            <div style={{ color: 'var(--color-on-surface-variant)' }}>
                                              Host: {urlPreview.host} • {urlPreview.mediaKind}
                                            </div>
                                          </div>
                                        </div>
                                        <span style={{ padding: '2px 8px', borderRadius: '999px', background: 'var(--color-primary-fixed)', color: 'var(--color-on-primary-fixed)', fontWeight: 600 }}>
                                          Ready to fetch
                                        </span>
                                      </div>
                                    ) : (
                                      <div style={{ padding: '10px 12px', borderRadius: '0.375rem', border: '1px solid var(--color-warning)', background: 'var(--color-surface)', color: 'var(--color-on-surface)', fontSize: '0.75rem', display: 'flex', alignItems: 'flex-start', gap: '8px' }}>
                                        <span className="material-symbols-outlined" style={{ fontSize: '18px', color: 'var(--color-warning)', flexShrink: 0 }}>warning</span>
                                        <span>{urlPreview.error}</span>
                                      </div>
                                    )
                                  )}
                                </div>

                                <div style={{ display: 'flex', alignItems: 'center', gap: '10px', flexWrap: 'wrap' }}>
                                  <button
                                    type="submit"
                                    className="btn btn-primary"
                                    style={{ padding: '8px 20px', fontWeight: 600 }}
                                    disabled={isImportingUrl || urlPreview.empty || !urlPreview.valid}
                                  >
                                    {isImportingUrl ? 'Fetching & Queuing...' : 'Fetch & Process Recording'}
                                  </button>

                                  {activeJob?.status === 'FAILED' && activeMedia && (
                                    <button
                                      type="button"
                                      className="btn btn-secondary"
                                      onClick={() => handleRetryJob(activeMedia.id)}
                                      style={{ padding: '8px 16px', fontWeight: 600 }}
                                    >
                                      Retry Failed Import
                                    </button>
                                  )}
                                </div>
                              </form>
                            ) : transcriptInputMode === 'media' ? (
                              <form onSubmit={handleMediaSubmit}>
                                <div style={{ padding: '12px 14px', background: 'var(--color-info-container)', borderRadius: '0.375rem', border: '1px solid var(--color-info)', marginBottom: '1rem', fontSize: '0.8125rem', color: 'var(--color-on-info-container)' }}>
                                  <div style={{ fontWeight: 600, display: 'flex', alignItems: 'center', gap: '6px' }}>
                                    <span className="material-symbols-outlined" style={{ fontSize: '18px' }}>graphic_eq</span>
                                    Local Whisper Speech-to-Text
                                  </div>
                                  <p style={{ margin: '4px 0 0', fontSize: '0.8125rem', lineHeight: '1.4' }}>
                                    Recordings are processed completely on-device using <code>faster-whisper</code> with GPU acceleration and automatic CPU fallback. No external AI services are invoked.
                                  </p>
                                  <p style={{ margin: '6px 0 0', fontSize: '0.75rem', opacity: 0.9 }}>
                                    Supported formats: MP3, WAV, M4A, AAC, FLAC, OGG, OPUS, MP4, MOV, MKV, WEBM, AVI (up to 500 MB). Supports automatic local speaker diarization using pyannote.audio when configured.
                                  </p>
                                </div>

                                <div style={{ marginBottom: '1rem' }}>
                                  <input
                                    type="file"
                                    accept=".mp3,.wav,.m4a,.aac,.flac,.ogg,.opus,.mp4,.mov,.mkv,.webm,.avi"
                                    onChange={(e) => setSelectedMediaFile(e.target.files?.[0] || null)}
                                    style={{
                                      padding: '12px',
                                      border: '2px dashed var(--color-border)',
                                      background: 'var(--color-surface)',
                                      color: 'var(--color-on-surface)',
                                      borderRadius: '0.375rem',
                                      width: '100%',
                                      cursor: 'pointer',
                                    }}
                                  />
                                  {selectedMediaFile && (
                                    <div style={{ marginTop: '6px', fontSize: '0.75rem', color: 'var(--color-on-surface-variant)' }}>
                                      Selected: {selectedMediaFile.name} ({(selectedMediaFile.size / (1024 * 1024)).toFixed(2)} MB)
                                    </div>
                                  )}
                                </div>

                                <button
                                  type="submit"
                                  className="btn btn-primary"
                                  style={{ padding: '8px 20px', fontWeight: 600 }}
                                  disabled={isUploadingMedia || !selectedMediaFile}
                                >
                                  {isUploadingMedia ? 'Uploading & Queuing...' : 'Upload & Transcribe Recording'}
                                </button>
                              </form>
                            ) : (
                            <form onSubmit={handleTranscriptSubmit}>
                              {transcriptInputMode === 'paste' ? (
                                <div style={{ marginBottom: '1rem' }}>
                                  <textarea
                                    rows={10}
                                    placeholder="Paste your meeting transcript here... E.g.&#10;Alice: Welcome team!&#10;Bob: I will deploy the build by Friday at 5 PM.&#10;Alice: Decision: We will use MySQL for persistence."
                                    value={pastedText}
                                    onChange={(e) => setPastedText(e.target.value)}
                                    className="meeting-input"
                                    style={{
                                      padding: '12px',
                                      fontFamily: 'var(--font-mono)',
                                      resize: 'vertical',
                                    }}
                                  />
                                </div>
                              ) : (
                                <div style={{ marginBottom: '1rem' }}>
                                  <input
                                    type="file"
                                    accept=".txt,.vtt,.srt"
                                    onChange={(e) => setSelectedFile(e.target.files?.[0] || null)}
                                    style={{
                                      padding: '12px',
                                      border: '2px dashed var(--color-border)',
                                      background: 'var(--color-surface)',
                                      color: 'var(--color-on-surface)',
                                      borderRadius: '0.375rem',
                                      width: '100%',
                                      cursor: 'pointer',
                                    }}
                                  />
                                </div>
                              )}

                              <button
                                type="submit"
                                className="btn btn-primary"
                                style={{ padding: '8px 20px', fontWeight: 600 }}
                                disabled={isIngestingTranscript}
                              >
                                {isIngestingTranscript ? 'Processing Transcript...' : 'Process Transcript'}
                              </button>
                            </form>
                            )}

                            {mediaList.length > 0 && (transcriptInputMode === 'media' || transcriptInputMode === 'url') && (
                              <div style={{ marginTop: '1.25rem', paddingTop: '1rem', borderTop: '1px solid var(--color-border)' }}>
                                <div style={{ fontSize: '0.8125rem', fontWeight: 600, color: 'var(--color-on-surface-variant)', marginBottom: '8px' }}>
                                  Uploaded & Imported Recordings ({mediaList.length})
                                </div>
                                <div style={{ display: 'flex', flexDirection: 'column', gap: '6px' }}>
                                  {mediaList.map((m) => (
                                    <div key={m.id} style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', padding: '6px 10px', background: 'var(--color-surface)', border: '1px solid var(--color-border)', borderRadius: '4px', fontSize: '0.75rem', gap: '8px', flexWrap: 'wrap' }}>
                                      <div style={{ display: 'flex', alignItems: 'center', gap: '8px', color: 'var(--color-on-surface)' }}>
                                        <span className="material-symbols-outlined" style={{ fontSize: '16px', color: 'var(--color-primary)' }}>
                                          {m.sourceOrigin === 'URL_IMPORT' ? 'link' : m.mediaType === 'VIDEO' ? 'movie' : 'audiotrack'}
                                        </span>
                                        <span style={{ fontWeight: 600 }}>{m.originalFilename}</span>
                                        {m.sourceOrigin === 'URL_IMPORT' && (
                                          <span style={{ padding: '1px 6px', borderRadius: '4px', background: 'var(--color-primary-fixed)', color: 'var(--color-on-primary-fixed)', fontSize: '0.6875rem', fontWeight: 600 }}>
                                            URL
                                          </span>
                                        )}
                                        {m.fileSize > 0 && (
                                          <span style={{ color: 'var(--color-on-surface-variant)' }}>({(m.fileSize / (1024 * 1024)).toFixed(2)} MB)</span>
                                        )}
                                      </div>
                                      <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
                                        {m.latestJob && (
                                          <span style={{ fontWeight: 600, color: m.latestJob.status === 'COMPLETED' ? 'var(--color-success)' : m.latestJob.status === 'FAILED' ? 'var(--color-error)' : 'var(--color-warning)' }}>
                                            {m.latestJob.status}
                                          </span>
                                        )}
                                        {m.latestJob?.status === 'FAILED' && (
                                          <button
                                            type="button"
                                            className="btn btn-secondary"
                                            onClick={() => handleRetryJob(m.id)}
                                            style={{ padding: '2px 8px', fontSize: '0.6875rem' }}
                                          >
                                            Retry
                                          </button>
                                        )}
                                      </div>
                                    </div>
                                  ))}
                                </div>
                              </div>
                            )}
                          </div>
                        ) : (
                          /* Transcript is present - show viewer */
                          <div style={{ display: 'flex', flexDirection: 'column', gap: '1rem' }}>
                            {/* Status bar */}
                            <div
                              className="meeting-panel-card"
                              style={{
                                padding: '1rem 1.25rem',
                                display: 'flex',
                                alignItems: 'center',
                                justifyContent: 'space-between',
                              }}
                            >
                              <div style={{ display: 'flex', alignItems: 'center', gap: '12px', flexWrap: 'wrap' }}>
                                <span
                                  style={{
                                    fontSize: '0.75rem',
                                    fontWeight: 700,
                                    padding: '3px 10px',
                                    borderRadius: '99px',
                                    background: transcript.processingStatus === 'PROCESSED' ? 'var(--color-success-container)' : 'var(--color-error-container)',
                                    color: transcript.processingStatus === 'PROCESSED' ? 'var(--color-on-success-container)' : 'var(--color-on-error-container)',
                                  }}
                                >
                                  {transcript.processingStatus}
                                </span>
                                <span style={{ fontSize: '0.8125rem', fontWeight: 600, color: 'var(--color-on-surface)' }}>
                                  Format: {transcript.sourceType} {transcript.sourceFilename ? `(${transcript.sourceFilename})` : ''}
                                </span>
                                <span style={{ fontSize: '0.8125rem', color: 'var(--color-on-surface-variant)' }}>
                                  • {transcriptSegments.length} segments parsed
                                </span>
                              </div>

                              <button
                                className="btn btn-secondary"
                                onClick={() => setShowReplaceTranscript(true)}
                                style={{ padding: '4px 10px', fontSize: '0.75rem' }}
                              >
                                Re-import / Replace
                              </button>
                            </div>

                            {/* Diarization Status Banner */}
                            {transcript.diarizationStatus === 'COMPLETED' && (
                              <div style={{ padding: '8px 12px', background: 'var(--color-success-container)', borderRadius: '0.375rem', border: '1px solid var(--color-success)', fontSize: '0.75rem', color: 'var(--color-on-success-container)', display: 'flex', alignItems: 'center', gap: '8px' }}>
                                <span className="material-symbols-outlined" style={{ fontSize: '18px' }}>record_voice_over</span>
                                <span>
                                  Speaker diarization completed via <strong>pyannote.audio</strong> ({transcript.speakerCount || speakers.length} speaker{transcript.speakerCount !== 1 ? 's' : ''} detected).
                                </span>
                              </div>
                            )}

                            {transcript.diarizationStatus === 'FAILED' && (
                              <div style={{ padding: '10px 14px', background: 'var(--color-error-container)', borderRadius: '0.375rem', border: '1px solid var(--color-error)', fontSize: '0.75rem', color: 'var(--color-on-error-container)', display: 'flex', alignItems: 'center', justifyContent: 'space-between', flexWrap: 'wrap', gap: '8px' }}>
                                <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
                                  <span className="material-symbols-outlined" style={{ fontSize: '18px' }}>warning</span>
                                  <span>
                                    Speaker diarization failed: {transcript.diarizationError || 'Processing error'}. Transcript text and extracted intelligence remain intact.
                                  </span>
                                </div>
                                {activeMedia && (
                                  <button
                                    type="button"
                                    className="btn btn-primary"
                                    onClick={() => handleRetryDiarization(activeMedia.id)}
                                    disabled={isRetryingDiarization}
                                    style={{ padding: '4px 10px', fontSize: '0.75rem', fontWeight: 600 }}
                                  >
                                    {isRetryingDiarization ? 'Retrying Diarization...' : 'Retry Diarization'}
                                  </button>
                                )}
                              </div>
                            )}

                            {transcript.diarizationStatus === 'SKIPPED' && (
                              <div style={{ padding: '8px 12px', background: 'var(--color-warning-container)', borderRadius: '0.375rem', border: '1px solid var(--color-warning)', fontSize: '0.75rem', color: 'var(--color-on-warning-container)', display: 'flex', alignItems: 'center', gap: '8px' }}>
                                <span className="material-symbols-outlined" style={{ fontSize: '16px' }}>info</span>
                                <span>
                                  Speaker diarization skipped ({transcript.diarizationError || 'Diarization not requested or missing token'}).
                                </span>
                              </div>
                            )}

                            {/* Speakers & Participant Mapping Panel */}
                            {speakers.length > 0 && (
                              <div className="meeting-panel-card" style={{ padding: '1rem 1.25rem' }}>
                                <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', marginBottom: '0.75rem', flexWrap: 'wrap', gap: '8px' }}>
                                  <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
                                    <span className="material-symbols-outlined" style={{ fontSize: '18px', color: 'var(--color-primary)' }}>
                                      group
                                    </span>
                                    <span style={{ fontWeight: 700, fontSize: '0.875rem', color: 'var(--color-on-surface)' }}>
                                      Speakers & Participant Mapping ({speakers.length})
                                    </span>
                                  </div>
                                  <span style={{ fontSize: '0.75rem', color: 'var(--color-on-surface-variant)' }}>
                                    Map audio speaker labels to confirmed meeting participants
                                  </span>
                                </div>

                                <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fill, minmax(280px, 1fr))', gap: '0.75rem' }}>
                                  {speakers.map((spk) => {
                                    const isEditing = mappingSpeakerLabel === spk.speakerLabel;
                                    return (
                                      <div
                                        key={spk.speakerLabel}
                                        style={{
                                          border: `1px solid ${spk.mapped ? 'var(--color-success)' : 'var(--color-border)'}`,
                                          background: spk.mapped ? 'var(--color-success-container)' : 'var(--color-surface)',
                                          borderRadius: '0.375rem',
                                          padding: '10px 12px',
                                          display: 'flex',
                                          flexDirection: 'column',
                                          gap: '6px',
                                        }}
                                      >
                                        <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
                                          <div style={{ display: 'flex', alignItems: 'center', gap: '6px' }}>
                                            <span
                                              style={{
                                                fontWeight: 700,
                                                fontSize: '0.75rem',
                                                color: 'var(--color-on-primary-fixed)',
                                                background: 'var(--color-primary-fixed)',
                                                padding: '2px 8px',
                                                borderRadius: '99px',
                                              }}
                                            >
                                              {spk.speakerLabel}
                                            </span>
                                            {spk.mapped && (
                                              <span className="material-symbols-outlined" style={{ fontSize: '16px', color: 'var(--color-success)' }} title="Mapped">
                                                verified
                                              </span>
                                            )}
                                          </div>
                                          <span style={{ fontSize: '0.6875rem', color: 'var(--color-on-surface-variant)' }}>
                                            {spk.turnCount} turns • {spk.totalDurationSeconds ? `${spk.totalDurationSeconds.toFixed(1)}s` : '0s'}
                                          </span>
                                        </div>

                                        <div style={{ fontSize: '0.8125rem', fontWeight: 600, color: 'var(--color-on-surface)' }}>
                                          {spk.displayName ? (
                                            <span>
                                              {spk.displayName}
                                              {spk.participantId && (
                                                <span style={{ fontSize: '0.6875rem', color: 'var(--color-success)', fontWeight: 500, marginLeft: '6px' }}>
                                                  (Participant)
                                                </span>
                                              )}
                                            </span>
                                          ) : (
                                            <span style={{ color: 'var(--color-on-surface-variant)', fontStyle: 'italic', fontWeight: 400 }}>
                                              Unassigned anonymous speaker
                                            </span>
                                          )}
                                        </div>

                                        {isEditing ? (
                                          <div style={{ display: 'flex', flexDirection: 'column', gap: '6px', marginTop: '4px' }}>
                                            <select
                                              value={mappingParticipantId}
                                              onChange={(e) => {
                                                setMappingParticipantId(e.target.value);
                                                if (e.target.value) {
                                                  const found = participants.find((p) => p.id === Number(e.target.value));
                                                  if (found) {
                                                    setMappingCustomName(found.user?.fullName || found.user?.email || '');
                                                  }
                                                }
                                              }}
                                              className="meeting-input"
                                              style={{ padding: '4px 6px', fontSize: '0.75rem', background: 'var(--color-surface-container-lowest)' }}
                                            >
                                              <option value="">-- Choose Participant --</option>
                                              {participants.map((p) => (
                                                <option key={p.id} value={p.id}>
                                                  {p.user?.fullName || p.user?.email} ({p.role})
                                                </option>
                                              ))}
                                            </select>

                                            <input
                                              type="text"
                                              placeholder="Or custom display name..."
                                              value={mappingCustomName}
                                              onChange={(e) => setMappingCustomName(e.target.value)}
                                              className="meeting-input"
                                              style={{ padding: '4px 6px', fontSize: '0.75rem', background: 'var(--color-surface-container-lowest)' }}
                                            />

                                            <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '6px', marginTop: '2px' }}>
                                              <button
                                                type="button"
                                                className="btn btn-secondary"
                                                onClick={() => {
                                                  setMappingSpeakerLabel(null);
                                                  setMappingParticipantId('');
                                                  setMappingCustomName('');
                                                }}
                                                style={{ padding: '3px 8px', fontSize: '0.6875rem' }}
                                              >
                                                Cancel
                                              </button>
                                              <button
                                                type="button"
                                                className="btn btn-primary"
                                                onClick={() => handleSaveSpeakerMapping(spk.speakerLabel)}
                                                disabled={isSavingMapping}
                                                style={{ padding: '3px 8px', fontSize: '0.6875rem' }}
                                              >
                                                {isSavingMapping ? 'Saving...' : 'Save'}
                                              </button>
                                            </div>
                                          </div>
                                        ) : (
                                          <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '6px', marginTop: '2px' }}>
                                            <button
                                              type="button"
                                              className="btn btn-secondary"
                                              onClick={() => {
                                                setMappingSpeakerLabel(spk.speakerLabel);
                                                setMappingParticipantId(spk.participantId ? String(spk.participantId) : '');
                                                setMappingCustomName(spk.displayName || '');
                                              }}
                                              style={{ padding: '3px 8px', fontSize: '0.6875rem' }}
                                            >
                                              {spk.mapped ? 'Edit Mapping' : 'Assign Participant'}
                                            </button>
                                            {spk.mapped && (
                                              <button
                                                type="button"
                                                className="btn"
                                                onClick={() => handleDeleteSpeakerMapping(spk.speakerLabel)}
                                                disabled={isSavingMapping}
                                                style={{ padding: '3px 8px', fontSize: '0.6875rem', color: 'var(--color-on-error-container)', background: 'var(--color-error-container)', border: '1px solid var(--color-error)' }}
                                                title="Revert to anonymous label"
                                              >
                                                Revert
                                              </button>
                                            )}
                                          </div>
                                        )}
                                      </div>
                                    );
                                  })}
                                </div>
                              </div>
                            )}

                            {/* Search inside transcript */}
                            <div style={{ position: 'relative' }}>
                              <span className="material-symbols-outlined" style={{ position: 'absolute', left: '10px', top: '8px', fontSize: '18px', color: 'var(--color-on-surface-variant)' }}>
                                search
                              </span>
                              <input
                                type="text"
                                placeholder="Search inside transcript segments..."
                                value={segmentSearch}
                                onChange={(e) => setSegmentSearch(e.target.value)}
                                className="meeting-input"
                                style={{
                                  padding: '8px 12px 8px 36px',
                                  background: 'var(--color-surface-container-lowest)',
                                }}
                              />
                            </div>

                            {/* Segments Stream */}
                            <div style={{ display: 'flex', flexDirection: 'column', gap: '8px' }}>
                              {filteredSegments.map((seg) => (
                                <div
                                  key={seg.id || seg.sequenceOrder}
                                  id={`seg-${seg.id || seg.sequenceOrder}`}
                                  className="meeting-panel-card"
                                  style={{
                                    padding: '12px 16px',
                                    transition: 'box-shadow 0.3s ease',
                                  }}
                                >
                                  <div style={{ display: 'flex', alignItems: 'center', gap: '10px', marginBottom: '6px', flexWrap: 'wrap' }}>
                                    <span style={{ fontSize: '0.6875rem', fontWeight: 700, color: 'var(--color-on-surface-variant)' }}>
                                      #{seg.sequenceOrder}
                                    </span>
                                    {seg.speakerLabel && (
                                      <span
                                        style={{
                                          fontWeight: 700,
                                          fontSize: '0.75rem',
                                          color: 'var(--color-on-primary-fixed)',
                                          background: 'var(--color-primary-fixed)',
                                          padding: '2px 8px',
                                          borderRadius: '99px',
                                          display: 'inline-flex',
                                          alignItems: 'center',
                                          gap: '4px',
                                        }}
                                      >
                                        <span className="material-symbols-outlined" style={{ fontSize: '13px' }}>
                                          {seg.speakerDisplayName ? 'person' : 'record_voice_over'}
                                        </span>
                                        {seg.speakerDisplayName || seg.speakerLabel}
                                        {seg.speakerDisplayName && (
                                          <span style={{ fontSize: '0.625rem', opacity: 0.75, fontWeight: 500 }}>
                                            ({seg.speakerLabel})
                                          </span>
                                        )}
                                      </span>
                                    )}
                                    {seg.speakerConfidence != null && (
                                      <span
                                        style={{ fontSize: '0.625rem', color: 'var(--color-on-surface-variant)' }}
                                        title="Speaker alignment score: temporal overlap between this segment and the detected speaker turn. Not a speaker identity probability."
                                      >
                                        Alignment: {Math.round(seg.speakerConfidence * 100)}%
                                      </span>
                                    )}
                                    {seg.startTime && (
                                      <span style={{ fontSize: '0.6875rem', color: 'var(--color-on-surface-variant)', fontFamily: 'var(--font-mono)' }}>
                                        [{seg.startTime} {seg.endTime ? `→ ${seg.endTime}` : ''}]
                                      </span>
                                    )}
                                  </div>
                                  <div style={{ fontSize: '0.875rem', lineHeight: 1.5, color: 'var(--color-on-surface)' }}>
                                    {seg.content}
                                  </div>
                                </div>
                              ))}
                            </div>
                          </div>
                        )}
                      </div>
                    )}

                    {/* TAB 4: INSIGHTS */}
                    {activeTab === 'insights' && (
                      <div style={{ maxWidth: '850px', display: 'flex', flexDirection: 'column', gap: '1rem' }}>
                        <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', flexWrap: 'wrap', gap: '8px' }}>
                          <h3 style={{ margin: 0, fontSize: '1rem', fontWeight: 700, color: 'var(--color-on-surface)' }}>
                            Extracted Conversation Intelligence
                          </h3>
                          <div style={{ display: 'flex', alignItems: 'center', gap: '10px' }}>
                            <span style={{ fontSize: '0.8125rem', color: 'var(--color-on-surface-variant)' }}>
                              {insights.length} insight{insights.length !== 1 ? 's' : ''} detected
                            </span>
                            <button
                              type="button"
                              className="btn btn-primary"
                              onClick={handleGenerateInsights}
                              disabled={generatingInsights}
                              style={{ display: 'inline-flex', alignItems: 'center', gap: '6px', fontSize: '0.8125rem', padding: '6px 12px' }}
                            >
                              <span className="material-symbols-outlined" style={{ fontSize: '16px' }}>
                                {generatingInsights ? 'progress_activity' : 'psychology'}
                              </span>
                              <span>{generatingInsights ? 'Analyzing...' : insights.length > 0 ? 'Regenerate Insights' : 'Generate AI Insights'}</span>
                            </button>
                          </div>
                        </div>

                        {insightsError && (
                          <div style={{ padding: '8px 12px', background: 'var(--color-error-container)', color: 'var(--color-on-error-container)', borderRadius: '0.375rem', fontSize: '0.8125rem' }}>
                            {insightsError}
                          </div>
                        )}

                        {insights.length === 0 ? (
                          <div className="meeting-panel-card" style={{ padding: '3rem', textAlign: 'center', color: 'var(--color-on-surface-variant)' }}>
                            <span className="material-symbols-outlined" style={{ fontSize: '36px', marginBottom: '8px', opacity: 0.5 }}>
                              psychology
                            </span>
                            <p style={{ margin: 0, fontWeight: 600, color: 'var(--color-on-surface)' }}>No actionable insights detected</p>
                            <p style={{ margin: '4px 0 12px', fontSize: '0.75rem' }}>
                              Import a transcript containing decisions, action items, or deadlines, or generate insights using Groq AI.
                            </p>
                            <button
                              type="button"
                              className="btn btn-primary"
                              onClick={handleGenerateInsights}
                              disabled={generatingInsights}
                              style={{ display: 'inline-flex', alignItems: 'center', gap: '6px', fontSize: '0.8125rem', padding: '6px 14px', margin: '0 auto' }}
                            >
                              <span className="material-symbols-outlined" style={{ fontSize: '16px' }}>
                                {generatingInsights ? 'progress_activity' : 'psychology'}
                              </span>
                              <span>{generatingInsights ? 'Analyzing...' : 'Generate AI Insights'}</span>
                            </button>
                          </div>
                        ) : (
                          insights.map((ins) => {
                            const typeStyle = getInsightTypeStyle(ins.insightType);

                            return (
                              <div
                                key={ins.id}
                                className="meeting-panel-card"
                                style={{
                                  padding: '14px 16px',
                                  display: 'flex',
                                  flexDirection: 'column',
                                  gap: '8px',
                                }}
                              >
                                <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', flexWrap: 'wrap', gap: '8px' }}>
                                  <div style={{ display: 'flex', alignItems: 'center', gap: '8px', flexWrap: 'wrap' }}>
                                    <span
                                      style={{
                                        fontSize: '0.6875rem',
                                        fontWeight: 800,
                                        padding: '2px 8px',
                                        borderRadius: '99px',
                                        ...typeStyle,
                                      }}
                                    >
                                      {ins.insightType}
                                    </span>
                                    <span style={{ fontSize: '0.6875rem', fontWeight: 600, color: 'var(--color-on-surface-variant)' }}>
                                      Confidence: {ins.confidenceLabel} ({Math.round((ins.confidenceScore || 0) * 100)}%)
                                    </span>
                                    {(ins.speakerDisplayName || ins.speakerLabel) && (
                                      <span
                                        style={{
                                          fontSize: '0.6875rem',
                                          fontWeight: 600,
                                          color: 'var(--color-on-info-container)',
                                          background: 'var(--color-info-container)',
                                          padding: '2px 8px',
                                          borderRadius: '99px',
                                          display: 'inline-flex',
                                          alignItems: 'center',
                                          gap: '4px',
                                        }}
                                      >
                                        <span className="material-symbols-outlined" style={{ fontSize: '13px' }}>
                                          {ins.speakerDisplayName ? 'person' : 'record_voice_over'}
                                        </span>
                                        {ins.speakerDisplayName || ins.speakerLabel}
                                      </span>
                                    )}
                                  </div>

                                  <div style={{ display: 'flex', alignItems: 'center', gap: '10px' }}>
                                    {ins.sourceTranscriptSegmentId && (
                                      <button
                                        type="button"
                                        onClick={() => scrollToSegment(ins.sourceTranscriptSegmentId)}
                                        style={{
                                          border: 'none',
                                          background: 'transparent',
                                          color: 'var(--color-primary)',
                                          fontSize: '0.75rem',
                                          fontWeight: 600,
                                          cursor: 'pointer',
                                          display: 'inline-flex',
                                          alignItems: 'center',
                                          gap: '2px',
                                        }}
                                      >
                                        <span className="material-symbols-outlined" style={{ fontSize: '15px' }}>read_more</span>
                                        View in Transcript
                                      </button>
                                    )}

                                    {ins.linkedTaskId && (
                                      <span
                                        onClick={() => navigate('/tasks')}
                                        style={{
                                          fontSize: '0.75rem',
                                          fontWeight: 600,
                                          color: 'var(--color-primary)',
                                          cursor: 'pointer',
                                          display: 'flex',
                                          alignItems: 'center',
                                          gap: '4px',
                                        }}
                                      >
                                        <span className="material-symbols-outlined" style={{ fontSize: '15px' }}>task_alt</span>
                                        Task #{ins.linkedTaskId}
                                      </span>
                                    )}
                                  </div>
                                </div>

                                <div style={{ fontWeight: 700, fontSize: '0.9375rem', color: 'var(--color-on-surface)' }}>
                                  {ins.title}
                                </div>

                                {ins.detail && (
                                  <div style={{ fontSize: '0.8125rem', color: 'var(--color-on-surface-variant)' }}>
                                    {ins.detail}
                                  </div>
                                )}

                                {ins.sourceQuote && (
                                  <blockquote
                                    style={{
                                      margin: '4px 0 0',
                                      padding: '6px 12px',
                                      background: 'var(--color-surface)',
                                      borderLeft: '3px solid var(--color-primary)',
                                      borderRadius: '0 0.25rem 0.25rem 0',
                                      fontSize: '0.75rem',
                                      color: 'var(--color-on-surface-variant)',
                                      fontStyle: 'italic',
                                    }}
                                  >
                                    "{ins.sourceQuote}"
                                  </blockquote>
                                )}
                              </div>
                            );
                          })
                        )}
                      </div>
                    )}

                    {/* TAB 5: SUMMARY */}
                    {activeTab === 'summary' && (
                      <div style={{ maxWidth: '800px', display: 'flex', flexDirection: 'column', gap: '1.5rem' }}>
                        {/* Groq AI Generated Meeting Summary Block */}
                        <div className="meeting-panel-card" style={{ padding: '1.5rem' }}>
                          <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', marginBottom: '1rem', flexWrap: 'wrap', gap: '8px' }}>
                            <div>
                              <h3 style={{ margin: 0, fontSize: '1.125rem', fontWeight: 700, color: 'var(--color-on-surface)' }}>
                                AI Meeting Summary
                              </h3>
                              {aiSummary?.aiModel && (
                                <span style={{ fontSize: '0.6875rem', color: 'var(--color-on-success-container)', background: 'var(--color-success-container)', padding: '2px 8px', borderRadius: '999px', fontWeight: 600, display: 'inline-block', marginTop: '4px' }}>
                                  Generated with {aiSummary.aiModel}
                                </span>
                              )}
                            </div>
                            <button
                              type="button"
                              className="btn btn-primary"
                              onClick={handleGenerateSummary}
                              disabled={loadingAiSummary}
                              style={{ display: 'flex', alignItems: 'center', gap: '6px', fontSize: '0.8125rem', padding: '6px 14px' }}
                            >
                              <span className="material-symbols-outlined" style={{ fontSize: '16px' }}>
                                {loadingAiSummary ? 'progress_activity' : 'auto_awesome'}
                              </span>
                              <span>{loadingAiSummary ? 'Generating...' : aiSummary ? 'Regenerate Summary' : 'Generate AI Summary'}</span>
                            </button>
                          </div>

                          {aiSummaryError && (
                            <div style={{ padding: '8px 12px', background: 'var(--color-error-container)', color: 'var(--color-on-error-container)', borderRadius: '0.375rem', fontSize: '0.8125rem', marginBottom: '1rem' }}>
                              {aiSummaryError}
                            </div>
                          )}

                          {aiSummary ? (
                            <div style={{ display: 'flex', flexDirection: 'column', gap: '1rem' }}>
                              {aiSummary.overallSummary && (
                                <div style={{ background: 'var(--color-surface)', padding: '12px', borderRadius: '0.375rem', border: '1px solid var(--color-border)' }}>
                                  <p style={{ margin: 0, fontSize: '0.875rem', lineHeight: 1.6, color: 'var(--color-on-surface)' }}>
                                    {aiSummary.overallSummary}
                                  </p>
                                </div>
                              )}

                              {Array.isArray(aiSummary.keyPoints) && aiSummary.keyPoints.length > 0 && (
                                <div>
                                  <h4 style={{ margin: '0 0 6px', fontSize: '0.875rem', fontWeight: 700, color: 'var(--color-on-surface)' }}>
                                    Key Discussion Points
                                  </h4>
                                  <ul style={{ margin: 0, paddingLeft: '1.25rem', fontSize: '0.8125rem', lineHeight: 1.6, color: 'var(--color-on-surface-variant)' }}>
                                    {aiSummary.keyPoints.map((kp, idx) => (
                                      <li key={idx} style={{ marginBottom: '4px' }}>{kp}</li>
                                    ))}
                                  </ul>
                                </div>
                              )}

                              {Array.isArray(aiSummary.decisions) && aiSummary.decisions.length > 0 && (
                                <div>
                                  <h4 style={{ margin: '0 0 6px', fontSize: '0.875rem', fontWeight: 700, color: 'var(--color-decision)' }}>
                                    AI-Identified Decisions
                                  </h4>
                                  <ul style={{ margin: 0, paddingLeft: '1.25rem', fontSize: '0.8125rem', lineHeight: 1.6, color: 'var(--color-on-surface-variant)' }}>
                                    {aiSummary.decisions.map((dec, idx) => (
                                      <li key={idx} style={{ marginBottom: '4px' }}>{dec}</li>
                                    ))}
                                  </ul>
                                </div>
                              )}

                              {Array.isArray(aiSummary.conclusions) && aiSummary.conclusions.length > 0 && (
                                <div>
                                  <h4 style={{ margin: '0 0 6px', fontSize: '0.875rem', fontWeight: 700, color: 'var(--color-primary)' }}>
                                    Conclusions & Next Steps
                                  </h4>
                                  <ul style={{ margin: 0, paddingLeft: '1.25rem', fontSize: '0.8125rem', lineHeight: 1.6, color: 'var(--color-on-surface-variant)' }}>
                                    {aiSummary.conclusions.map((c, idx) => (
                                      <li key={idx} style={{ marginBottom: '4px' }}>{c}</li>
                                    ))}
                                  </ul>
                                </div>
                              )}
                            </div>
                          ) : (
                            <p style={{ margin: 0, fontSize: '0.8125rem', color: 'var(--color-on-surface-variant)' }}>
                              Click &quot;Generate AI Summary&quot; to create a structured meeting summary powered by Groq AI.
                            </p>
                          )}
                        </div>

                        <div className="meeting-panel-card" style={{ padding: '1.5rem' }}>
                          <h3 style={{ margin: '0 0 0.5rem', fontSize: '1.125rem', fontWeight: 700, color: 'var(--color-on-surface)' }}>
                            Executive Summary
                          </h3>
                          <p style={{ margin: '0 0 1.25rem', fontSize: '0.8125rem', color: 'var(--color-on-surface-variant)' }}>
                            Automated synthesis of decisions and follow-up activities extracted from this meeting.
                          </p>

                          {/* Key Decisions */}
                          <div style={{ marginBottom: '1.5rem' }}>
                            <div style={{ display: 'flex', alignItems: 'center', gap: '6px', marginBottom: '8px' }}>
                              <span className="material-symbols-outlined" style={{ fontSize: '18px', color: 'var(--color-decision)' }}>
                                check_circle
                              </span>
                              <span style={{ fontWeight: 700, fontSize: '0.875rem', color: 'var(--color-on-surface)' }}>
                                Decisions Made ({summaryDecisions.length})
                              </span>
                            </div>

                            {summaryDecisions.length === 0 ? (
                              <p style={{ margin: 0, fontSize: '0.8125rem', color: 'var(--color-on-surface-variant)' }}>
                                No explicit decisions recorded in the transcript.
                              </p>
                            ) : (
                              <ul style={{ margin: 0, paddingLeft: '1.25rem', fontSize: '0.875rem', lineHeight: 1.6, color: 'var(--color-on-surface)' }}>
                                {summaryDecisions.map((d) => (
                                  <li key={d.id} style={{ marginBottom: '6px' }}>
                                    <strong>{d.title}</strong>
                                    {d.detail && <span style={{ color: 'var(--color-on-surface-variant)' }}> — {d.detail}</span>}
                                    {(d.speakerDisplayName || d.speakerLabel) && (
                                      <span style={{ fontSize: '0.6875rem', color: 'var(--color-on-decision-container)', background: 'var(--color-decision-container)', padding: '1px 6px', borderRadius: '4px', marginLeft: '6px' }}>
                                        Spoken by: {d.speakerDisplayName || d.speakerLabel}
                                      </span>
                                    )}
                                    {d.sourceTranscriptSegmentId && (
                                      <button
                                        type="button"
                                        onClick={() => scrollToSegment(d.sourceTranscriptSegmentId)}
                                        style={{ border: 'none', background: 'transparent', color: 'var(--color-primary)', fontSize: '0.75rem', cursor: 'pointer', marginLeft: '8px', textDecoration: 'underline' }}
                                      >
                                        View Segment
                                      </button>
                                    )}
                                  </li>
                                ))}
                              </ul>
                            )}
                          </div>

                          {/* Action Items */}
                          <div>
                            <div style={{ display: 'flex', alignItems: 'center', gap: '6px', marginBottom: '8px' }}>
                              <span className="material-symbols-outlined" style={{ fontSize: '18px', color: 'var(--color-info)' }}>
                                assignment
                              </span>
                              <span style={{ fontWeight: 700, fontSize: '0.875rem', color: 'var(--color-on-surface)' }}>
                                Action Items & Tasks ({summaryTasks.length})
                              </span>
                            </div>

                            {summaryTasks.length === 0 ? (
                              <p style={{ margin: 0, fontSize: '0.8125rem', color: 'var(--color-on-surface-variant)' }}>
                                No tasks detected in the transcript.
                              </p>
                            ) : (
                              <div style={{ display: 'flex', flexDirection: 'column', gap: '8px' }}>
                                {summaryTasks.map((t) => (
                                  <div
                                    key={t.id}
                                    style={{
                                      padding: '8px 12px',
                                      background: 'var(--color-surface)',
                                      border: '1px solid var(--color-border)',
                                      borderRadius: '0.375rem',
                                      display: 'flex',
                                      alignItems: 'center',
                                      justifyContent: 'space-between',
                                      flexWrap: 'wrap',
                                      gap: '8px',
                                    }}
                                  >
                                    <div>
                                      <span style={{ fontWeight: 600, fontSize: '0.875rem', color: 'var(--color-on-surface)' }}>
                                        {t.title}
                                      </span>
                                      {(t.speakerDisplayName || t.speakerLabel) && (
                                        <span style={{ fontSize: '0.6875rem', color: 'var(--color-on-info-container)', background: 'var(--color-info-container)', padding: '1px 6px', borderRadius: '4px', marginLeft: '6px' }}>
                                          Spoken by: {t.speakerDisplayName || t.speakerLabel}
                                        </span>
                                      )}
                                      {t.eventDate && (
                                        <span style={{ fontSize: '0.75rem', color: 'var(--color-warning)', marginLeft: '8px' }}>
                                          Due: {t.eventDate} {t.eventTime || ''}
                                        </span>
                                      )}
                                    </div>
                                    <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
                                      {t.sourceTranscriptSegmentId && (
                                        <button
                                          type="button"
                                          onClick={() => scrollToSegment(t.sourceTranscriptSegmentId)}
                                          style={{ border: 'none', background: 'transparent', color: 'var(--color-primary)', fontSize: '0.75rem', cursor: 'pointer', textDecoration: 'underline' }}
                                        >
                                          View Segment
                                        </button>
                                      )}
                                      {t.linkedTaskId && (
                                        <button
                                          onClick={() => navigate('/tasks')}
                                          className="btn btn-primary"
                                          style={{ padding: '3px 8px', fontSize: '0.6875rem' }}
                                        >
                                          View in Tasks
                                        </button>
                                      )}
                                    </div>
                                  </div>
                                ))}
                              </div>
                            )}
                          </div>
                        </div>
                      </div>
                    )}
                  </>
                )}
              </div>
            </>
          ) : (
            <div style={{ flex: 1, display: 'flex', flexDirection: 'column', alignItems: 'center', justifyContent: 'center', color: 'var(--color-on-surface-variant)' }}>
              <span className="material-symbols-outlined" style={{ fontSize: '48px', marginBottom: '12px', opacity: 0.4 }}>
                video_camera_front
              </span>
              <h3 style={{ margin: 0, fontSize: '1.125rem', fontWeight: 600, color: 'var(--color-on-surface)' }}>Select a Meeting</h3>
              <p style={{ margin: '4px 0 16px', fontSize: '0.8125rem' }}>Choose a meeting from the sidebar or schedule a new one.</p>
              <button
                className="btn btn-primary"
                onClick={() => {
                  setScheduleError(null);
                  setShowScheduleModal(true);
                }}
              >
                Schedule New Meeting
              </button>
            </div>
          )}
        </div>
      </main>

      {/* Schedule Meeting Modal */}
      {showScheduleModal && (
        <div
          style={{
            position: 'fixed',
            inset: 0,
            background: 'rgba(0,0,0,0.5)',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
            zIndex: 1000,
          }}
        >
          <div
            className="meeting-panel-card"
            style={{
              width: '520px',
              maxWidth: '90vw',
              padding: '1.5rem',
              display: 'flex',
              flexDirection: 'column',
              gap: '1rem',
              boxShadow: '0 8px 32px rgba(0,0,0,0.24)',
            }}
          >
            <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
              <h2 style={{ margin: 0, fontSize: '1.125rem', fontWeight: 700, color: 'var(--color-on-surface)' }}>Schedule Meeting</h2>
              <button
                onClick={() => setShowScheduleModal(false)}
                style={{ border: 'none', background: 'transparent', cursor: 'pointer', color: 'var(--color-on-surface-variant)' }}
              >
                <span className="material-symbols-outlined">close</span>
              </button>
            </div>

            {scheduleError && (
              <div style={{ padding: '8px 12px', background: 'var(--color-error-container)', color: 'var(--color-on-error-container)', borderRadius: '0.25rem', fontSize: '0.8125rem' }}>
                {scheduleError}
              </div>
            )}

            <form onSubmit={handleScheduleSubmit} style={{ display: 'flex', flexDirection: 'column', gap: '12px' }}>
              <div>
                <label style={{ display: 'block', fontSize: '0.75rem', fontWeight: 600, color: 'var(--color-on-surface-variant)', marginBottom: '4px' }}>Title *</label>
                <input
                  type="text"
                  placeholder="e.g. Sprint Planning, Architecture Sync"
                  value={scheduleForm.title}
                  onChange={(e) => setScheduleForm({ ...scheduleForm, title: e.target.value })}
                  className="meeting-input"
                  style={{ padding: '8px 10px' }}
                  required
                />
              </div>

              <div>
                <label style={{ display: 'block', fontSize: '0.75rem', fontWeight: 600, color: 'var(--color-on-surface-variant)', marginBottom: '4px' }}>Description</label>
                <textarea
                  rows={3}
                  placeholder="Agenda and notes..."
                  value={scheduleForm.description}
                  onChange={(e) => setScheduleForm({ ...scheduleForm, description: e.target.value })}
                  className="meeting-input"
                  style={{ padding: '8px 10px' }}
                />
              </div>

              <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '10px' }}>
                <div>
                  <label style={{ display: 'block', fontSize: '0.75rem', fontWeight: 600, color: 'var(--color-on-surface-variant)', marginBottom: '4px' }}>Start Time *</label>
                  <input
                    type="datetime-local"
                    value={scheduleForm.scheduledStartTime}
                    onChange={(e) => setScheduleForm({ ...scheduleForm, scheduledStartTime: e.target.value })}
                    className="meeting-input"
                    style={{ padding: '8px 10px' }}
                    required
                  />
                </div>
                <div>
                  <label style={{ display: 'block', fontSize: '0.75rem', fontWeight: 600, color: 'var(--color-on-surface-variant)', marginBottom: '4px' }}>End Time *</label>
                  <input
                    type="datetime-local"
                    value={scheduleForm.scheduledEndTime}
                    onChange={(e) => setScheduleForm({ ...scheduleForm, scheduledEndTime: e.target.value })}
                    className="meeting-input"
                    style={{ padding: '8px 10px' }}
                    required
                  />
                </div>
              </div>

              <div>
                <label style={{ display: 'block', fontSize: '0.75rem', fontWeight: 600, color: 'var(--color-on-surface-variant)', marginBottom: '4px' }}>Meeting URL (optional)</label>
                <input
                  type="url"
                  placeholder="https://..."
                  value={scheduleForm.meetingUrl}
                  onChange={(e) => setScheduleForm({ ...scheduleForm, meetingUrl: e.target.value })}
                  className="meeting-input"
                  style={{ padding: '8px 10px' }}
                />
              </div>

              <div>
                <label style={{ display: 'block', fontSize: '0.75rem', fontWeight: 600, color: 'var(--color-on-surface-variant)', marginBottom: '4px' }}>Invite Participants</label>
                <select
                  multiple
                  value={scheduleForm.participantIds.map(String)}
                  onChange={(e) => {
                    const selected = Array.from(e.target.selectedOptions, (option) => Number(option.value));
                    setScheduleForm({ ...scheduleForm, participantIds: selected });
                  }}
                  className="meeting-input"
                  style={{ height: '80px', padding: '6px' }}
                >
                  {workspaceMembers
                    .filter((m) => m.id !== user?.id)
                    .map((m) => (
                      <option key={m.id} value={m.id}>
                        {m.fullName || m.email}
                      </option>
                    ))}
                </select>
                <span style={{ fontSize: '0.6875rem', color: 'var(--color-on-surface-variant)' }}>Hold Ctrl/Cmd to select multiple members</span>
              </div>

              <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '8px', marginTop: '12px' }}>
                <button
                  type="button"
                  className="btn btn-secondary"
                  onClick={() => setShowScheduleModal(false)}
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  className="btn btn-primary"
                  disabled={isSubmittingSchedule}
                >
                  {isSubmittingSchedule ? 'Scheduling...' : 'Schedule Meeting'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}
    </div>
  );
}

