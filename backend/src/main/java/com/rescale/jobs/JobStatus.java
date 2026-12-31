package com.rescale.jobs;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "job_statuses")
public class JobStatus {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "job_id", nullable = false)
    private Job job;

    @Enumerated(EnumType.STRING)
    @Column(name = "status_type", nullable = false, length = 16)
    private StatusType statusType;

    @Column(nullable = false)
    private Instant timestamp;

    protected JobStatus() {}

    public JobStatus(Job job, StatusType statusType, Instant timestamp) {
        this.job = job;
        this.statusType = statusType;
        this.timestamp = timestamp;
    }

    public Long getId() { return id; }
    public Job getJob() { return job; }
    public StatusType getStatusType() { return statusType; }
    public Instant getTimestamp() { return timestamp; }
}
