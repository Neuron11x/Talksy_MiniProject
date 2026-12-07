package com.talksy.websocket;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Size;

/**
 * Payload sent by a STOMP client when posting a channel or direct message.
 * Supports text content and optional file attachments.
 */
public class StompSendMessagePayload {

    @Size(max = 10000, message = "Message content must not exceed 10000 characters")
    private String content;

    @Size(max = 500)
    private String attachmentUrl;

    @Size(max = 255)
    private String attachmentName;

    @Size(max = 100)
    private String attachmentType;

    private Long attachmentSize;

    public StompSendMessagePayload() {}

    @AssertTrue(message = "Message content must not be blank")
    public boolean isValid() {
        return (content != null && !content.trim().isEmpty())
                || (attachmentUrl != null && !attachmentUrl.trim().isEmpty());
    }

    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }

    public String getAttachmentUrl() { return attachmentUrl; }
    public void setAttachmentUrl(String attachmentUrl) { this.attachmentUrl = attachmentUrl; }

    public String getAttachmentName() { return attachmentName; }
    public void setAttachmentName(String attachmentName) { this.attachmentName = attachmentName; }

    public String getAttachmentType() { return attachmentType; }
    public void setAttachmentType(String attachmentType) { this.attachmentType = attachmentType; }

    public Long getAttachmentSize() { return attachmentSize; }
    public void setAttachmentSize(Long attachmentSize) { this.attachmentSize = attachmentSize; }
}
