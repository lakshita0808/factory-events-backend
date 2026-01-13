package com.example.factory.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public class BatchIngestResponse {
    public int accepted;
    public int deduped;
    public int updated;
    public int rejected;
    public List<RejectionDetails> rejections;

    public BatchIngestResponse(int accepted, int deduped, int updated, int rejected, List<RejectionDetails> rejections) {
        this.accepted = accepted;
        this.deduped = deduped;
        this.updated = updated;
        this.rejected = rejected;
        this.rejections = rejections;
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class RejectionDetails {
        public String eventId;
        public String reason;

        public RejectionDetails(String eventId, String reason) {
            this.eventId = eventId;
            this.reason = reason;
        }
    }
}
