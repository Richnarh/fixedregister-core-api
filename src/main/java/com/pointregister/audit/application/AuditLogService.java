package com.pointregister.audit.application;

import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.factory.Pagination;
import com.pointregister.factory.QueryBuilder;
import com.pointregister.factory.Row;
import com.pointregister.records.PagedResult;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.CurrentUser;
import com.pointregister.utils.JavaUtils;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.DateTimeException;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * Searches the organisation's audit log (newest first) and exports it as CSV. Row-level security limits every query
 * to the signed-in organisation; the SQL filters on it as well.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = com.pointregister.exception.ApiError.class)
public class AuditLogService {
    /** The most rows one CSV export holds; narrow the dates for more. */
    public static final int EXPORT_LIMIT = 50_000;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final CrudService cs;

    public AuditLogService(CrudService cs) {
        this.cs = cs;
    }

    /** Filters; every one is optional. {@code from} and {@code to} take a date (2026-11-28) or an ISO timestamp. */
    public record Filter(String from, String to, UUID actorId, String action, String entityType, UUID entityId) {
    }

    public record Entry(UUID id, OffsetDateTime occurredAt, String actorType, UUID actorId, String actorEmail,
                        String action, String entityType, UUID entityId, JsonNode changes, String ip,
                        String userAgent, String requestId) {
    }

    public PagedResult<Entry> search(Filter filter, Pageable pageable) {
        return Pagination.nativePage(query(filter, null), pageable, AuditLogService::entry);
    }

    /** Up to {@link #EXPORT_LIMIT} entries, newest first, as CSV. */
    public String exportCsv(Filter filter) {
        List<Entry> entries = query(filter, EXPORT_LIMIT).list(AuditLogService::entry);
        StringBuilder csv = new StringBuilder("occurred_at,actor_type,actor,action,entity_type,entity_id,changes,ip,request_id\n");
        for (Entry e : entries) {
            csv.append(cell(e.occurredAt() == null ? null : e.occurredAt().toString())).append(',')
                    .append(cell(e.actorType())).append(',')
                    .append(cell(e.actorEmail() != null ? e.actorEmail() : e.actorId() == null ? null : e.actorId().toString())).append(',')
                    .append(cell(e.action())).append(',')
                    .append(cell(e.entityType())).append(',')
                    .append(cell(e.entityId() == null ? null : e.entityId().toString())).append(',')
                    .append(cell(e.changes() == null ? null : e.changes().toString())).append(',')
                    .append(cell(e.ip())).append(',')
                    .append(cell(e.requestId())).append('\n');
        }
        return csv.toString();
    }

    private QueryBuilder<Row> query(Filter filter, Integer limit) {
        StringBuilder sql = new StringBuilder("""
                SELECT a.id, a.occurred_at, a.actor_type, a.actor_id, u.email::text AS actor_email, a.action,
                       a.entity_type, a.entity_id, a.changes::text AS changes, a.ip, a.user_agent, a.request_id
                FROM audit_log a LEFT JOIN app_user u ON u.id = a.actor_id
                WHERE a.organisation_id = :org""");
        Map<String, Object> params = new HashMap<>();
        params.put("org", CurrentUser.organisationId());
        OffsetDateTime from = time(filter.from(), false);
        OffsetDateTime to = time(filter.to(), true);
        if (from != null) {
            sql.append(" AND a.occurred_at >= :from");
            params.put("from", from);
        }
        if (to != null) {
            sql.append(" AND a.occurred_at < :to");
            params.put("to", to);
        }
        if (filter.actorId() != null) {
            sql.append(" AND a.actor_id = :actor");
            params.put("actor", filter.actorId());
        }
        if (JavaUtils.trimToNull(filter.action()) != null) {
            sql.append(" AND a.action = :action");
            params.put("action", filter.action().trim().toUpperCase(Locale.ROOT));
        }
        if (JavaUtils.trimToNull(filter.entityType()) != null) {
            sql.append(" AND a.entity_type = :entityType");
            params.put("entityType", filter.entityType().trim().toLowerCase(Locale.ROOT));
        }
        if (filter.entityId() != null) {
            sql.append(" AND a.entity_id = :entityId");
            params.put("entityId", filter.entityId());
        }
        sql.append(" ORDER BY a.occurred_at DESC, a.id DESC");
        if (limit != null) sql.append(" LIMIT ").append(limit);
        return cs.sql(sql.toString()).params(params);
    }

    /** A date means its whole day: from its start, or (for {@code to}) up to the start of the next day. */
    private static OffsetDateTime time(String text, boolean endOfDay) {
        if (JavaUtils.trimToNull(text) == null) return null;
        try {
            OffsetDateTime t = AppTime.parseOffsetDateTime(text);
            return endOfDay && text.trim().length() == 10 ? t.plusDays(1) : t;
        } catch (DateTimeException e) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Dates look like 2026-11-28.", "DATE_INVALID");
        }
    }

    private static Entry entry(Row r) {
        String changes = r.getString("changes");
        return new Entry((UUID) r.get("id"), r.getOffsetDateTime("occurred_at"), r.getString("actor_type"),
                (UUID) r.get("actor_id"), r.getString("actor_email"), r.getString("action"), r.getString("entity_type"),
                (UUID) r.get("entity_id"), changes == null ? null : JSON.readTree(changes), r.getString("ip"),
                r.getString("user_agent"), r.getString("request_id"));
    }

    /** A CSV cell: quoted when needed; a leading = + - @ is neutralised so spreadsheets never run it as a formula. */
    static String cell(String value) {
        if (value == null) return "";
        String v = value;
        if (!v.isEmpty() && "=+-@\t\r".indexOf(v.charAt(0)) >= 0) v = "'" + v;
        if (v.contains(",") || v.contains("\"") || v.contains("\n") || v.contains("\r") || v.contains("'")) {
            v = "\"" + v.replace("\"", "\"\"") + "\"";
        }
        return v;
    }
}
