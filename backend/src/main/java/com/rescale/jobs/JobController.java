package com.rescale.jobs;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/jobs")
public class JobController {
    private final JobService service;

    public JobController(JobService service) {
        this.service = service;
    }

    public record CreateJob(JsonNode name) {}
    public record ChangeStatus(String status) {}

    private static ResponseStatusException invalid(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static int bounded(int limit) {
        if (limit < 1 || limit > 100) throw invalid("limit must be between 1 and 100");
        return limit;
    }

    private static StatusType parseStatus(String value) {
        if (value == null) throw invalid("status is required");
        try {
            return StatusType.valueOf(value);
        } catch (IllegalArgumentException ex) {
            throw invalid("Expected PENDING, RUNNING, COMPLETED or FAILED");
        }
    }

    @GetMapping({"", "/"})
    public JobService.Page list(@RequestParam(required = false) String after,
            @RequestParam(defaultValue = "id") String sortBy,
            @RequestParam(required = false) Instant createdFrom,
            @RequestParam(required = false) Instant createdBefore,
            @RequestParam(defaultValue = "25") int limit,
            @RequestParam(defaultValue = "desc") String sort,
            @RequestParam(defaultValue = "") String search,
            @RequestParam(required = false) String status) {
        JobOrder order = switch (sortBy) {
            case "id" -> JobOrder.ID;
            case "name" -> JobOrder.NAME;
            case "createdAt" -> JobOrder.CREATED;
            case "status" -> JobOrder.STATUS;
            default -> throw invalid("Unknown sort field");
        };
        if (createdFrom != null && createdBefore != null && !createdFrom.isBefore(createdBefore)) {
            throw invalid("Creation date range is reversed or empty");
        }
        if (!sort.equals("asc") && !sort.equals("desc")) throw invalid("sort must be asc or desc");
        if (search.length() > 255 || search.contains("\0")) throw invalid("Invalid search");
        boolean ascending = sort.equals("asc");
        var query = new JobService.ListQuery(order, ascending, order.decode(after, ascending),
                status == null ? null : parseStatus(status), search, createdFrom, createdBefore);
        return service.list(query, bounded(limit));
    }

    @GetMapping({"/{id}", "/{id}/"})
    public JobView get(@PathVariable long id) {
        return service.get(id);
    }

    @GetMapping({"/{id}/history", "/{id}/history/"})
    public List<JobService.Event> history(@PathVariable long id, @RequestParam(defaultValue = "25") int limit) {
        return service.history(id, bounded(limit));
    }

    @PostMapping({"", "/"})
    public ResponseEntity<JobView> create(@RequestBody CreateJob request,
            @RequestHeader(value = "Idempotency-Key", required = false) UUID key) {
        JsonNode value = request.name();
        if (value == null || !value.isString()) throw invalid("name must be a string");
        String name = value.stringValue().strip();
        if (name.isBlank() || name.length() > 255 || name.contains("\0")) {
            throw invalid("Provide a nonblank name of at most 255 characters");
        }
        var result = service.create(name, key);
        JobView job = result.job();
        if (!result.created()) return ResponseEntity.ok(job);
        return ResponseEntity.created(URI.create("/api/jobs/" + job.id())).body(job);
    }

    @PatchMapping({"/{id}", "/{id}/"})
    public JobView update(@PathVariable long id, @RequestBody ChangeStatus request) {
        return service.update(id, parseStatus(request.status()));
    }

    @DeleteMapping({"/{id}", "/{id}/"})
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        service.delete(id);
    }

    @GetMapping({"/summary", "/summary/"})
    public JobRepository.Summary summary(@RequestParam(defaultValue = "24") int hours) {
        if (hours < 1 || hours > 168) throw invalid("hours must be between 1 and 168");
        return service.summary(hours);
    }
}
