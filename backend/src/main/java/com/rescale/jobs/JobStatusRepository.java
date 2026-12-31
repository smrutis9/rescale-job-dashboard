package com.rescale.jobs;

import java.util.List;
import org.springframework.data.repository.Repository;

public interface JobStatusRepository extends Repository<JobStatus, Long> {
    JobStatus save(JobStatus status);

    JobStatus findFirstByJobIdOrderByTimestampDescIdDesc(long jobId);

    List<JobStatus> findByJobIdOrderByTimestampDescIdDesc(long jobId, org.springframework.data.domain.Limit limit);
}
