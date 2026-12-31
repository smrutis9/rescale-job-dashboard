CREATE TABLE jobs (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name varchar(255) NOT NULL CHECK (name ~ '[^[:space:]]'),
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL CHECK (updated_at >= created_at)
);

CREATE TABLE job_statuses (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    job_id bigint NOT NULL REFERENCES jobs(id) ON DELETE CASCADE,
    status_type varchar(16) NOT NULL
        CHECK (status_type IN ('PENDING', 'RUNNING', 'COMPLETED', 'FAILED')),
    timestamp timestamptz NOT NULL
);

CREATE INDEX job_statuses_latest_idx
    ON job_statuses (job_id, timestamp DESC, id DESC);
