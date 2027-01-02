package com.rescale.jobs;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional(readOnly = true)
public class JobService {
    private final JobRepository jobs;
    private final JobStatusRepository statuses;

    public JobService(JobRepository jobs, JobStatusRepository statuses) {
        this.jobs = jobs;
        this.statuses = statuses;
    }

    public record Page(List<JobView> items, Object nextCursor) {}
    public record Event(long id, StatusType status, Instant timestamp) {}

    public record ListQuery(JobOrder order, boolean ascending, JobOrder.Cursor after, StatusType status,
                            String search, Instant createdFrom, Instant createdBefore) {}

    public Page list(ListQuery query, int limit) {
        var rows = jobs.list(query, limit + 1);
        if (rows.size() <= limit) return new Page(rows, null);
        var cursor = query.order().encode(rows.get(limit - 1), query.ascending());
        return new Page(rows.subList(0, limit), cursor);
    }

    private static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Job not found");
    }

    public JobView get(long id) {
        return jobs.find(id).orElseThrow(JobService::missing);
    }

    public List<Event> history(long id, int limit) {
        var rows = statuses.findByJobIdOrderByTimestampDescIdDesc(id, Limit.of(limit));
        if (rows.isEmpty()) throw missing();
        return rows.stream().map(s -> new Event(s.getId(), s.getStatusType(), s.getTimestamp())).toList();
    }

    @Transactional
    public JobView create(String name) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        Job job = new Job(name, now);
        jobs.insert(job);
        statuses.save(new JobStatus(job, StatusType.PENDING, now));
        return JobView.of(job, StatusType.PENDING);
    }

    @Transactional
    public JobView update(long id, StatusType next) {
        Job job = jobs.lock(id).orElseThrow(JobService::missing);
        JobStatus latest = statuses.findFirstByJobIdOrderByTimestampDescIdDesc(id);
        if (!latest.getStatusType().canTransitionTo(next)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cannot change " + latest.getStatusType() + " to " + next);
        }
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        if (!now.isAfter(job.getUpdatedAt())) now = job.getUpdatedAt().plus(1, ChronoUnit.MICROS);
        job.markUpdated(now);
        statuses.save(new JobStatus(job, next, now));
        return JobView.of(job, next);
    }

    @Transactional
    public void delete(long id) {
        jobs.delete(jobs.lock(id).orElseThrow(JobService::missing));
    }

    public JobRepository.Summary summary(int hours) {
        return jobs.summary(hours);
    }
}
