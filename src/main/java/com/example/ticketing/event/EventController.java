package com.example.ticketing.event;

import com.example.ticketing.common.security.CurrentUser;
import com.example.ticketing.common.security.OrganizerOrAdmin;
import com.example.ticketing.common.web.PageQuery;
import com.example.ticketing.common.web.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.time.Instant;
import java.util.UUID;
import org.springdoc.core.annotations.ParameterObject;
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
@Tag(name = "Events")
public class EventController {

    private final EventService eventService;

    public EventController(EventService eventService) {
        this.eventService = eventService;
    }

    @Operation(summary = "Creates a draft owned by the caller")
    @ApiResponse(responseCode = "201", description = "Created", useReturnTypeSchema = true)
    @PostMapping
    @OrganizerOrAdmin
    public ResponseEntity<EventResponse> create(@Valid @RequestBody CreateEventRequest request, CurrentUser user) {
        EventResponse event = eventService.create(request, user);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .build(event.id());
        return ResponseEntity.created(location).body(event);
    }

    @Operation(summary = "Returns an event; drafts only for their owner and admins")
    @GetMapping("/{id}")
    public EventResponse get(@PathVariable UUID id, CurrentUser user) {
        return eventService.get(id, user);
    }

    @Operation(
            summary = "Updates an event of the caller, or any event for admins",
            description = "`version` must be the one last read. The capacity cannot drop below the occupied seats.")
    @PutMapping("/{id}")
    @OrganizerOrAdmin
    public EventResponse update(
            @PathVariable UUID id, @Valid @RequestBody UpdateEventRequest request, CurrentUser user) {
        return eventService.update(id, request, user);
    }

    @Operation(summary = "Deletes a draft")
    @DeleteMapping("/{id}")
    @OrganizerOrAdmin
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id, CurrentUser user) {
        eventService.delete(id, user);
    }

    @Operation(summary = "Publishes a draft, so that seats can be reserved")
    @PostMapping("/{id}/publish")
    @OrganizerOrAdmin
    public EventResponse publish(@PathVariable UUID id, CurrentUser user) {
        return eventService.publish(id, user);
    }

    @Operation(summary = "Lists events including drafts; organizers only get their own")
    @GetMapping
    @OrganizerOrAdmin
    public PageResponse<EventResponse> list(
            @RequestParam(required = false) UUID ownerId,
            @ParameterObject @Valid PageQuery page,
            CurrentUser user) {
        return eventService.list(ownerId, page, user);
    }

    @Operation(
            summary = "Searches published events by start and by text in title or venue",
            description = "Open to everyone, also without a token.")
    @SecurityRequirements
    @GetMapping("/public")
    public PageResponse<PublicEventResponse> searchPublished(
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(required = false) @Size(max = 100) String q,
            @ParameterObject @Valid PageQuery page) {
        return eventService.searchPublished(from, to, q, page);
    }
}
