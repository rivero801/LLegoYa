-- Add version column for optimistic locking
ALTER TABLE pending_operaciones ADD COLUMN version BIGINT;