package com.pointregister.maintenance.application;

import com.pointregister.asset.application.AssetLedger;
import com.pointregister.asset.domain.Asset;
import com.pointregister.asset.domain.AssetEventType;
import com.pointregister.catalogue.application.CategoryService;
import com.pointregister.catalogue.domain.FieldType;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.factory.Pagination;
import com.pointregister.maintenance.domain.MeterReading;
import com.pointregister.records.PagedResult;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.CurrentUser;
import com.pointregister.utils.JavaUtils;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * Meter readings of an asset (km, engine hours, cycles: a number field of its sector). A reading never goes below the
 * one before unless it is a reset (a new meter) with the reason; each is on the asset's timeline (METER_READING) and
 * checks the asset's plans straight away.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class MeterReadingService {
    private final CrudService cs;
    private final AssetLedger ledger;
    private final CategoryService categories;
    private final MaintenanceScheduler scheduler;

    public MeterReadingService(CrudService cs, AssetLedger ledger, CategoryService categories, MaintenanceScheduler scheduler) {
        this.cs = cs;
        this.ledger = ledger;
        this.categories = categories;
        this.scheduler = scheduler;
    }

    /** {@code readAt} defaults to now; {@code source} to WEB (MOBILE and TRACKER come through sync and the API). */
    public record ReadingIn(String fieldKey, BigDecimal value, OffsetDateTime readAt, Boolean reset, String resetReason,
                            MeterReading.Source source) {
    }

    public record ReadingView(UUID id, UUID assetId, String fieldKey, BigDecimal value, OffsetDateTime readAt, MeterReading.Source source,
                              boolean reset, String resetReason, UUID enteredByMembershipId, OffsetDateTime createdAt) {
    }

    /** The reading entered and how many work orders it caused. */
    public record Entered(ReadingView reading, int workOrdersCreated) {
    }

    /** {@code GET /assets/{id}/meter-readings?fieldKey=}: newest first. 404 {@code ASSET_NOT_FOUND}. */
    public PagedResult<ReadingView> list(UUID assetId, String fieldKey, Pageable pageable) {
        AssetLedger.AssetRef a = ledger.reachable(assetId);
        PagedResult<MeterReading> page = new Pagination<>(MeterReading.class, cs).page(pageable, q -> {
            q.where(MeterReading._assetId, a.id()).andWhereIsNull(MeterReading._deletedAt);
            if (fieldKey != null && !fieldKey.isBlank()) q.andWhere(MeterReading._fieldKey, fieldKey.trim());
            q.orderByDesc(MeterReading._readAt).thenByDesc(MeterReading._id);
        });
        return Pagination.withContent(page, page.pageResult().stream().map(MeterReadingService::view).toList());
    }

    /**
     * {@code POST /assets/{id}/meter-readings}. 400 {@code METER_FIELD_INVALID}, {@code METER_INVALID},
     * {@code REASON_REQUIRED}, {@code READ_AT_INVALID} (in the future); 404 {@code ASSET_NOT_FOUND}; 409
     * {@code METER_BELOW_PREVIOUS}, {@code ASSET_DISPOSED}.
     */
    @Transactional
    public Entered add(UUID assetId, ReadingIn in) {
        AssetLedger.AssetRef a = ledger.reachable(assetId);
        if (a.status() == Asset.Status.DISPOSED || a.status() == Asset.Status.TRANSFERRED_OUT) {
            throw new ApiError(HttpStatus.CONFLICT, "This asset has left the organisation.", "ASSET_DISPOSED");
        }
        String key = in.fieldKey() == null ? "" : in.fieldKey().trim();
        boolean meter = categories.fields(a.sectorCode(), null).stream()
                .anyMatch(f -> f.key().equals(key) && (f.type() == FieldType.INTEGER || f.type() == FieldType.DECIMAL));
        if (!meter) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose a number field of the asset (km, hours, cycles).", "METER_FIELD_INVALID");
        OffsetDateTime now = AppTime.now();
        OffsetDateTime readAt = in.readAt() == null ? now : in.readAt();
        if (readAt.isAfter(now.plusMinutes(5))) throw new ApiError(HttpStatus.BAD_REQUEST, "A reading cannot be in the future.", "READ_AT_INVALID");
        boolean reset = Boolean.TRUE.equals(in.reset());
        MeterReading previous = MeterReading.query(cs.getEm()).where(MeterReading._assetId, a.id()).andWhere(MeterReading._fieldKey, key)
                .andWhereIsNull(MeterReading._deletedAt).orderByDesc(MeterReading._readAt).limit(1).execute();
        MaintenanceRules.requireReading(previous == null ? null : previous.getValue(), in.value(), reset, in.resetReason());

        MeterReading r = new MeterReading();
        r.setId(JavaUtils.genId());
        r.setOrganisationId(CurrentUser.organisationId());
        r.setAssetId(a.id());
        r.setFieldKey(key);
        r.setValue(in.value());
        r.setReadAt(readAt);
        r.setSource(in.source() == null ? MeterReading.Source.WEB : in.source());
        r.setEnteredByMembershipId(CurrentUser.membershipId());
        r.setIsReset(reset);
        r.setResetReason(reset ? MaintenanceRules.note(in.resetReason(), 500) : null);
        cs.save(r);
        cs.flush();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("fieldKey", key);
        data.put("value", in.value());
        data.put("source", r.getSource().name());
        if (reset) data.put("reset", true);
        ledger.record(a.id(), AssetEventType.METER_READING, data);
        // a new meter: the asset's plans on it count from this reading, not from the old meter's last service
        if (reset) {
            cs.sql("""
                            UPDATE plan_asset_state s SET last_done_meter = :value, next_due_meter = NULL, projected_due_date = NULL,
                                   version = s.version + 1
                            FROM maintenance_plan p
                            WHERE p.id = s.plan_id AND s.asset_id = :asset AND p.meter_field_key = :key AND s.organisation_id = :org""")
                    .param("value", in.value()).param("asset", a.id()).param("key", key).param("org", r.getOrganisationId()).update();
        }
        int created = scheduler.checkAsset(r.getOrganisationId(), a.id(), AppTime.today());
        return new Entered(view(r), created);
    }

    private static ReadingView view(MeterReading r) {
        return new ReadingView(r.getId(), r.getAssetId(), r.getFieldKey(), r.getValue(), r.getReadAt(), r.getSource(), r.isIsReset(),
                r.getResetReason(), r.getEnteredByMembershipId(), r.getCreatedAt());
    }
}
