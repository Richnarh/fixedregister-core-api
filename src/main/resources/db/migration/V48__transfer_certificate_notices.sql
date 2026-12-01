-- Phase 4 Part A: the transfer certificate's public check, and the warning before a transfer expires. Anyone who scans the certificate's QR code sees, without
-- signing in, only the transfer number, the date it completed, the two organisations' names and the number of assets
-- that changed hands. The page has no organisation bound, and row-level security hides every transfer from it: this
-- function, owned by the migration role, answers those fields for a completed transfer's random public code and
-- nothing else. As in V34 and V46, the owner reads through a read-only policy of its own (only where the app has a
-- role of its own); asset_app can only call the function.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') AND current_user <> 'asset_app' THEN
        EXECUTE format('CREATE POLICY verify_scan ON org_transfer_item FOR SELECT TO %I USING (true)', current_user);
    END IF;
END
$$;

CREATE FUNCTION org_transfer_verify(code text)
    RETURNS TABLE (number text, completed_at timestamptz, sender_name text, receiver_name text, items bigint)
    LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public, pg_temp AS
$$
SELECT t.number, t.completed_at, t.sender_org_name, t.receiver_org_name,
       (SELECT count(*) FROM org_transfer_item i WHERE i.transfer_id = t.id AND i.deleted_at IS NULL AND i.status = 'RECEIVED')
FROM org_transfer t
WHERE t.public_code = code AND t.status = 'COMPLETED' AND t.deleted_at IS NULL
$$;
REVOKE ALL ON FUNCTION org_transfer_verify(text) FROM PUBLIC;
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') THEN
        GRANT EXECUTE ON FUNCTION org_transfer_verify(text) TO asset_app;
    END IF;
END
$$;

-- ---- the expiry warning: the receiver's accepters hear two days before a transfer waiting for them expires, once
ALTER TABLE org_transfer ADD COLUMN expiry_warned_at timestamptz;

-- which transfers waiting for their receiver expire within the window and were not warned of (ids and the receiving
-- organisation only); the job binds the receiver and reads the transfer under row-level security
CREATE FUNCTION org_transfers_expiring(due_at timestamptz, within interval)
    RETURNS TABLE (transfer_id uuid, receiver_org_id uuid)
    LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public, pg_temp AS
$$
SELECT t.id, t.receiver_org_id FROM org_transfer t
WHERE t.status = 'PENDING_RECEIVER' AND t.deleted_at IS NULL
  -- once per sending: a transfer sent again after changes is warned of again
  AND (t.expiry_warned_at IS NULL OR t.expiry_warned_at < t.sent_at)
  AND t.expires_at > due_at AND t.expires_at <= due_at + within
ORDER BY t.expires_at
LIMIT 500
$$;
REVOKE ALL ON FUNCTION org_transfers_expiring(timestamptz, interval) FROM PUBLIC;
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') THEN
        GRANT EXECUTE ON FUNCTION org_transfers_expiring(timestamptz, interval) TO asset_app;
    END IF;
END
$$;
