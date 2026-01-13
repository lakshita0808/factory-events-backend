package com.example.factory.model;

import java.time.Instant;

public class EventRecord {
    public final String eventId;
    public final Instant eventTime;
    public final long durationMs;
    public final int defectCount;
    public final String machineId;
    public final String factoryId;
    public final String lineId;

    // server receipt time
    public final Instant storedReceivedTime;

    // client's receivedTime used only to compare versions (nullable)
    public final Instant clientReceivedTimeForComparison;

    public EventRecord(String eventId, Instant eventTime, long durationMs, int defectCount, String machineId,
                       String factoryId, String lineId, Instant storedReceivedTime, Instant clientReceivedTimeForComparison){
        this.eventId = eventId;
        this.eventTime = eventTime;
        this.durationMs = durationMs;
        this.defectCount = defectCount;
        this.machineId = machineId;
        this.factoryId = factoryId;
        this.lineId = lineId;
        this.storedReceivedTime = storedReceivedTime;
        this.clientReceivedTimeForComparison = clientReceivedTimeForComparison;
    }

    public boolean payloadEquals(EventRecord other){
        if(other == null) return false;
        return this.eventTime.equals(other.eventTime)
                && this.durationMs == other.durationMs
                && this.defectCount == other.defectCount
                && ((this.machineId == null && other.machineId == null) || (this.machineId != null && this.machineId.equals(other.machineId)))
                && ((this.factoryId == null && other.factoryId == null) || (this.factoryId != null && this.factoryId.equals(other.factoryId)))
                && ((this.lineId == null && other.lineId == null) || (this.lineId != null && this.lineId.equals(other.lineId)));
    }
}