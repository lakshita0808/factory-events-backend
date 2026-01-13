package com.example.factory.model;


import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.OffsetDateTime;


@JsonInclude(JsonInclude.Include.NON_NULL)
public class Event {
public String eventId;
public OffsetDateTime eventTime;
public OffsetDateTime receivedTime; // optional in incoming payload
public String machineId;
public long durationMs;
public int defectCount;
public String factoryId; // optional
public String lineId; // optional


// default constructor, getters/setters omitted for brevity -- use public fields for simplicity
}