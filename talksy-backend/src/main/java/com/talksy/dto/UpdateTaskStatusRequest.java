package com.talksy.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class UpdateTaskStatusRequest {

    @NotBlank(message = "Task status is required")
    @Size(max = 50, message = "Status cannot exceed 50 characters")
    private String status;

    public UpdateTaskStatusRequest() {}

    public UpdateTaskStatusRequest(String status) {
        this.status = status;
    }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
}
