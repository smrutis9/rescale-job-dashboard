package com.rescale.jobs;

import jakarta.persistence.EntityManager;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class JobPersistenceTest {
    @Autowired EntityManager entities;
    @Autowired JdbcTemplate jdbc;

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    @Test
    void preservesHistoryBreaksTimestampTiesAndCascadesDeletion() {
        Job job = new Job("<script>untrusted</script>", NOW);
        entities.persist(job);
        entities.persist(new JobStatus(job, StatusType.PENDING, NOW));
        entities.persist(new JobStatus(job, StatusType.RUNNING, NOW));
        entities.persist(new JobStatus(job, StatusType.FAILED, NOW.minusSeconds(1)));
        entities.flush();
        entities.clear();

        var history = entities.createQuery("""
                select s from JobStatus s where s.job.id = :id
                order by s.timestamp desc, s.id desc
                """, JobStatus.class)
                .setParameter("id", job.getId())
                .getResultList();
        assertEquals(3, history.size());
        assertEquals(StatusType.RUNNING, history.getFirst().getStatusType());
        Job loaded = history.getFirst().getJob();
        assertEquals(job.getName(), loaded.getName());
        assertEquals(NOW, loaded.getCreatedAt());
        assertEquals(NOW, loaded.getUpdatedAt());

        entities.remove(loaded);
        entities.flush();
        assertEquals(0, jdbc.queryForObject(
                "select count(*) from job_statuses where job_id = ?", Integer.class, job.getId()));
    }

    @Test
    void rejectsBlankName() {
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "insert into jobs(name, created_at, updated_at) values (?, now(), now())", " \t"));
    }

    @Test
    void rejectsUnknownStatus() {
        Job job = new Job("Simulation", NOW);
        entities.persist(job);
        entities.flush();
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "insert into job_statuses(job_id, status_type, timestamp) values (?, 'UNKNOWN', now())",
                job.getId()));
    }
}
