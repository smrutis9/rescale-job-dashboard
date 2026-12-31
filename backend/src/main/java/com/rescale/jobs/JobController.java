package com.rescale.jobs;

import java.net.URI;
import java.util.List;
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
    public JobService.Page list(@RequestParam(required = false) Long after,
            @RequestParam(defaultValue = "25") int limit,
            @RequestParam(defaultValue = "desc") String sort,
            @RequestParam(defaultValue = "") String search,
            @RequestParam(required = false) String status) {
        if (after != null && after <= 0) throw invalid("after must be positive");
        if (!sort.equals("asc") && !sort.equals("desc")) throw invalid("sort must be asc or desc");
        if (search.length() > 255 || search.contains("\0")) throw invalid("Invalid search");
        return service.list(after, sort.equals("asc"), status == null ? null : parseStatus(status),
                search, bounded(limit));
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
    public ResponseEntity<JobView> create(@RequestBody CreateJob request) {
        JsonNode value = request.name();
        if (value == null || !value.isString()) throw invalid("name must be a string");
        String name = value.stringValue().strip();
        if (name.isBlank() || name.length() > 255 || name.contains("\0")) {
            throw invalid("Provide a nonblank name of at most 255 characters");
        }
        JobView job = service.create(name);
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
