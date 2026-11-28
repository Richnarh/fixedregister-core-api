-- Reference data: the 16 regions of Ghana, the 7 system roles and the Phase 1 permissions.

INSERT INTO region (id, code, name) VALUES
    (gen_random_uuid(), 'AH', 'Ahafo'),
    (gen_random_uuid(), 'AS', 'Ashanti'),
    (gen_random_uuid(), 'BO', 'Bono'),
    (gen_random_uuid(), 'BE', 'Bono East'),
    (gen_random_uuid(), 'CP', 'Central'),
    (gen_random_uuid(), 'EP', 'Eastern'),
    (gen_random_uuid(), 'GA', 'Greater Accra'),
    (gen_random_uuid(), 'NE', 'North East'),
    (gen_random_uuid(), 'NP', 'Northern'),
    (gen_random_uuid(), 'OT', 'Oti'),
    (gen_random_uuid(), 'SV', 'Savannah'),
    (gen_random_uuid(), 'UE', 'Upper East'),
    (gen_random_uuid(), 'UW', 'Upper West'),
    (gen_random_uuid(), 'TV', 'Volta'),
    (gen_random_uuid(), 'WP', 'Western'),
    (gen_random_uuid(), 'WN', 'Western North');

INSERT INTO role (id, code, name, is_system) VALUES
    (gen_random_uuid(), 'OWNER', 'Owner', true),
    (gen_random_uuid(), 'ADMIN', 'Admin', true),
    (gen_random_uuid(), 'ASSET_MANAGER', 'Asset Manager', true),
    (gen_random_uuid(), 'FINANCE', 'Finance', true),
    (gen_random_uuid(), 'AUDITOR', 'Auditor', true),
    (gen_random_uuid(), 'FIELD_OFFICER', 'Field Officer', true),
    (gen_random_uuid(), 'VIEWER', 'Viewer', true);

INSERT INTO permission (id, code, description) VALUES
    (gen_random_uuid(), 'ORG_VIEW', 'View the organisation'),
    (gen_random_uuid(), 'ORG_MANAGE', 'Edit organisation details, logo and settings'),
    (gen_random_uuid(), 'SECURITY_POLICY_MANAGE', 'Set the two-factor authentication policy'),
    (gen_random_uuid(), 'BRANCH_VIEW', 'View branches'),
    (gen_random_uuid(), 'BRANCH_MANAGE', 'Create, edit, move and close branches'),
    (gen_random_uuid(), 'USER_INVITE', 'Invite users'),
    (gen_random_uuid(), 'USER_MANAGE', 'Change roles, branch scope and status of members'),
    (gen_random_uuid(), 'AUDIT_VIEW', 'Search the audit log'),
    (gen_random_uuid(), 'SUPPORT_ACCESS_GRANT', 'Grant time-limited support access'),
    (gen_random_uuid(), 'OWNERSHIP_TRANSFER', 'Hand ownership to another member');

INSERT INTO role_permission (id, role_code, permission_code)
SELECT gen_random_uuid(), r.role_code, r.permission_code
FROM (VALUES
    ('OWNER', 'ORG_VIEW'), ('OWNER', 'ORG_MANAGE'), ('OWNER', 'SECURITY_POLICY_MANAGE'), ('OWNER', 'BRANCH_VIEW'),
    ('OWNER', 'BRANCH_MANAGE'), ('OWNER', 'USER_INVITE'), ('OWNER', 'USER_MANAGE'), ('OWNER', 'AUDIT_VIEW'),
    ('OWNER', 'SUPPORT_ACCESS_GRANT'), ('OWNER', 'OWNERSHIP_TRANSFER'),

    ('ADMIN', 'ORG_VIEW'), ('ADMIN', 'ORG_MANAGE'), ('ADMIN', 'BRANCH_VIEW'), ('ADMIN', 'BRANCH_MANAGE'),
    ('ADMIN', 'USER_INVITE'), ('ADMIN', 'USER_MANAGE'), ('ADMIN', 'AUDIT_VIEW'), ('ADMIN', 'SUPPORT_ACCESS_GRANT'),

    ('ASSET_MANAGER', 'ORG_VIEW'), ('ASSET_MANAGER', 'BRANCH_VIEW'),

    ('FINANCE', 'ORG_VIEW'), ('FINANCE', 'BRANCH_VIEW'), ('FINANCE', 'AUDIT_VIEW'),

    ('AUDITOR', 'ORG_VIEW'), ('AUDITOR', 'BRANCH_VIEW'), ('AUDITOR', 'AUDIT_VIEW'),

    ('FIELD_OFFICER', 'ORG_VIEW'), ('FIELD_OFFICER', 'BRANCH_VIEW'),

    ('VIEWER', 'ORG_VIEW'), ('VIEWER', 'BRANCH_VIEW')
) AS r (role_code, permission_code);
