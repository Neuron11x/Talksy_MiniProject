import { apiRequest } from './apiClient';

/**
 * Service for managing meetings, participants, transcripts, and intelligence insights.
 */
export const meetingService = {
  /**
   * Lists meetings in a workspace with optional status filter and search query.
   */
  async listMeetings(workspaceId, { status, search } = {}) {
    if (!workspaceId) throw new Error('Workspace ID is required');

    const params = new URLSearchParams();
    if (status) params.append('status', status);
    if (search) params.append('search', search);

    const queryString = params.toString() ? `?${params.toString()}` : '';
    return apiRequest(`/api/workspaces/${workspaceId}/meetings${queryString}`);
  },

  /**
   * Retrieves a single meeting by ID.
   */
  async getMeeting(workspaceId, meetingId) {
    if (!workspaceId || !meetingId) throw new Error('Workspace ID and Meeting ID are required');
    return apiRequest(`/api/workspaces/${workspaceId}/meetings/${meetingId}`);
  },

  /**
   * Creates a new meeting.
   */
  async createMeeting(workspaceId, data) {
    if (!workspaceId) throw new Error('Workspace ID is required');
    return apiRequest(`/api/workspaces/${workspaceId}/meetings`, {
      method: 'POST',
      body: JSON.stringify(data),
    });
  },

  /**
   * Updates an existing meeting.
   */
  async updateMeeting(workspaceId, meetingId, data) {
    if (!workspaceId || !meetingId) throw new Error('Workspace ID and Meeting ID are required');
    return apiRequest(`/api/workspaces/${workspaceId}/meetings/${meetingId}`, {
      method: 'PATCH',
      body: JSON.stringify(data),
    });
  },

  /**
   * Cancels a meeting.
   */
  async cancelMeeting(workspaceId, meetingId) {
    if (!workspaceId || !meetingId) throw new Error('Workspace ID and Meeting ID are required');
    return apiRequest(`/api/workspaces/${workspaceId}/meetings/${meetingId}`, {
      method: 'DELETE',
    });
  },

  /**
   * Retrieves participants for a meeting.
   */
  async listParticipants(workspaceId, meetingId) {
    if (!workspaceId || !meetingId) throw new Error('Workspace ID and Meeting ID are required');
    return apiRequest(`/api/workspaces/${workspaceId}/meetings/${meetingId}/participants`);
  },

  /**
   * Adds a workspace member to a meeting.
   */
  async addParticipant(workspaceId, meetingId, { userId, role = 'ATTENDEE' }) {
    if (!workspaceId || !meetingId) throw new Error('Workspace ID and Meeting ID are required');
    return apiRequest(`/api/workspaces/${workspaceId}/meetings/${meetingId}/participants`, {
      method: 'POST',
      body: JSON.stringify({ userId, role }),
    });
  },

  /**
   * Removes a participant from a meeting.
   */
  async removeParticipant(workspaceId, meetingId, userId) {
    if (!workspaceId || !meetingId || !userId) throw new Error('Workspace ID, Meeting ID, and User ID are required');
    return apiRequest(`/api/workspaces/${workspaceId}/meetings/${meetingId}/participants/${userId}`, {
      method: 'DELETE',
    });
  },

  /**
   * Ingests pasted transcript text for a meeting.
   */
  async ingestPastedText(workspaceId, meetingId, { text, language = 'en' }) {
    if (!workspaceId || !meetingId) throw new Error('Workspace ID and Meeting ID are required');
    return apiRequest(`/api/workspaces/${workspaceId}/meetings/${meetingId}/transcript/text`, {
      method: 'POST',
      body: JSON.stringify({ text, language }),
    });
  },

  /**
   * Ingests an uploaded transcript file (.txt, .vtt, .srt) for a meeting.
   */
  async ingestUploadedFile(workspaceId, meetingId, file) {
    if (!workspaceId || !meetingId || !file) throw new Error('Workspace ID, Meeting ID, and File are required');

    const formData = new FormData();
    formData.append('file', file);

    return apiRequest(`/api/workspaces/${workspaceId}/meetings/${meetingId}/transcript/file`, {
      method: 'POST',
      body: formData,
    });
  },

  /**
   * Retrieves the latest transcript for a meeting.
   */
  async getTranscript(workspaceId, meetingId) {
    if (!workspaceId || !meetingId) throw new Error('Workspace ID and Meeting ID are required');
    return apiRequest(`/api/workspaces/${workspaceId}/meetings/${meetingId}/transcript`);
  },

  /**
   * Retrieves segments for a meeting transcript.
   */
  async getTranscriptSegments(workspaceId, meetingId) {
    if (!workspaceId || !meetingId) throw new Error('Workspace ID and Meeting ID are required');
    return apiRequest(`/api/workspaces/${workspaceId}/meetings/${meetingId}/transcript/segments`);
  },

  /**
   * Retrieves Conversation Intelligence insights originating from a meeting.
   */
  async getMeetingInsights(workspaceId, meetingId) {
    if (!workspaceId || !meetingId) throw new Error('Workspace ID and Meeting ID are required');
    return apiRequest(`/api/workspaces/${workspaceId}/meetings/${meetingId}/insights`);
  },

  /**
   * Generates or regenerates AI Conversation Intelligence insights using Groq.
   */
  async generateMeetingInsights(workspaceId, meetingId) {
    if (!workspaceId || !meetingId) throw new Error('Workspace ID and Meeting ID are required');
    return apiRequest(`/api/workspaces/${workspaceId}/meetings/${meetingId}/insights/generate`, {
      method: 'POST',
    });
  },

  /**
   * Uploads an audio or video recording for transcription.
   */
  async uploadMedia(workspaceId, meetingId, file) {
    if (!workspaceId || !meetingId || !file) throw new Error('Workspace ID, Meeting ID, and File are required');

    const formData = new FormData();
    formData.append('file', file);

    return apiRequest(`/api/workspaces/${workspaceId}/meetings/${meetingId}/media`, {
      method: 'POST',
      body: formData,
    });
  },

  /**
   * Imports an audio/video recording or caption track from a public HTTPS URL.
   */
  async importMediaFromUrl(workspaceId, meetingId, url, title = null) {
    if (!workspaceId || !meetingId || !url) throw new Error('Workspace ID, Meeting ID, and Recording URL are required');

    const payload = { url: url.trim() };
    if (title && title.trim()) {
      payload.title = title.trim();
    }

    return apiRequest(`/api/workspaces/${workspaceId}/meetings/${meetingId}/media/from-url`, {
      method: 'POST',
      body: JSON.stringify(payload),
    });
  },

  /**
   * Lists all media uploaded for a meeting.
   */
  async listMedia(workspaceId, meetingId) {
    if (!workspaceId || !meetingId) throw new Error('Workspace ID and Meeting ID are required');
    return apiRequest(`/api/workspaces/${workspaceId}/meetings/${meetingId}/media`);
  },

  /**
   * Retrieves single media item with latest job status.
   */
  async getMedia(workspaceId, meetingId, mediaId) {
    if (!workspaceId || !meetingId || !mediaId) throw new Error('Workspace ID, Meeting ID, and Media ID are required');
    return apiRequest(`/api/workspaces/${workspaceId}/meetings/${meetingId}/media/${mediaId}`);
  },

  /**
   * Retries a failed transcription job.
   */
  async retryTranscriptionJob(workspaceId, meetingId, mediaId) {
    if (!workspaceId || !meetingId || !mediaId) throw new Error('Workspace ID, Meeting ID, and Media ID are required');
    return apiRequest(`/api/workspaces/${workspaceId}/meetings/${meetingId}/media/${mediaId}/retry`, {
      method: 'POST',
    });
  },

  /**
   * Retrieves aggregated speaker statistics and identity mappings for a meeting's transcript.
   */
  async getSpeakers(workspaceId, meetingId) {
    if (!workspaceId || !meetingId) throw new Error('Workspace ID and Meeting ID are required');
    return apiRequest(`/api/workspaces/${workspaceId}/meetings/${meetingId}/transcript/speakers`);
  },

  /**
   * Persists or updates a participant/custom identity mapping for a speaker label.
   */
  async saveSpeakerMapping(workspaceId, meetingId, speakerLabel, { participantId = null, customDisplayLabel = null } = {}) {
    if (!workspaceId || !meetingId || !speakerLabel) {
      throw new Error('Workspace ID, Meeting ID, and Speaker Label are required');
    }
    return apiRequest(
      `/api/workspaces/${workspaceId}/meetings/${meetingId}/transcript/speakers/${encodeURIComponent(speakerLabel)}/mapping`,
      {
        method: 'POST',
        body: JSON.stringify({ participantId, customDisplayLabel }),
      }
    );
  },

  /**
   * Removes an identity mapping for a speaker label, reverting to anonymous speaker label.
   */
  async deleteSpeakerMapping(workspaceId, meetingId, speakerLabel) {
    if (!workspaceId || !meetingId || !speakerLabel) {
      throw new Error('Workspace ID, Meeting ID, and Speaker Label are required');
    }
    return apiRequest(
      `/api/workspaces/${workspaceId}/meetings/${meetingId}/transcript/speakers/${encodeURIComponent(speakerLabel)}/mapping`,
      {
        method: 'DELETE',
      }
    );
  },

  /**
   * Retries speaker diarization for an existing completed media transcript.
   */
  async retryDiarization(workspaceId, meetingId, mediaId) {
    if (!workspaceId || !meetingId || !mediaId) {
      throw new Error('Workspace ID, Meeting ID, and Media ID are required');
    }
    return apiRequest(`/api/workspaces/${workspaceId}/meetings/${meetingId}/media/${mediaId}/retry-diarization`, {
      method: 'POST',
    });
  },

  /**
   * Generates or regenerates an AI meeting summary using Groq (or deterministic fallback).
   */
  async generateSummary(workspaceId, meetingId) {
    if (!workspaceId || !meetingId) {
      throw new Error('Workspace ID and Meeting ID are required');
    }
    return apiRequest(`/api/workspaces/${workspaceId}/meetings/${meetingId}/summary`, {
      method: 'POST',
    });
  },

  /**
   * Fetches the existing persisted meeting summary.
   */
  async getMeetingSummary(workspaceId, meetingId) {
    if (!workspaceId || !meetingId) {
      throw new Error('Workspace ID and Meeting ID are required');
    }
    return apiRequest(`/api/workspaces/${workspaceId}/meetings/${meetingId}/summary`);
  },
};

