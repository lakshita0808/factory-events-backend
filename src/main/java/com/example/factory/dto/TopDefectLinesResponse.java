package com.example.factory.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public class TopDefectLinesResponse {
    public List<LineDefectStats> lines;

    public TopDefectLinesResponse(List<LineDefectStats> lines) {
        this.lines = lines;
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class LineDefectStats {
        public String lineId;
        public long totalDefects;
        public long eventCount;
        public double defectsPercent;

        public LineDefectStats(String lineId, long totalDefects, long eventCount, double defectsPercent) {
            this.lineId = lineId;
            this.totalDefects = totalDefects;
            this.eventCount = eventCount;
            this.defectsPercent = defectsPercent;
        }
    }
}
