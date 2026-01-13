package com.example.factory;

import com.example.factory.model.Event;
import com.example.factory.model.EventRecord;
import com.example.factory.service.EventService;
import com.example.factory.store.EventStore;
import com.example.factory.dto.StatsResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

public class EventServiceTests {
    private EventService eventService;
    private EventStore eventStore;
    private Instant baseTime;

    @BeforeEach
    public void setUp() {
        eventStore = new EventStore();
        eventService = new EventService(eventStore);
        baseTime = Instant.now().minusSeconds(3600); // 1 hour ago to avoid "future event" validation
    }

    /**
     * Test 1: Identical duplicate eventId should be deduped
     */
    @Test
    public void testIdenticalDuplicateDedupe() {
        Event event1 = createEvent("E-1", "M-001", baseTime, 1000, 2, null, null);
        Event event2 = createEvent("E-1", "M-001", baseTime, 1000, 2, null, null); // identical

        eventService.ingestEvent(event1);
        EventService.BatchIngestStats stats = eventService.ingestBatch(List.of(event2));

        assertEquals(0, stats.accepted, "Identical event should be deduped");
        assertEquals(1, stats.deduped, "Should have 1 deduped");
        assertEquals(0, stats.updated, "Should have 0 updated");
        assertEquals(0, stats.rejected, "Should have 0 rejected");
    }

    /**
     * Test 2: Different payload + newer receivedTime should trigger update
     */
    @Test
    public void testUpdateWithNewerReceivedTime() {
        Event event1 = createEventWithReceivedTime("E-2", "M-001", baseTime, 1000, 2, 
                baseTime.minusSeconds(10));
        Event event2 = createEventWithReceivedTime("E-2", "M-001", baseTime, 1500, 3, 
                baseTime); // newer receivedTime, different payload

        eventService.ingestEvent(event1);
        EventService.BatchIngestStats stats = eventService.ingestBatch(List.of(event2));

        assertEquals(0, stats.accepted, "New event should not be accepted");
        assertEquals(0, stats.deduped, "Should have 0 deduped");
        assertEquals(1, stats.updated, "Should have 1 updated");
        assertEquals(0, stats.rejected, "Should have 0 rejected");

        // Verify the update was applied
        EventRecord updated = eventStore.get("E-2");
        assertEquals(1500, updated.durationMs, "Duration should be updated");
        assertEquals(3, updated.defectCount, "Defect count should be updated");
    }

    /**
     * Test 3: Different payload + older receivedTime should be ignored
     */
    @Test
    public void testIgnoreWithOlderReceivedTime() {
        Event event1 = createEventWithReceivedTime("E-3", "M-001", baseTime, 1000, 2, 
                baseTime); // newer
        Event event2 = createEventWithReceivedTime("E-3", "M-001", baseTime, 1500, 3, 
                baseTime.minusSeconds(10)); // older receivedTime

        eventService.ingestEvent(event1);
        EventService.BatchIngestStats stats = eventService.ingestBatch(List.of(event2));

        assertEquals(0, stats.accepted);
        assertEquals(0, stats.deduped);
        assertEquals(0, stats.updated);
        assertEquals(1, stats.rejected, "Older revision should be rejected");

        // Verify stored record is unchanged
        EventRecord stored = eventStore.get("E-3");
        assertEquals(1000, stored.durationMs, "Duration should remain unchanged");
        assertEquals(2, stored.defectCount, "Defect count should remain unchanged");
    }

    /**
     * Test 4: Invalid duration (negative) should be rejected
     */
    @Test
    public void testInvalidDurationNegativeRejection() {
        Event event = createEvent("E-4", "M-001", baseTime, -100, 2, null, null);

        EventService.BatchIngestStats stats = eventService.ingestBatch(List.of(event));

        assertEquals(0, stats.accepted);
        assertEquals(1, stats.rejected);
        assertEquals(1, stats.rejections.size());
        assertEquals("INVALID_DURATION", stats.rejections.get(0).reason);
    }

    /**
     * Test 5: Future eventTime (> 15 minutes) should be rejected
     */
    @Test
    public void testFutureEventTimeRejection() {
        Instant futureTime = Instant.now().plusSeconds(1000); // way more than 15 minutes
        Event event = createEvent("E-5", "M-001", futureTime, 1000, 2, null, null);

        EventService.BatchIngestStats stats = eventService.ingestBatch(List.of(event));

        assertEquals(0, stats.accepted);
        assertEquals(1, stats.rejected);
        assertEquals(1, stats.rejections.size());
        assertEquals("FUTURE_EVENT", stats.rejections.get(0).reason);
    }

