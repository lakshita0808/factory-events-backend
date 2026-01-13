package com.example.factory.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public class IngestResult {
    public String eventId;
    public String outcome;
    public String reason;

    public IngestResult(String eventId, String outcome, String reason) {
        this.eventId = eventId;
        this.outcome = outcome;
        this.reason = reason;
    }
}
