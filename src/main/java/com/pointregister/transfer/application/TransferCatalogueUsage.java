package com.pointregister.transfer.application;

import com.pointregister.catalogue.application.CatalogueDeleteRules;
import com.pointregister.catalogue.application.CatalogueUsage;
import com.pointregister.factory.CrudService;
import com.pointregister.utils.CurrentUser;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Incoming transfer items mapped to a category (the receiver's mapping); the assets made from them count as assets. */
@Component
class TransferCatalogueUsage implements CatalogueUsage {
    private final CrudService cs;

    TransferCatalogueUsage(CrudService cs) {
        this.cs = cs;
    }

    @Override
    public List<Use> categoryUses(String sectorCode, UUID categoryId) {
        Long n = cs.sql("""
                        SELECT count(*) FROM org_transfer_item i JOIN org_transfer t ON t.id = i.transfer_id
                        WHERE t.receiver_org_id = :me AND i.target_category_id = :id AND i.deleted_at IS NULL""")
                .param("me", CurrentUser.organisationId()).param("id", categoryId).scalar(Long.class);
        List<Use> out = new ArrayList<>();
        if (n != null && n > 0) {
            out.add(new Use("TRANSFER_MAPPINGS", CatalogueDeleteRules.count(n, "incoming transfer item", "incoming transfer items"), n));
        }
        return out;
    }
}
