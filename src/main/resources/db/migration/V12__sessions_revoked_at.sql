-- When every session of a person was ended (a password reset): access tokens issued before this are refused at once,
-- not only at their 15-minute expiry.
ALTER TABLE app_user ADD COLUMN sessions_revoked_at timestamptz;
