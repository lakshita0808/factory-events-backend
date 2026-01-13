package com.example.factory.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public class StatsResponse {
    public String machineId;
    public String start;
    public String end;
    public long eventsCount;
    public long defectsCount;
    public double avgDefectRate;
    public String status;

    public StatsResponse(String machineId, String start, String end, long eventsCount, long defectsCount, double avgDefectRate, String status) {
        this.machineId = machineId;
        this.start = start;
        this.end = end;
        this.eventsCount = eventsCount;
        this.defectsCount = defectsCount;
        this.avgDefectRate = avgDefectRate;
        this.status = status;
    }
}
