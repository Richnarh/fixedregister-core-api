package com.fixedregister.asset.application;

import com.fixedregister.access.application.AccessService;
import com.fixedregister.access.application.SectorScope;
import com.fixedregister.asset.domain.EvidenceRule;
import com.fixedregister.catalogue.domain.AssetCategory;
import com.fixedregister.catalogue.domain.OrganisationSector;
import com.fixedregister.exception.ApiError;
import com.fixedregister.factory.CrudService;
import com.fixedregister.media.application.MediaService;
import com.fixedregister.media.domain.Media;
import com.fixedregister.utils.CurrentUser;
import com.fixedregister.utils.JavaUtils;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * Required-evidence rules and each asset's evidence status. A rule never blocks an event (a photo is often taken after
 * registering); the status lists, event by event, what each covering rule needs and how many locked files the event
 * has. Rules of a sector the person does not reach do not exist for them (404); a rule for every sector is set only by
 * someone who reaches them all.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class EvidenceService {
    private final CrudService cs;
    private final AccessService access;
    private final AssetService assets;
    private final MediaService media;

    public EvidenceService(CrudService cs, AccessService access, AssetService assets, MediaService media) {
        this.cs = cs;
        this.access = access;
        this.assets = assets;
        this.media = media;
    }

    public record RuleView(UUID id, String sectorCode, UUID categoryId, String eventType, Media.Kind kind, int minCount,
                           String description, boolean active, long version) {
    }

    public record NewRule(String sectorCode, UUID categoryId, String eventType, Media.Kind kind, Integer minCount,
                          String description) {
    }

    /** Only the values sent change; {@code version} is the one read. */
    public record RuleChange(Long version, Media.Kind kind, Boolean anyKind, Integer minCount, String description, Boolean active) {
    }

    public record EventEvidence(UUID eventId, int seq, String type, List<EvidenceRules.Check> checks, boolean complete) {
    }

    /** {@code complete}: every covering rule of every event is met. */
    public record AssetEvidence(UUID assetId, boolean complete, List<EventEvidence> events) {
    }

    // ---- rules

    /** The rules the person can see: every-sector rules and those of reachable sectors; inactive ones too, flagged. */
    public List<RuleView> rules() {
        SectorScope scope = access.sectorScope();
        return EvidenceRule.query(cs.getEm()).whereIsNull(EvidenceRule._deletedAt).orderByAsc(EvidenceRule._eventType).list()
                .stream().filter(r -> r.getSectorCode() == null || scope.reaches(r.getSectorCode())).map(EvidenceService::view).toList();
    }

    /**
     * 400 {@code EVENT_TYPE_INVALID}, {@code MIN_COUNT_INVALID}, {@code SECTOR_NOT_ENABLED}, {@code SECTOR_REQUIRED}
     * (a category rule names its sector); 404 {@code SECTOR_NOT_FOUND}, {@code CATEGORY_NOT_FOUND}; 403
     * {@code SECTOR_OUT_OF_SCOPE} for a rule of every sector by someone limited to some.
     */
    @Transactional
    public RuleView create(NewRule in) {
        String sector = in.sectorCode() == null || in.sectorCode().isBlank() ? null : in.sectorCode().trim().toUpperCase(Locale.ROOT);
        if (sector == null && in.categoryId() != null) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "A category rule names the category's sector.", "SECTOR_REQUIRED");
        }
        if (sector == null) {
            if (!access.sectorScope().all()) {
                throw new ApiError(HttpStatus.FORBIDDEN, "Only someone who reaches every sector sets a rule for all of them.",
                        "SECTOR_OUT_OF_SCOPE");
            }
        } else {
            boolean enabled = OrganisationSector.query(cs.getEm()).where(OrganisationSector._sectorCode, sector)
                    .andWhereIsNull(OrganisationSector._deletedAt).count() > 0;
            if (!enabled) throw new ApiError(HttpStatus.BAD_REQUEST, "Enable this sector first.", "SECTOR_NOT_ENABLED");
            access.requireSector(sector);
        }
        if (in.categoryId() != null) {
            AssetCategory c = AssetCategory.query(cs.getEm()).where(AssetCategory._id, in.categoryId())
                    .andWhereIsNull(AssetCategory._deletedAt).execute();
            if (c == null || !c.getSectorCode().equals(sector)) {
                throw new ApiError(HttpStatus.NOT_FOUND, "Category not found", "CATEGORY_NOT_FOUND");
            }
        }
        EvidenceRule r = new EvidenceRule();
        r.setId(JavaUtils.genId());
        r.setOrganisationId(CurrentUser.organisationId());
        r.setSectorCode(sector);
        r.setCategoryId(in.categoryId());
        r.setEventType(EvidenceRules.eventType(in.eventType()));
        r.setMediaKind(in.kind() == null ? null : in.kind().name());
        r.setMinCount(EvidenceRules.minCount(in.minCount()));
        r.setDescription(description(in.description()));
        cs.save(r);
        cs.flush();
        return view(r);
    }

    /** 404 {@code EVIDENCE_RULE_NOT_FOUND}; 409 {@code VERSION_CONFLICT}. {@code anyKind: true} drops the kind. */
    @Transactional
    public RuleView update(UUID id, RuleChange in) {
        EvidenceRule r = rule(id);
        if (r.getSectorCode() == null && !access.sectorScope().all()) {
            throw new ApiError(HttpStatus.FORBIDDEN, "Only someone who reaches every sector changes a rule for all of them.",
                    "SECTOR_OUT_OF_SCOPE");
        }
        if (in.version() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Send the version you read.", "VERSION_REQUIRED");
        if (in.version() != r.getVersion()) {
            throw new ApiError(HttpStatus.CONFLICT, "This rule was changed by someone else. Reload it and try again.", "VERSION_CONFLICT");
        }
        if (Boolean.TRUE.equals(in.anyKind())) r.setMediaKind(null);
        else if (in.kind() != null) r.setMediaKind(in.kind().name());
        if (in.minCount() != null) r.setMinCount(EvidenceRules.minCount(in.minCount()));
        if (in.description() != null) r.setDescription(description(in.description()));
        if (in.active() != null) r.setActive(in.active());
        cs.save(r);
        cs.flush();
        return view(r);
    }

    // ---- status

    /** Event by event, what the covering active rules need and whether the event's locked files meet them. */
    public AssetEvidence status(UUID assetId) {
        AssetService.AssetView asset = assets.get(assetId);
        String categoryPath = categoryPath(asset.categoryId());
        Map<UUID, String> paths = new HashMap<>();
        List<EvidenceRules.Rule> rules = new ArrayList<>();
        for (EvidenceRule r : EvidenceRule.query(cs.getEm()).where(EvidenceRule._active, true).andWhereIsNull(EvidenceRule._deletedAt).list()) {
            String path = r.getCategoryId() == null ? null : paths.computeIfAbsent(r.getCategoryId(), this::categoryPath);
            if (r.getCategoryId() != null && path == null) continue; // its category is gone
            rules.add(new EvidenceRules.Rule(r.getId(), r.getSectorCode(), path, r.getEventType(),
                    r.getMediaKind() == null ? null : Media.Kind.valueOf(r.getMediaKind()), r.getMinCount(), r.getDescription()));
        }
        List<EventEvidence> events = new ArrayList<>();
        boolean complete = true;
        for (AssetService.EventView e : assets.events(asset.id())) {
            List<EvidenceRules.Check> checks = List.of();
            if (rules.stream().anyMatch(r -> EvidenceRules.applies(r, asset.sectorCode(), categoryPath, e.type()))) {
                List<Media.Kind> locked = media.listFor(AssetMediaTargets.ASSET_EVENT, e.id()).stream()
                        .filter(MediaService.MediaView::locked).map(MediaService.MediaView::kind).toList();
                checks = EvidenceRules.check(rules, asset.sectorCode(), categoryPath, e.type(), locked);
            }
            boolean met = checks.stream().allMatch(EvidenceRules.Check::met);
            complete &= met;
            events.add(new EventEvidence(e.id(), e.seq(), e.type(), checks, met));
        }
        return new AssetEvidence(asset.id(), complete, events);
    }

    /** {@code POST /evidence}: a file attached to an event of the ledger, locked. The event says which asset. */
    @Transactional
    public MediaService.MediaView attach(UUID eventId, UUID mediaId) {
        UUID assetId = eventId == null ? null
                : cs.sql("SELECT asset_id FROM asset_event WHERE id = :id").param("id", eventId).scalar(UUID.class);
        if (assetId == null) throw new ApiError(HttpStatus.NOT_FOUND, "Event not found", "EVENT_NOT_FOUND");
        // reach, sector and the ledger entry are all checked there
        return assets.attachMedia(assetId, eventId, mediaId, true);
    }

    // ---- helpers

    private String categoryPath(UUID categoryId) {
        AssetCategory c = categoryId == null ? null : cs.findById(AssetCategory.class, categoryId).orElse(null);
        return c == null ? null : c.getPath();
    }

    private EvidenceRule rule(UUID id) {
        EvidenceRule r = id == null ? null : EvidenceRule.query(cs.getEm()).where(EvidenceRule._id, id)
                .andWhereIsNull(EvidenceRule._deletedAt).execute();
        if (r == null || (r.getSectorCode() != null && !access.sectorScope().reaches(r.getSectorCode()))) {
            throw new ApiError(HttpStatus.NOT_FOUND, "Evidence rule not found", "EVIDENCE_RULE_NOT_FOUND");
        }
        return r;
    }

    private static String description(String d) {
        String v = JavaUtils.trimToNull(d);
        if (v != null && v.length() > 200) throw new ApiError(HttpStatus.BAD_REQUEST, "At most 200 characters.", "DESCRIPTION_TOO_LONG");
        return v;
    }

    private static RuleView view(EvidenceRule r) {
        return new RuleView(r.getId(), r.getSectorCode(), r.getCategoryId(), r.getEventType(),
                r.getMediaKind() == null ? null : Media.Kind.valueOf(r.getMediaKind()), r.getMinCount(), r.getDescription(),
                r.isActive(), r.getVersion());
    }
}
