package com.pointregister.access.application;

import com.pointregister.factory.CrudService;
import com.pointregister.reference.domain.RolePermission;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;

/**
 * The permissions of each role (role_permission, seeded by V8). System roles do not change at runtime, so the
 * table is read once and kept in memory.
 */
@Component
public class PermissionCatalog {
    private final CrudService cs;
    private final TransactionTemplate readOnly;
    private volatile Map<String, Set<String>> byRole;

    public PermissionCatalog(CrudService cs, PlatformTransactionManager tm) {
        this.cs = cs;
        this.readOnly = new TransactionTemplate(tm);
        this.readOnly.setReadOnly(true);
    }

    /**
     * The permissions of a support session (not a role anyone can hold): read access, and for a read-and-write grant
     * the day-to-day management of the organisation. Never security, ownership, support grants or invitations.
     */
    static final Set<String> SUPPORT_READ = Set.of("ORG_VIEW", "BRANCH_VIEW", "USER_MANAGE", "AUDIT_VIEW", "ASSET_VIEW");
    static final Set<String> SUPPORT_WRITE = Set.of("ORG_VIEW", "ORG_MANAGE", "BRANCH_VIEW", "BRANCH_MANAGE", "USER_MANAGE", "AUDIT_VIEW",
            "ASSET_VIEW");

    public Set<String> permissionsOf(String roleCode) {
        if ("SUPPORT_READ".equals(roleCode)) return SUPPORT_READ;
        if ("SUPPORT_WRITE".equals(roleCode)) return SUPPORT_WRITE;
        return roleCode == null ? Set.of() : load().getOrDefault(roleCode, Set.of());
    }

    public boolean has(String roleCode, String permission) {
        return permissionsOf(roleCode).contains(permission);
    }

    public Map<String, Set<String>> all() {
        return load();
    }

    private Map<String, Set<String>> load() {
        Map<String, Set<String>> map = byRole;
        if (map == null) {
            synchronized (this) {
                if (byRole == null) {
                    byRole = readOnly.execute(status -> {
                        Map<String, Set<String>> m = new HashMap<>();
                        for (RolePermission rp : RolePermission.query(cs.getEm()).list()) {
                            m.computeIfAbsent(rp.getRoleCode(), k -> new TreeSet<>()).add(rp.getPermissionCode());
                        }
                        m.replaceAll((k, v) -> Collections.unmodifiableSet(v));
                        return Collections.unmodifiableMap(m);
                    });
                }
                map = byRole;
            }
        }
        return map;
    }
}
