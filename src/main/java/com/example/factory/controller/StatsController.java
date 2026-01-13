package com.example.factory.controller;

import com.example.factory.service.EventService;
import com.example.factory.dto.StatsResponse;
import com.example.factory.dto.TopDefectLinesResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;

@RestController
@RequestMapping("/stats")
public class StatsController {
    @Autowired
    private EventService eventService;

    /**
     * Query stats endpoint: GET /stats?machineId=M-001&start=...&end=...
     */
    @GetMapping
    public StatsResponse getStats(
            @RequestParam String machineId,
            @RequestParam String start,
            @RequestParam String end) {
        Instant startInstant = Instant.parse(start);
        Instant endInstant = Instant.parse(end);
        return eventService.getStats(machineId, startInstant, endInstant);
    }

    /**
     * Top defect lines endpoint: GET /stats/top-defect-lines?factoryId=F01&from=...&to=...&limit=10
     */
    @GetMapping("/top-defect-lines")
    public TopDefectLinesResponse getTopDefectLines(
            @RequestParam String factoryId,
            @RequestParam String from,
            @RequestParam String to,
            @RequestParam(defaultValue = "10") int limit) {
        Instant fromInstant = Instant.parse(from);
        Instant toInstant = Instant.parse(to);
        return eventService.getTopDefectLines(factoryId, fromInstant, toInstant, limit);
    }
}
