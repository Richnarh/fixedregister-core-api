package com.fixedregister.reference.domain;

import com.fixedregister.entities.BaseModel;
import com.fixedregister.factory.QueryBuilder;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Table;

/** Which permissions a role has (seeded by V8). */
@Entity
@Table(name = "role_permission")
public class RolePermission extends BaseModel {
    public static final String _roleCode = "roleCode";
    @Column(name = "role_code", nullable = false)
    private String roleCode;

    public static final String _permissionCode = "permissionCode";
    @Column(name = "permission_code", nullable = false)
    private String permissionCode;

    public String getRoleCode() {
        return roleCode;
    }

    public void setRoleCode(String roleCode) {
        this.roleCode = roleCode;
    }

    public String getPermissionCode() {
        return permissionCode;
    }

    public void setPermissionCode(String permissionCode) {
        this.permissionCode = permissionCode;
    }

    public static QueryBuilder<RolePermission> query(EntityManager em) {
        return new QueryBuilder<>(em, RolePermission.class);
    }
}
