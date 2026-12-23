package com.example.ticketing.event;

import com.example.ticketing.common.security.CurrentUser;
import com.example.ticketing.common.security.OrganizerOrAdmin;
import com.example.ticketing.common.web.PageQuery;
import com.example.ticketing.common.web.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@RestController
@RequestMapping("/api/events")
public class EventController {

    private final EventService eventService;

    public EventController(EventService eventService) {
        this.eventService = eventService;
    }

    @PostMapping
    @OrganizerOrAdmin
    public ResponseEntity<EventResponse> create(@Valid @RequestBody CreateEventRequest request, CurrentUser user) {
        EventResponse event = eventService.create(request, user);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .build(event.id());
        return ResponseEntity.created(location).body(event);
    }

    @GetMapping("/{id}")
    public EventResponse get(@PathVariable UUID id, CurrentUser user) {
        return eventService.get(id, user);
    }

    @PutMapping("/{id}")
    @OrganizerOrAdmin
    public EventResponse update(
            @PathVariable UUID id, @Valid @RequestBody UpdateEventRequest request, CurrentUser user) {
        return eventService.update(id, request, user);
    }

    @DeleteMapping("/{id}")
    @OrganizerOrAdmin
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id, CurrentUser user) {
        eventService.delete(id, user);
    }

    @PostMapping("/{id}/publish")
    @OrganizerOrAdmin
    public EventResponse publish(@PathVariable UUID id, CurrentUser user) {
        return eventService.publish(id, user);
    }

    @GetMapping
    @OrganizerOrAdmin
    public PageResponse<EventResponse> list(
            @RequestParam(required = false) UUID ownerId, @Valid PageQuery page, CurrentUser user) {
        return eventService.list(ownerId, page, user);
    }

    /** Open to everyone, also without a token. */
    @GetMapping("/public")
    public PageResponse<PublicEventResponse> searchPublished(
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(required = false) @Size(max = 100) String q,
            @Valid PageQuery page) {
        return eventService.searchPublished(from, to, q, page);
    }
}
