package com.pointregister.notification.application;

import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.utils.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Which of the organisation's date fields are tracked (field_definition.tracked, V53): each asset's value of a tracked
 * field becomes a tracked date, reminded by its kind's rule. Switching tracking on or off is audited.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class TrackedFields {
    private final CrudService cs;
    private final TrackedDateService tracked;
    private final com.pointregister.audit.application.AuditService audit;

    public TrackedFields(CrudService cs, TrackedDateService tracked, com.pointregister.audit.application.AuditService audit) {
        this.cs = cs;
        this.tracked = tracked;
        this.audit = audit;
    }

    public record FieldView(UUID id, String sectorCode, String key, String label, boolean tracked) {
    }

    /** The organisation's date fields, by sector and label. */
    public List<FieldView> list() {
        return cs.sql("""
                        SELECT id, sector_code, field_key, label, tracked FROM field_definition
                        WHERE organisation_id = :org AND field_type = 'DATE' AND deleted_at IS NULL ORDER BY sector_code, label""")
                .param("org", CurrentUser.organisationId())
                .list(r -> new FieldView((UUID) r.get(0), r.getString(1), r.getString(2), r.getString(3), Boolean.TRUE.equals(r.get(4))));
    }

    /** Tracks the date field or stops (404 {@code FIELD_NOT_FOUND} for a field that is not one of the organisation's date fields). */
    @Transactional
    public FieldView set(UUID fieldId, boolean on) {
        int n = cs.sql("""
                        UPDATE field_definition SET tracked = :on, updated_at = now(), version = version + 1
                        WHERE id = :id AND organisation_id = :org AND field_type = 'DATE' AND deleted_at IS NULL""")
                .param("on", on).param("id", fieldId).param("org", CurrentUser.organisationId()).update();
        if (n == 0) throw new ApiError(HttpStatus.NOT_FOUND, "Field not found", "FIELD_NOT_FOUND");
        audit.record(CurrentUser.organisationId(), CurrentUser.id(), on ? "FIELD_TRACKED" : "FIELD_UNTRACKED", "field_definition", fieldId, Map.of());
        // the dates follow at once (not only at night)
        tracked.sync(CurrentUser.organisationId());
        return list().stream().filter(f -> f.id().equals(fieldId)).findFirst().orElseThrow();
    }
}
