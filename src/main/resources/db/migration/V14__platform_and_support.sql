-- Platform admin console and support access (Phase 2 carry-over items 7 and 8).

-- Platform staff sign in with a password and a mandatory authenticator app.
ALTER TABLE platform_admin
    ADD COLUMN full_name text,
    ADD COLUMN mfa_last_step bigint,
    ADD COLUMN failed_logins integer NOT NULL DEFAULT 0,
    ADD COLUMN locked_until timestamptz,
    ADD COLUMN last_login_at timestamptz;

-- The platform's own audit log: what platform staff did (sign-in, verification decisions, suspensions, support
-- sessions). Separate from the organisations' logs; only the platform role reads and writes it.
CREATE TABLE platform_audit_log (
    id              uuid PRIMARY KEY,
    occurred_at     timestamptz NOT NULL DEFAULT now(),
    admin_id        uuid REFERENCES platform_admin (id),
    action          text NOT NULL,
    organisation_id uuid REFERENCES organisation (id),
    details         jsonb,
    ip              text,
    user_agent      text,
    request_id      text
);
CREATE INDEX ix_platform_audit_time ON platform_audit_log (occurred_at DESC);

-- The platform's organisation list shows member counts but must not read memberships: a trigger keeps the count on
-- the organisation, inside each tenant's own transaction (row-level security already allows that row).
ALTER TABLE organisation ADD COLUMN member_count integer NOT NULL DEFAULT 0;

-- Incremental, so two members joining at once both count (a recount from each statement's snapshot could lose one).
CREATE FUNCTION app_refresh_member_count() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    delta integer := 0;
BEGIN
    IF TG_OP IN ('INSERT', 'UPDATE') AND NEW.status = 'ACTIVE' THEN delta := delta + 1; END IF;
    IF TG_OP IN ('UPDATE', 'DELETE') AND OLD.status = 'ACTIVE' THEN delta := delta - 1; END IF;
    IF delta <> 0 THEN
        UPDATE organisation SET member_count = member_count + delta
        WHERE id = COALESCE(NEW.organisation_id, OLD.organisation_id);
    END IF;
    RETURN NULL;
END
$$;

CREATE TRIGGER trg_membership_count AFTER INSERT OR UPDATE OF status OR DELETE ON membership
    FOR EACH ROW EXECUTE FUNCTION app_refresh_member_count();

UPDATE organisation o SET member_count = (SELECT count(*) FROM membership m WHERE m.organisation_id = o.id AND m.status = 'ACTIVE');

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_app') THEN
        -- the app writes support-session entries to the organisation's own audit_log, never the platform's
        REVOKE ALL ON platform_audit_log FROM asset_app;
        -- support sessions end at once when their platform admin is disabled: the app may read that, nothing more
        GRANT SELECT (id, status) ON platform_admin TO asset_app;
        -- the organisation switcher's policies are for the app only, so the platform role needs no membership rights
        DROP POLICY org_switcher ON organisation;
        CREATE POLICY org_switcher ON organisation FOR SELECT TO asset_app
            USING (id IN (SELECT organisation_id FROM membership WHERE user_id = app_current_user()));
        DROP POLICY own_memberships ON membership;
        CREATE POLICY own_memberships ON membership FOR SELECT TO asset_app
            USING (organisation_id = app_current_org() OR user_id = app_current_user());
    END IF;
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'asset_platform') THEN
        REVOKE ALL ON membership FROM asset_platform;
        GRANT SELECT, INSERT ON platform_audit_log TO asset_platform;
        GRANT SELECT (member_count, created_at) ON organisation TO asset_platform;
        -- support grants: the platform sees which grants exist, never the organisation's data
        GRANT SELECT (id, organisation_id, platform_admin_id, reason, access, starts_at, expires_at, revoked_at)
            ON support_grant TO asset_platform;
        EXECUTE 'CREATE POLICY platform_support_grants ON support_grant FOR SELECT TO asset_platform USING (true)';
    END IF;
END
$$;
