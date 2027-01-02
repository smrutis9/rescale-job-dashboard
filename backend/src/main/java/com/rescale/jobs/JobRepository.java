package com.rescale.jobs;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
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

    // The unique constraint decides which concurrent request creates the job.
    public Optional<Job> insert(String name, Instant now, UUID key) {
        var time = now.atOffset(ZoneOffset.UTC);
        return jdbc.sql("""
                INSERT INTO jobs (name, created_at, updated_at, creation_key)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (creation_key) DO NOTHING
                RETURNING id
                """).params(name, time, time, key).query(Long.class).optional()
                .map(id -> entities.getReference(Job.class, id));
    }

    public Optional<Job> lock(long id) {
        return Optional.ofNullable(entities.find(Job.class, id, LockModeType.PESSIMISTIC_WRITE));
    }

    public void delete(Job job) {
        entities.remove(job);
    }

    // Select the latest event before filtering by status. Larger IDs break timestamp ties.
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

    public Optional<JobView> findByKey(UUID key) {
        return jdbc.sql(CURRENT + " WHERE j.creation_key = ?").param(key).query(JobRepository::map).optional();
    }

    public List<JobView> list(JobService.ListQuery query, int limit) {
        String sql = CURRENT + " WHERE true";
        var params = new HashMap<String, Object>();
        JobOrder order = query.order();
        String direction = query.ascending() ? " ASC" : " DESC";
        // Use the same columns for the cursor and ORDER BY so ties cannot skip a row.
        if (query.after() != null) {
            String comparison = query.ascending() ? " > " : " < ";
            params.put("after", query.after().id());
            if (order == JobOrder.ID) {
                sql += " AND j.id" + comparison + ":after";
            } else {
                String key = order == JobOrder.NAME ? "lower(:key)" : ":key";
                sql += " AND (" + order.column + ", j.id)" + comparison + "(" + key + ", :after)";
                params.put("key", query.after().value());
            }
        }
        if (query.createdFrom() != null) {
            sql += " AND j.created_at >= :fromDate";
            params.put("fromDate", query.createdFrom().atOffset(ZoneOffset.UTC));
        }
        if (query.createdBefore() != null) {
            sql += " AND j.created_at < :beforeDate";
            params.put("beforeDate", query.createdBefore().atOffset(ZoneOffset.UTC));
        }
        if (query.status() != null) {
            sql += " AND latest.status_type = :status";
            params.put("status", query.status().name());
        }
        if (!query.search().isEmpty()) {
            sql += " AND strpos(lower(j.name), lower(:search)) > 0";
            params.put("search", query.search());
        }
        sql += " ORDER BY " + order.column + direction;
        if (order != JobOrder.ID) sql += ", j.id" + direction;
        return jdbc.sql(sql + " LIMIT :limit").params(params).param("limit", limit)
                .query(JobRepository::map).list();
    }

    public record Summary(int hours, OffsetDateTime windowStart, OffsetDateTime windowEnd,
                          long total, long pending, long running, long completed,
                          long failed, long transitions, long failedTransitions) {}

    public Summary summary(int hours) {
        // One statement snapshot. PENDING occurs only at creation.
        return jdbc.sql("""
                WITH bounds AS (
                    SELECT statement_timestamp() - :hours * interval '1 hour' AS window_start,
                           statement_timestamp() AS window_end
                ), current_counts AS (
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
                    FROM job_statuses CROSS JOIN bounds
                    WHERE timestamp >= window_start AND timestamp < window_end
                      AND status_type <> 'PENDING'
                )
                SELECT :hours AS hours, bounds.*, current_counts.*, changes.*
                FROM bounds CROSS JOIN current_counts CROSS JOIN changes
                """).param("hours", hours).query(Summary.class).single();
    }
}
