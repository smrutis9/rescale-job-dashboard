-- One key per logical creation. Unkeyed requests may still share a name.
ALTER TABLE jobs ADD COLUMN creation_key uuid UNIQUE;
