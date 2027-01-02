CREATE INDEX jobs_name_id_idx ON jobs (lower(name), id);
CREATE INDEX jobs_created_id_idx ON jobs (created_at, id);
