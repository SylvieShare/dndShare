ALTER TABLE dndshare.users_session ADD COLUMN last_seen_at timestamptz;
ALTER TABLE dndshare.users_session ALTER COLUMN last_seen_at SET DEFAULT now();
