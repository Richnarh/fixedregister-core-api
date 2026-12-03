package com.pointregister.banking.application;

import com.pointregister.asset.application.AssetHold;
import com.pointregister.catalogue.application.SectorFeatures;
import com.pointregister.factory.CrudService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * A Banking device that holds customer or internal data (its Data held field) cannot leave the organisation (an exit, a
 * disposal, a transfer: {@link Purpose#DISPOSE}) until its data wipe is recorded with its certificate; while the
 * organisation has the DATA_WIPE feature (without it a wipe cannot be recorded, so nothing is held).
 */
@Component
class DataWipeHold implements AssetHold {
    static final String KIND = "DATA_WIPE";
    private final CrudService cs;
    private final ObjectProvider<SectorFeatures> features;

    DataWipeHold(CrudService cs, ObjectProvider<SectorFeatures> features) {
        this.cs = cs;
        this.features = features;
    }

    @Override
    public List<Held> holds(Collection<UUID> assetIds, Purpose purpose) {
        if (purpose != Purpose.DISPOSE || assetIds.isEmpty()) return List.of();
        record Row(UUID id, String code, UUID org) {
        }
        List<Row> rows = cs.sql("""
                        SELECT a.id AS id, a.code AS code, a.organisation_id AS org FROM asset a
                        WHERE a.id IN (:ids) AND a.sector_code = 'BANKING' AND a.attributes ->> 'data_classification' IN ('Customer data', 'Internal')
                          AND NOT EXISTS (SELECT 1 FROM data_wipe w WHERE w.asset_id = a.id AND w.deleted_at IS NULL)""")
                .param("ids", List.copyOf(assetIds))
                .list(r -> new Row((UUID) r.get(0), r.getString(1), (UUID) r.get(2)));
        Map<UUID, Boolean> on = new HashMap<>();
        return rows.stream().filter(r -> on.computeIfAbsent(r.org(), o -> features.getObject().of(o).contains("DATA_WIPE")))
                .map(r -> new Held(r.id(), KIND, r.id(), r.code(),
                        "This device holds customer or internal data: record its data wipe before it leaves the organisation."))
                .toList();
    }
}
