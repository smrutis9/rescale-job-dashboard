package com.rescale.jobs;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class JobRepository {
    private final EntityManager entities;
    private final JdbcClient jdbc;

    public JobRepository(EntityManager entities, JdbcClient jdbc) {
        this.entities = entities;
        this.jdbc = jdbc;
    }

    public void insert(Job job) {
        entities.persist(job);
    }

    public Optional<Job> lock(long id) {
        return Optional.ofNullable(entities.find(Job.class, id, LockModeType.PESSIMISTIC_WRITE));
    }

    public void delete(Job job) {
        entities.remove(job);
    }

    private static final String CURRENT = """
            SELECT j.id, j.name, j.created_at, j.updated_at, latest.status_type
            FROM jobs j
            CROSS JOIN LATERAL (
                SELECT status_type FROM job_statuses WHERE job_id = j.id
                ORDER BY timestamp DESC, id DESC LIMIT 1
            ) latest
            """;

    private static JobView map(java.sql.ResultSet row, int index) throws java.sql.SQLException {
        return new JobView(row.getLong("id"), row.getString("name"),
                row.getTimestamp("created_at").toInstant(), row.getTimestamp("updated_at").toInstant(),
                StatusType.valueOf(row.getString("status_type")));
    }

    public Optional<JobView> find(long id) {
        return jdbc.sql(CURRENT + " WHERE j.id = ?").param(id).query(JobRepository::map).optional();
    }

    public List<JobView> list(Long after, boolean ascending, StatusType status, String search, int limit) {
        String sql = CURRENT + " WHERE true";
        var params = new java.util.HashMap<String, Object>();
        if (after != null) {
            sql += ascending ? " AND j.id > :after" : " AND j.id < :after";
            params.put("after", after);
        }
        if (status != null) {
            sql += " AND latest.status_type = :status";
            params.put("status", status.name());
        }
        if (!search.isEmpty()) {
            sql += " AND strpos(lower(j.name), lower(:search)) > 0";
            params.put("search", search);
        }
        sql += ascending ? " ORDER BY j.id ASC" : " ORDER BY j.id DESC";
        return jdbc.sql(sql + " LIMIT :limit").params(params).param("limit", limit)
                .query(JobRepository::map).list();
    }

    public record Summary(int hours, long total, long pending, long running, long completed,
                          long failed, long transitions, long failedTransitions) {}

    public Summary summary(int hours) {
        // One statement snapshot. PENDING occurs only at creation.
        return jdbc.sql("""
                WITH current_counts AS (
                    SELECT count(*) AS total,
                           count(*) FILTER (WHERE status_type = 'PENDING') AS pending,
                           count(*) FILTER (WHERE status_type = 'RUNNING') AS running,
                           count(*) FILTER (WHERE status_type = 'COMPLETED') AS completed,
                           count(*) FILTER (WHERE status_type = 'FAILED') AS failed
                    FROM (
                        SELECT DISTINCT ON (job_id) status_type
                        FROM job_statuses ORDER BY job_id, timestamp DESC, id DESC
                    ) latest
                ), changes AS (
                    SELECT count(*) AS transitions,
                           count(*) FILTER (WHERE status_type = 'FAILED') AS failed_transitions
                    FROM job_statuses
                    WHERE timestamp >= statement_timestamp() - :hours * interval '1 hour'
                      AND timestamp < statement_timestamp() AND status_type <> 'PENDING'
                )
                SELECT :hours AS hours, current_counts.*, changes.*
                FROM current_counts CROSS JOIN changes
                """).param("hours", hours).query(Summary.class).single();
    }
}
