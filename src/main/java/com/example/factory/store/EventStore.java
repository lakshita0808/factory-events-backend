package com.example.factory.store;

import com.example.factory.model.Event;
import com.example.factory.model.EventRecord;
import org.springframework.stereotype.Component;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class EventStore {
    // keyed by eventId
    private final ConcurrentHashMap<String, EventRecord> map = new ConcurrentHashMap<>();

    public enum IngestOutcome { ADDED, DEDUPED, UPDATED, IGNORED }

    public static class IngestResult { public final IngestOutcome outcome; public final String reason; public IngestResult(IngestOutcome o, String r){ outcome=o; reason=r;} }

    public IngestResult ingest(Event ev){
        // validation should be done prior to calling this, but double-check if you want
        Instant now = Instant.now();
        Instant clientReceived = ev.receivedTime != null ? ev.receivedTime.toInstant() : null;

        EventRecord newRec = new EventRecord(ev.eventId, ev.eventTime.toInstant(), ev.durationMs, ev.defectCount,
                ev.machineId, ev.factoryId, ev.lineId, now, clientReceived);

        final IngestResult[] result = new IngestResult[1];

        map.compute(ev.eventId, (id, existing) -> {
            if(existing == null){
                result[0] = new IngestResult(IngestOutcome.ADDED, null);
                return newRec;
            }
            // if payload identical -> dedupe
            if(newRec.payloadEquals(existing)){
                result[0] = new IngestResult(IngestOutcome.DEDUPED, null);
                return existing; // keep stored record (do not update storedReceivedTime)
            }
            // different payload: compare clientReceived timestamps (if present)
            Instant existingClientTs = existing.clientReceivedTimeForComparison;
            Instant incomingClientTs = clientReceived;
            if(incomingClientTs != null && (existingClientTs == null || incomingClientTs.isAfter(existingClientTs))){
                // treat as update
                result[0] = new IngestResult(IngestOutcome.UPDATED, null);
                // store new record but server storedReceivedTime is 'now'
                return new EventRecord(ev.eventId, ev.eventTime.toInstant(), ev.durationMs, ev.defectCount,
                        ev.machineId, ev.factoryId, ev.lineId, now, incomingClientTs);
            } else if(incomingClientTs == null){
                // If incoming has no clientReceived (can't decide), we conservatively update assuming latest
                result[0] = new IngestResult(IngestOutcome.UPDATED, null);
                return new EventRecord(ev.eventId, ev.eventTime.toInstant(), ev.durationMs, ev.defectCount,
                        ev.machineId, ev.factoryId, ev.lineId, now, null);
            } else {
                // incoming client ts older or equal -> ignore
                result[0] = new IngestResult(IngestOutcome.IGNORED, "OLDER_REVISION");
                return existing;
            }
        });

        return result[0];
    }

    public Collection<EventRecord> allEvents(){ return map.values(); }

    public EventRecord get(String eventId){ return map.get(eventId); }
}