package com.pointregister.access.application;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The support sessions' fixed permission sets (no database: they are not roles in role_permission). */
class PermissionCatalogTest {
    private final PermissionCatalog catalog = new PermissionCatalog(null, new org.springframework.transaction.support.AbstractPlatformTransactionManager() {
        @Override
        protected Object doGetTransaction() {
            throw new UnsupportedOperationException();
        }

        @Override
        protected void doBegin(Object transaction, org.springframework.transaction.TransactionDefinition definition) {
            throw new UnsupportedOperationException();
        }

        @Override
        protected void doCommit(org.springframework.transaction.support.DefaultTransactionStatus status) {
            throw new UnsupportedOperationException();
        }

        @Override
        protected void doRollback(org.springframework.transaction.support.DefaultTransactionStatus status) {
            throw new UnsupportedOperationException();
        }
    });

    @Test
    void supportSessionsSeeAssetsButNeverManageSectorsCategoriesOrAssets() {
        for (String session : new String[]{"SUPPORT_READ", "SUPPORT_WRITE"}) {
            assertThat(catalog.has(session, "ASSET_VIEW")).as(session).isTrue();
            assertThat(catalog.permissionsOf(session)).as(session).doesNotContain("SECTOR_MANAGE", "CATEGORY_MANAGE",
                    "ASSET_CREATE", "ASSET_EDIT", "ASSET_IMPORT", "LABEL_PRINT", "SECURITY_POLICY_MANAGE", "OWNERSHIP_TRANSFER",
                    "SUPPORT_ACCESS_GRANT", "USER_INVITE");
        }
        assertThat(catalog.permissionsOf("SUPPORT_READ")).doesNotContain("ORG_MANAGE", "BRANCH_MANAGE");
    }
}
