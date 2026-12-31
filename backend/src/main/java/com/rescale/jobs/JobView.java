package com.rescale.jobs;

import java.time.Instant;

public record JobView(long id, String name, Instant createdAt, Instant updatedAt, StatusType status) {
    static JobView of(Job job, StatusType status) {
        return new JobView(job.getId(), job.getName(), job.getCreatedAt(), job.getUpdatedAt(), status);
    }
}
