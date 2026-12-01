package com.pointregister.finance.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.factory.CrudService;
import com.pointregister.media.application.MediaTargets;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/** A disposal's evidence (receipts, auction reports, certificates) is seen by those who reach every one of its assets. */
@Component
class DisposalMediaTargets implements MediaTargets {
    private final CrudService cs;
    private final AccessService access;

    DisposalMediaTargets(CrudService cs, AccessService access) {
        this.cs = cs;
        this.access = access;
    }

    @Override
    public Set<String> types() {
        return Set.of(DisposalService.MEDIA_TARGET);
    }

    @Override
    public boolean canSee(String targetType, UUID targetId) {
        if (!DisposalService.MEDIA_TARGET.equals(targetType)) return false;
        if (!access.can("FINANCE_VIEW") && !access.can("DISPOSAL_REQUEST")) return false;
        // checked without a thrown 404, which would mark the caller's transaction for rollback
        List<String[]> rows = cs.sql("""
                        SELECT a.sector_code, CAST(b.path AS text) AS branch_path FROM disposal_item i JOIN asset a ON a.id = i.asset_id
                        JOIN branch b ON b.id = a.branch_id WHERE i.disposal_id = :id AND i.deleted_at IS NULL""")
                .param("id", targetId).list(r -> new String[]{r.getString(0), r.getString(1)});
        if (rows.isEmpty()) return false;
        for (String[] r : rows) {
            if (!access.sectorScope().reaches(r[0]) || !access.scope().reaches(r[1])) return false;
        }
        return true;
    }
}
