package com.pointregister.finance.application;

import com.pointregister.factory.CrudService;
import com.pointregister.finance.domain.ValueAdjustment;
import com.pointregister.media.application.MediaTargets;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.UUID;

/** The evidence of a value adjustment (a valuer's report, an invoice) is seen by those who reach its asset. */
@Component
class ValueAdjustmentMediaTargets implements MediaTargets {
    private final CrudService cs;
    private final com.pointregister.access.application.AccessService access;

    ValueAdjustmentMediaTargets(CrudService cs, com.pointregister.access.application.AccessService access) {
        this.cs = cs;
        this.access = access;
    }

    @Override
    public Set<String> types() {
        return Set.of(ValueAdjustmentService.MEDIA_TARGET);
    }

    @Override
    public boolean canSee(String targetType, UUID targetId) {
        if (!ValueAdjustmentService.MEDIA_TARGET.equals(targetType)) return false;
        ValueAdjustment v = cs.findById(ValueAdjustment.class, targetId).orElse(null);
        if (v == null) return false;
        // checked without a thrown 404, which would mark the caller's transaction for rollback
        com.pointregister.asset.domain.Asset a = cs.findById(com.pointregister.asset.domain.Asset.class, v.getAssetId()).orElse(null);
        if (a == null || !access.sectorScope().reaches(a.getSectorCode())) return false;
        com.pointregister.organisation.domain.Branch branch = cs.findById(com.pointregister.organisation.domain.Branch.class, a.getBranchId()).orElse(null);
        return branch != null && access.scope().reaches(branch.getPath());
    }
}
