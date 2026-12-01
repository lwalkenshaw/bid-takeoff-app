-- When reading last started. A document still INGESTING long after this was orphaned by a
-- restart, and is picked up again.
ALTER TABLE document ADD COLUMN started_at timestamptz;
