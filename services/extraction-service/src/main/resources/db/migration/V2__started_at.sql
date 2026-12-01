-- When extraction last started. A takeoff still EXTRACTING long after this was orphaned by a
-- restart, and is extracted again.
ALTER TABLE takeoff ADD COLUMN started_at timestamptz;
