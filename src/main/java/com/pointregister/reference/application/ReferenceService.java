package com.pointregister.reference.application;

import com.pointregister.access.application.PermissionCatalog;
import com.pointregister.factory.CrudService;
import com.pointregister.reference.domain.Region;
import com.pointregister.reference.domain.Role;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

/** Reference data: regions and the roles with their permissions. */
@Service
@Transactional(readOnly = true, noRollbackFor = com.pointregister.exception.ApiError.class)
public class ReferenceService {
    private final CrudService cs;
    private final PermissionCatalog permissions;

    public ReferenceService(CrudService cs, PermissionCatalog permissions) {
        this.cs = cs;
        this.permissions = permissions;
    }

    public record RegionView(String code, String name) {
    }

    public record RoleView(String code, String name, List<String> permissions) {
    }

    public List<RegionView> regions() {
        return Region.query(cs.getEm())
                .whereIsNull(Region._deletedAt)
                .orderByAsc(Region._name)
                .list().stream().map(r -> new RegionView(r.getCode(), r.getName())).toList();
    }

    public boolean regionExists(String code) {
        if (code == null) return false;
        return Region.query(cs.getEm())
                .where(Region._code, code.trim().toUpperCase(Locale.ROOT))
                .andWhereIsNull(Region._deletedAt)
                .count() > 0;
    }

    public boolean roleExists(String code) {
        return code != null && Role.query(cs.getEm()).where(Role._code, code).count() > 0;
    }

    public List<RoleView> roles() {
        // in the order of the permission matrix: most rights first
        List<String> order = List.of("OWNER", "ADMIN", "ASSET_MANAGER", "FINANCE", "AUDITOR", "FIELD_OFFICER", "TECHNICIAN", "VIEWER");
        return Role.query(cs.getEm())
                .whereIsNull(Role._deletedAt)
                .list().stream()
                .sorted(java.util.Comparator.comparingInt(r -> {
                    int i = order.indexOf(r.getCode());
                    return i < 0 ? order.size() : i;
                }))
                .map(r -> new RoleView(r.getCode(), r.getName(), List.copyOf(permissions.permissionsOf(r.getCode()))))
                .toList();
    }
}