    /**
     * Test 6: defectCount = -1 should be ignored for defect calculations
     */
    @Test
    public void testDefectCountNegativeOneIgnored() {
        // Create events in a specific time window
        Instant start = baseTime;
        Instant end = baseTime.plusSeconds(3600); // 1 hour

        Event event1 = createEvent("E-6a", "M-001", baseTime.plusSeconds(100), 1000, 5, "F-01", "L-01");
        Event event2 = createEvent("E-6b", "M-001", baseTime.plusSeconds(200), 1000, -1, "F-01", "L-01"); // unknown defects
        Event event3 = createEvent("E-6c", "M-001", baseTime.plusSeconds(300), 1000, 3, "F-01", "L-01");

        eventService.ingestBatch(List.of(event1, event2, event3));

        StatsResponse stats = eventService.getStats("M-001", start, end);

        assertEquals(3, stats.eventsCount, "All 3 events should be counted");
        assertEquals(8, stats.defectsCount, "Only 5+3=8 defects counted (not -1)");
    }

    /**
     * Test 7: start/end boundary correctness (inclusive/exclusive)
     */
    @Test
    public void testStartEndBoundaryCorrectness() {
        Instant t1 = baseTime;
        Instant t2 = baseTime.plusSeconds(100);
        Instant t3 = baseTime.plusSeconds(200);
        Instant t4 = baseTime.plusSeconds(300);

        Event e1 = createEvent("E-7a", "M-001", t1, 1000, 1, null, null);
        Event e2 = createEvent("E-7b", "M-001", t2, 1000, 1, null, null);
        Event e3 = createEvent("E-7c", "M-001", t3, 1000, 1, null, null);
        Event e4 = createEvent("E-7d", "M-001", t4, 1000, 1, null, null);

        eventService.ingestBatch(List.of(e1, e2, e3, e4));

        // Query from t2 (inclusive) to t4 (exclusive)
        StatsResponse stats = eventService.getStats("M-001", t2, t4);

        // Should include t2 and t3, but not t1 (before) and not t4 (at boundary, exclusive)
        assertEquals(2, stats.eventsCount, "Should include events at t2 and t3 only");
    }

    /**
     * Test 8: Thread-safety test - concurrent ingestion
     */
    @Test
    public void testThreadSafetyConcurrentIngestion() throws InterruptedException {
        int numThreads = 10;
        int eventsPerThread = 100;
        ExecutorService executor = Executors.newFixedThreadPool(numThreads);
        CountDownLatch latch = new CountDownLatch(numThreads);
        AtomicInteger totalProcessed = new AtomicInteger(0);

        // Each thread ingests events
        for (int t = 0; t < numThreads; t++) {
            final int threadId = t;
            executor.submit(() -> {
                List<Event> events = new ArrayList<>();
                for (int i = 0; i < eventsPerThread; i++) {
                    String eventId = "E-" + threadId + "-" + i;
                    Event event = createEvent(eventId, "M-001", baseTime.plusSeconds(i), 1000, 1, null, null);
                    events.add(event);
                }
                EventService.BatchIngestStats stats = eventService.ingestBatch(events);
                totalProcessed.addAndGet(stats.accepted);
                latch.countDown();
            });
        }

        latch.await();
        executor.shutdown();

        // Verify all events were processed
        assertEquals(numThreads * eventsPerThread, totalProcessed.get(), "All events should be accepted");
        assertEquals(numThreads * eventsPerThread, eventStore.allEvents().size(), 
                "Store should contain all events");
    }

    /**
     * Test 9: Invalid duration (exceeds 6 hours) should be rejected
     */
    @Test
    public void testInvalidDurationExceeds6Hours() {
        long sixHoursAndOne = 6 * 60 * 60 * 1000 + 1;
        Event event = createEvent("E-9", "M-001", baseTime, sixHoursAndOne, 2, null, null);

        EventService.BatchIngestStats stats = eventService.ingestBatch(List.of(event));

        assertEquals(0, stats.accepted);
        assertEquals(1, stats.rejected);
        assertEquals("INVALID_DURATION", stats.rejections.get(0).reason);
    }

    /**
     * Test 10: Valid duration at boundary (exactly 6 hours) should be accepted
     */
    @Test
    public void testValidDurationAt6HoursBoundary() {
        long exactlySixHours = 6 * 60 * 60 * 1000;
        Event event = createEvent("E-10", "M-001", baseTime, exactlySixHours, 2, null, null);

        EventService.BatchIngestStats stats = eventService.ingestBatch(List.of(event));

        assertEquals(1, stats.accepted);
        assertEquals(0, stats.rejected);
    }

    // ==================== Helper Methods ====================

    private Event createEvent(String eventId, String machineId, Instant eventTime, 
                            long durationMs, int defectCount, String factoryId, String lineId) {
        Event event = new Event();
        event.eventId = eventId;
        event.machineId = machineId;
        event.eventTime = OffsetDateTime.ofInstant(eventTime, ZoneOffset.UTC);
        event.durationMs = durationMs;
        event.defectCount = defectCount;
        event.factoryId = factoryId;
        event.lineId = lineId;
        return event;
    }

    private Event createEventWithReceivedTime(String eventId, String machineId, Instant eventTime,
                                            long durationMs, int defectCount, Instant receivedTime) {
        Event event = createEvent(eventId, machineId, eventTime, durationMs, defectCount, null, null);
        event.receivedTime = OffsetDateTime.ofInstant(receivedTime, ZoneOffset.UTC);
        return event;
    }
}
