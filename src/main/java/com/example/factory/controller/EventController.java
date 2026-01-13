package com.example.factory.controller;

import com.example.factory.model.Event;
import com.example.factory.service.EventService;
import com.example.factory.dto.BatchIngestResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;

@RestController
@RequestMapping("/events")
public class EventController {
    @Autowired
    private EventService eventService;

    /**
     * Batch ingest endpoint: POST /events/batch
     */
    @PostMapping("/batch")
    public BatchIngestResponse ingestBatch(@RequestBody List<Event> events) {
        EventService.BatchIngestStats stats = eventService.ingestBatch(events);

        List<BatchIngestResponse.RejectionDetails> rejectionDetails = new ArrayList<>();
        for (EventService.BatchIngestStats.RejectionRecord rejection : stats.rejections) {
            rejectionDetails.add(new BatchIngestResponse.RejectionDetails(rejection.eventId, rejection.reason));
        }

        return new BatchIngestResponse(
                stats.accepted,
                stats.deduped,
                stats.updated,
                stats.rejected,
                rejectionDetails
        );
    }
}
