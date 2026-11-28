-- Tenant isolation in the database itself. Every transaction first records the active organisation and user
-- (app.current_org, app.current_user; see TenantSession). The policies return and accept only that organisation's
-- rows, so a filter missed in Java still cannot leak data.

-- NULL when unset or empty, so a policy then matches nothing. NULLIF matters: once a setting has been used on a
-- pooled connection it reads as '' rather than NULL, and ''::uuid would fail.
CREATE FUNCTION app_current_org() RETURNS uuid LANGUAGE sql STABLE AS
$$ SELECT NULLIF(current_setting('app.current_org', true), '')::uuid $$;

CREATE FUNCTION app_current_user() RETURNS uuid LANGUAGE sql STABLE AS
$$ SELECT NULLIF(current_setting('app.current_user', true), '')::uuid $$;

-- Tenant tables keyed by organisation_id. FORCE applies the policies to the table owner too.
DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['branch', 'membership', 'membership_branch', 'invitation', 'verification_document',
                             'support_grant', 'audit_log', 'idempotency_key', 'org_counter']
    LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format('CREATE POLICY tenant_isolation ON %I USING (organisation_id = app_current_org()) '
                       'WITH CHECK (organisation_id = app_current_org())', t);
    END LOOP;
END
$$;

-- membership: a user may also list their own memberships in other organisations (the organisation switcher,
-- and choosing the organisation at sign-in).
CREATE POLICY own_memberships ON membership FOR SELECT
    USING (organisation_id = app_current_org() OR user_id = app_current_user());

-- organisation: the active organisation, plus the organisations the user belongs to (read only, for the switcher).
ALTER TABLE organisation ENABLE ROW LEVEL SECURITY;
ALTER TABLE organisation FORCE ROW LEVEL SECURITY;
CREATE POLICY org_access ON organisation
    USING (id = app_current_org())
    WITH CHECK (id = app_current_org());
CREATE POLICY org_switcher ON organisation FOR SELECT
    USING (id IN (SELECT organisation_id FROM membership WHERE user_id = app_current_user()));
