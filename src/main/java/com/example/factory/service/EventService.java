package com.example.factory.service;

import com.example.factory.model.Event;
import com.example.factory.model.EventRecord;
import com.example.factory.store.EventStore;
import com.example.factory.dto.StatsResponse;
import com.example.factory.dto.TopDefectLinesResponse;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Service
public class EventService {
    private final EventStore store;
    private static final long MAX_DURATION_MS = 6 * 60 * 60 * 1000; // 6 hours
    private static final long FUTURE_THRESHOLD_MS = 15 * 60 * 1000; // 15 minutes

    public EventService(EventStore store) {
        this.store = store;
    }

    /**
     * Validates a single event according to business rules
     * @return null if valid, error reason if invalid
     */
    public String validateEvent(Event event) {
        if (event == null || event.eventId == null || event.eventTime == null || event.machineId == null) {
            return "MISSING_REQUIRED_FIELDS";
        }

        // Check duration bounds
        if (event.durationMs < 0) {
            return "INVALID_DURATION";
        }
        if (event.durationMs > MAX_DURATION_MS) {
            return "INVALID_DURATION";
        }

        // Check if eventTime is not more than 15 minutes in the future
        Instant eventInstant = event.eventTime.toInstant();
        Instant now = Instant.now();
        Instant maxFutureTime = now.plusMillis(FUTURE_THRESHOLD_MS);
        if (eventInstant.isAfter(maxFutureTime)) {
            return "FUTURE_EVENT";
        }

        return null; // valid
    }

    /**
     * Ingest a single event through validation and storage
     * Returns null if successful, error reason if validation failed
     */
    public void ingestEvent(Event event) {
        String validationError = validateEvent(event);
        if (validationError != null) {
            throw new IllegalArgumentException("Validation failed: " + validationError);
        }
        store.ingest(event);
    }

    /**
     * Ingest a batch of events and return statistics
     */
    public BatchIngestStats ingestBatch(List<Event> events) {
        List<BatchIngestStats.RejectionRecord> rejections = new ArrayList<>();
        int accepted = 0;
        int deduped = 0;
        int updated = 0;
        int rejected = 0;

        for (Event event : events) {
            String validationError = validateEvent(event);
            if (validationError != null) {
                rejected++;
                rejections.add(new BatchIngestStats.RejectionRecord(event.eventId, validationError));
                continue;
            }

            EventStore.IngestResult result = store.ingest(event);
            switch (result.outcome) {
                case ADDED -> accepted++;
                case DEDUPED -> deduped++;
                case UPDATED -> updated++;
                case IGNORED -> rejected++; // older revision treated as rejection
            }
        }

        return new BatchIngestStats(accepted, deduped, updated, rejected, rejections);
    }

    /**
     * Query stats for a specific machine within a time window
     */
    public StatsResponse getStats(String machineId, Instant start, Instant end) {
        Collection<EventRecord> allRecords = store.allEvents();

        // Filter by machineId and time window
        List<EventRecord> filtered = allRecords.stream()
                .filter(r -> r.machineId.equals(machineId))
                .filter(r -> !r.eventTime.isBefore(start) && r.eventTime.isBefore(end))
                .collect(Collectors.toList());

        long eventsCount = filtered.size();
        long defectsCount = filtered.stream()
                .filter(r -> r.defectCount >= 0) // exclude -1 (unknown)
                .mapToLong(r -> r.defectCount)
                .sum();

        // Calculate window duration in hours
        long windowSeconds = end.getEpochSecond() - start.getEpochSecond();
        double windowHours = windowSeconds / 3600.0;
        double avgDefectRate = windowHours > 0 ? defectsCount / windowHours : 0;

        String status = avgDefectRate < 2.0 ? "Healthy" : "Warning";

        return new StatsResponse(
                machineId,
                formatInstant(start),
                formatInstant(end),
                eventsCount,
                defectsCount,
                Math.round(avgDefectRate * 100.0) / 100.0,
                status
        );
    }

    /**
     * Get top defect lines within a factory and time window
     */
    public TopDefectLinesResponse getTopDefectLines(String factoryId, Instant from, Instant to, int limit) {
        Collection<EventRecord> allRecords = store.allEvents();

        // Group by lineId, filter by factoryId and time window
        Map<String, LineStats> lineStatsMap = new ConcurrentHashMap<>();

        allRecords.stream()
                .filter(r -> r.factoryId != null && r.factoryId.equals(factoryId))
                .filter(r -> !r.eventTime.isBefore(from) && r.eventTime.isBefore(to))
                .forEach(r -> {
                    String lineId = r.lineId != null ? r.lineId : "UNKNOWN";
                    lineStatsMap.computeIfAbsent(lineId, k -> new LineStats())
                            .addEvent(r.defectCount);
                });

        // Sort by totalDefects descending and limit
        List<TopDefectLinesResponse.LineDefectStats> lines = lineStatsMap.entrySet()
                .stream()
                .map(e -> {
                    LineStats stats = e.getValue();
                    double defectsPercent = stats.eventCount > 0
                            ? Math.round((stats.totalDefects * 100.0 / stats.eventCount) * 100.0) / 100.0
                            : 0;
                    return new TopDefectLinesResponse.LineDefectStats(
                            e.getKey(),
                            stats.totalDefects,
                            stats.eventCount,
                            defectsPercent
                    );
                })
                .sorted((a, b) -> Long.compare(b.totalDefects, a.totalDefects))
                .limit(limit)
                .collect(Collectors.toList());

        return new TopDefectLinesResponse(lines);
    }

    private String formatInstant(Instant instant) {
        return DateTimeFormatter.ISO_INSTANT.format(instant);
    }

    /**
     * Helper class to track line stats
     */
    private static class LineStats {
        long totalDefects = 0;
        long eventCount = 0;

        void addEvent(int defectCount) {
            eventCount++;
            if (defectCount >= 0) {
                totalDefects += defectCount;
            }
        }
    }

    /**
     * Batch ingest statistics
     */
    public static class BatchIngestStats {
        public int accepted;
        public int deduped;
        public int updated;
        public int rejected;
        public List<RejectionRecord> rejections;

        public BatchIngestStats(int accepted, int deduped, int updated, int rejected, List<RejectionRecord> rejections) {
            this.accepted = accepted;
            this.deduped = deduped;
            this.updated = updated;
            this.rejected = rejected;
            this.rejections = rejections;
        }

        public static class RejectionRecord {
            public String eventId;
            public String reason;

            public RejectionRecord(String eventId, String reason) {
                this.eventId = eventId;
                this.reason = reason;
            }
        }
    }

    public EventStore getStore() {
        return store;
    }
}
