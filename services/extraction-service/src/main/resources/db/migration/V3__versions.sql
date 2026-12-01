-- Optimistic locking: a change made from a stale view of a row is refused, not silently applied.
ALTER TABLE takeoff ADD COLUMN version bigint NOT NULL DEFAULT 0;
ALTER TABLE takeoff ADD COLUMN updated_at timestamptz;
ALTER TABLE takeoff_item ADD COLUMN version bigint NOT NULL DEFAULT 0;
