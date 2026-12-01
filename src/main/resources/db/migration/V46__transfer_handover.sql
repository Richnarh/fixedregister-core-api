-- Phase 4 Part A: the hand-over of a transfer between organisations runs through a Phase 3 movement of its own type,
-- ORG_TRANSFER: the sender's movement, from its branch to the receiving organisation (no branch, location or third
-- party of the sender's). It is opened and dispatched by the transfer's dispatch scan and settled by the receiver's
-- scan in (received, short or refused); its other steps are not taken on the movement itself. It names its transfer
-- and keeps the receiver's name for the sender's lists, documents and inventory ("In transit to ...").

ALTER TABLE movement ADD COLUMN org_transfer_id uuid REFERENCES org_transfer (id);
ALTER TABLE movement ADD COLUMN to_organisation_name text
    CHECK (to_organisation_name IS NULL OR length(to_organisation_name) <= 300);

ALTER TABLE movement DROP CONSTRAINT movement_type_check;
ALTER TABLE movement ADD CONSTRAINT movement_type_check
    CHECK (type IN ('WITHIN_BRANCH', 'BRANCH_TO_BRANCH', 'THIRD_PARTY', 'DISPOSAL', 'ORG_TRANSFER'));

ALTER TABLE movement DROP CONSTRAINT ck_movement_route;
ALTER TABLE movement ADD CONSTRAINT ck_movement_route CHECK (
    (type = 'WITHIN_BRANCH' AND to_branch_id = from_branch_id AND to_location_id IS NOT NULL AND third_party_id IS NULL)
    OR (type = 'BRANCH_TO_BRANCH' AND to_branch_id IS NOT NULL AND to_branch_id <> from_branch_id AND third_party_id IS NULL)
    OR (type = 'THIRD_PARTY' AND to_branch_id IS NULL AND to_location_id IS NULL AND third_party_id IS NOT NULL)
    OR (type = 'DISPOSAL' AND to_branch_id IS NULL AND to_location_id IS NULL)
    OR (type = 'ORG_TRANSFER' AND to_branch_id IS NULL AND to_location_id IS NULL AND third_party_id IS NULL
        AND org_transfer_id IS NOT NULL AND to_organisation_name IS NOT NULL));

-- one hand-over movement per transfer
CREATE UNIQUE INDEX uq_movement_org_transfer ON movement (org_transfer_id) WHERE org_transfer_id IS NOT NULL;

-- ---- the copy job of a completed transfer's shared files
--
-- The job runs with no signed-in organisation, and row-level security hides every transfer from it. This function,
-- owned by the migration role, tells it only which completed transfers have files due for a copy, with the two
-- organisations; the job then binds each side in turn and works under row-level security like any request. As in
-- V34, the owner gets a read-only policy of its own (only where the app has a role of its own); asset_app can only
-- call the function.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') AND current_user <> 'asset_app' THEN
        EXECUTE format('CREATE POLICY copy_scan ON org_transfer FOR SELECT TO %I USING (true)', current_user);
        EXECUTE format('CREATE POLICY copy_scan ON org_transfer_file FOR SELECT TO %I USING (true)', current_user);
    END IF;
END
$$;

CREATE FUNCTION org_transfer_files_due(due_at timestamptz, max_rows integer)
    RETURNS TABLE (transfer_id uuid, sender_org_id uuid, receiver_org_id uuid)
    LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public, pg_temp AS
$$
SELECT t.id, t.sender_org_id, t.receiver_org_id FROM org_transfer t
WHERE t.status = 'COMPLETED' AND t.deleted_at IS NULL
  AND EXISTS (SELECT 1 FROM org_transfer_file f WHERE f.transfer_id = t.id AND f.deleted_at IS NULL
              AND f.copy_status = 'PENDING' AND f.next_attempt_at <= due_at)
ORDER BY t.completed_at
LIMIT LEAST(GREATEST(max_rows, 1), 200)
$$;
REVOKE ALL ON FUNCTION org_transfer_files_due(timestamptz, integer) FROM PUBLIC;
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') THEN
        GRANT EXECUTE ON FUNCTION org_transfer_files_due(timestamptz, integer) TO asset_app;
    END IF;
END
$$;
