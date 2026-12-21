package dev.meterforge.event;

import dev.meterforge.event.EventDtos.BatchRequest;
import dev.meterforge.event.EventDtos.BatchResponse;
import dev.meterforge.event.EventDtos.EventRequest;
import dev.meterforge.event.EventDtos.EventResponse;
import dev.meterforge.event.EventDtos.Status;
import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/events")
public class EventController {

    private final EventService service;

    public EventController(EventService service) {
        this.service = service;
    }

    /** 201 when stored by this request, 200 when the event already existed (safe to retry). */
    @PostMapping
    public ResponseEntity<EventResponse> ingest(@Valid @RequestBody EventRequest request) {
        EventResponse response = service.ingest(request);
        HttpStatus status = response.status() == Status.ACCEPTED ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(response);
    }

    /** Always 200 with a per-event result, in input order. */
    @PostMapping("/batch")
    public BatchResponse ingestBatch(@Valid @RequestBody BatchRequest request) {
        return service.ingestBatch(request);
    }
}
