-- Only the sample loader supplies this key. User job names may repeat.
ALTER TABLE jobs ADD COLUMN sample_key text;
CREATE UNIQUE INDEX jobs_sample_key_idx ON jobs (sample_key) WHERE sample_key IS NOT NULL;
