-- Counts the writes to a job. Phones send what was done without a network at any
-- moment, and a dispatcher or the scheduler may be saving the same job then.

ALTER TABLE job ADD COLUMN version BIGINT DEFAULT 0 NOT NULL;
