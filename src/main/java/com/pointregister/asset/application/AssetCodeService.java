package com.pointregister.asset.application;

import com.pointregister.asset.application.AssetCodes.Scope;
import com.pointregister.catalogue.domain.OrganisationSector;
import com.pointregister.config.Auditor;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.CurrentUser;
import com.pointregister.utils.JavaUtils;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * Asset codes: the organisation's uniqueness scope and code patterns, and the registry of every code an asset has had
 * ({@code asset_code_alias}). A code is claimed by inserting it into the registry, whose unique key (organisation,
 * scope, code) covers current, replaced and retired codes alike, so no code is ever given to two assets, at once or
 * later. Generated codes draw on row-locked counters ({@code code_counter}).
 * <p>
 * The registry and counters are written with native SQL (an upsert, or an insert that skips a taken code), as the
 * conventions allow for counters; the asset's own change is in its ledger.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class AssetCodeService {
    /** Tries for a free generated code before giving up (typed codes in the way of the counter). */
    static final int MAX_TRIES = 1000;

    private final CrudService cs;
    private final com.pointregister.access.application.AccessService access;

    public AssetCodeService(CrudService cs, com.pointregister.access.application.AccessService access) {
        this.cs = cs;
        this.access = access;
    }

    /** {@code defaultPattern} applies to every sector without its own; {@code codesExist}: the scope is locked. */
    public record Settings(Scope scope, String defaultPattern, Map<String, String> sectorPatterns, boolean codesExist) {
    }

    /** What a code needs: the asset's sector, branch (id, and its code or label for {BRANCH}) and category code. */
    public record Target(String sectorCode, UUID branchId, String branchCode, String categoryCode) {
    }

    /** A code checked against the form and the registry. */
    public record Check(String code, boolean valid, boolean available, String message) {
    }

    // ---- settings

    public Settings settings() {
        String defaultPattern = AssetCodes.DEFAULT_PATTERN;
        Map<String, String> bySector = new TreeMap<>();
        for (var row : cs.sql("SELECT sector_code, pattern FROM code_pattern WHERE deleted_at IS NULL").rows()) {
            if (row.getString("sector_code") == null) defaultPattern = row.getString("pattern");
            else bySector.put(row.getString("sector_code"), row.getString("pattern"));
        }
        return new Settings(scope(), defaultPattern, bySector, codesExist());
    }

    public Scope scope() {
        String s = cs.sql("SELECT scope FROM asset_code_setting").scalar(String.class);
        return s == null ? Scope.ORGANISATION : Scope.valueOf(s);
    }

    /** 409 {@code CODE_SCOPE_LOCKED} once any asset has a code: existing codes were checked against the old scope. */
    @Transactional
    public Settings setScope(Scope scope) {
        if (scope == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose ORGANISATION, SECTOR or BRANCH.", "SCOPE_REQUIRED");
        if (scope != scope() && codesExist()) {
            throw new ApiError(HttpStatus.CONFLICT, "The uniqueness of codes can be changed only before the first asset has a code.",
                    "CODE_SCOPE_LOCKED");
        }
        cs.sql("""
                        INSERT INTO asset_code_setting (id, organisation_id, scope, created_at, created_by)
                        VALUES (:id, :org, :scope, now(), :by)
                        ON CONFLICT (organisation_id)
                        DO UPDATE SET scope = EXCLUDED.scope, updated_at = now(), updated_by = EXCLUDED.created_by,
                                      version = asset_code_setting.version + 1""")
                .param("id", JavaUtils.genId())
                .param("org", CurrentUser.organisationId())
                .param("scope", scope.name())
                .param("by", Auditor.current())
                .update();
        return settings();
    }

    /**
     * Sets the pattern of one sector, or (sector null) the default. A blank pattern removes it: the sector falls back
     * to the default, the default to {@value AssetCodes#DEFAULT_PATTERN}. 400 {@code CODE_PATTERN_INVALID},
     * {@code SECTOR_NOT_ENABLED}. Codes already given keep their form; counters are per rendered prefix, so a new
     * pattern starts its own counts.
     */
    @Transactional
    public Settings setPattern(String sectorCode, String pattern) {
        String sector = sectorCode == null || sectorCode.isBlank() ? null : sectorCode.trim().toUpperCase(Locale.ROOT);
        if (sector != null && OrganisationSector.query(cs.getEm()).where(OrganisationSector._sectorCode, sector)
                .andWhereIsNull(OrganisationSector._deletedAt).count() == 0) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Enable this sector first.", "SECTOR_NOT_ENABLED");
        }
        // the default pattern applies to every sector: only for whoever reaches them all
        if (sector != null) access.requireSector(sector);
        else if (!access.sectorScope().all()) {
            throw new ApiError(HttpStatus.FORBIDDEN, "Only someone who reaches every sector sets the default pattern.", "SECTOR_OUT_OF_SCOPE");
        }
        if (pattern == null || pattern.isBlank()) {
            cs.sql("DELETE FROM code_pattern WHERE COALESCE(sector_code, '') = :sector")
                    .param("sector", sector == null ? "" : sector)
                    .update();
            return settings();
        }
        String checked = AssetCodes.checkPattern(pattern);
        cs.sql("""
                        INSERT INTO code_pattern (id, organisation_id, sector_code, pattern, created_at, created_by)
                        VALUES (:id, :org, CAST(:sector AS text), :pattern, now(), :by)
                        ON CONFLICT (organisation_id, (COALESCE(sector_code, '')))
                        DO UPDATE SET pattern = EXCLUDED.pattern, updated_at = now(), updated_by = EXCLUDED.created_by,
                                      version = code_pattern.version + 1""")
                .param("id", JavaUtils.genId())
                .param("org", CurrentUser.organisationId())
                .param("sector", sector)
                .param("pattern", checked)
                .param("by", Auditor.current())
                .update();
        return settings();
    }

    // ---- reading codes

    /** The code the next asset of this target would get (nothing is reserved: another registration may take it). */
    public String preview(Target t) {
        String scopeKey = AssetCodes.scopeKey(scope(), t.sectorCode(), t.branchId());
        AssetCodes.Template template = template(t);
        Long last = cs.sql("SELECT value FROM code_counter WHERE counter_key = :key")
                .param("key", AssetCodes.counterKey(scopeKey, template))
                .scalar(Long.class);
        long seq = last == null ? 1 : last + 1;
        for (int i = 0; i < MAX_TRIES; i++, seq++) {
            String code = template.render(seq);
            if (AssetCodes.valid(code) && !taken(scopeKey, code)) return code;
        }
        throw exhausted();
    }

    /** Whether a typed code fits the form and is free for this target. */
    public Check check(String code, Target t) {
        return check(code, t, null);
    }

    /**
     * As {@link #check(String, Target)}, for an asset being edited: its own current code, or one of its aliases (which
     * an edit may bring back), counts as available.
     */
    public Check check(String code, Target t, UUID assetId) {
        if (!AssetCodes.valid(code)) {
            return new Check(code == null ? null : code.trim().toUpperCase(Locale.ROOT), false, false,
                    "1 to 60 letters, digits or - _ / . starting with a letter or digit");
        }
        String c = AssetCodes.normalise(code);
        String scopeKey = AssetCodes.scopeKey(scope(), t.sectorCode(), t.branchId());
        boolean free = !taken(scopeKey, c) || (assetId != null && ownCode(assetId, scopeKey, c));
        return new Check(c, true, free, free ? null : "This code is or was used by another asset.");
    }

    /** The assets whose current code or former code (alias) this is: one, or several under sector or branch scope. */
    public List<UUID> resolve(String code) {
        if (!AssetCodes.valid(code)) return List.of();
        return cs.sql("SELECT asset_id FROM asset_code_alias WHERE code = :code AND kind IN ('CURRENT', 'ALIAS') "
                        + "ORDER BY kind DESC, created_at")
                .param("code", AssetCodes.normalise(code))
                .list(r -> (UUID) r.get("asset_id"));
    }

    /** Of these (normalised) codes, the ones the registry already has, as {@code scopeKey + "|" + code}. */
    public Set<String> registered(Collection<String> codes) {
        if (codes.isEmpty()) return Set.of();
        Set<String> out = new HashSet<>();
        List<String> all = new ArrayList<>(codes);
        for (int i = 0; i < all.size(); i += 1000) {
            cs.sql("SELECT scope_key, code FROM asset_code_alias WHERE code IN (:codes)")
                    .param("codes", all.subList(i, Math.min(all.size(), i + 1000)))
                    .rows().forEach(r -> out.add(r.getString("scope_key") + "|" + r.getString("code")));
        }
        return out;
    }

    // ---- writing codes (inside the asset's transaction)

    /**
     * Gives a new asset its code: the typed one (400 {@code ASSET_CODE_INVALID}, 409 {@code ASSET_CODE_TAKEN}) or,
     * when none is typed, the next one from the pattern. The asset row must exist (the registry references it).
     */
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = ApiError.class)
    public String assign(UUID assetId, Target t, String typed) {
        return assign(plan(), assetId, t, typed);
    }

    /** The scope and patterns, read once for many codes (an import). */
    public record Plan(Settings settings) {
        public String scopeKey(Target t) {
            return AssetCodes.scopeKey(settings.scope(), t.sectorCode(), t.branchId());
        }
    }

    public Plan plan() {
        return new Plan(settings());
    }

    /** {@link #assign(UUID, Target, String)} with the settings already read. */
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = ApiError.class)
    public String assign(Plan plan, UUID assetId, Target t, String typed) {
        String scopeKey = plan.scopeKey(t);
        if (typed != null && !typed.isBlank()) {
            String code = AssetCodes.normalise(typed);
            if (!claim(assetId, scopeKey, code)) throw taken(code);
            return code;
        }
        AssetCodes.Template template = template(plan.settings(), t);
        String counter = AssetCodes.counterKey(scopeKey, template);
        for (int i = 0; i < MAX_TRIES; i++) {
            String code = template.render(next(counter));
            if (AssetCodes.valid(code) && claim(assetId, scopeKey, code)) return code;
        }
        throw exhausted();
    }

    /**
     * Gives an asset a new code; the old one becomes an alias (scans still find it, nobody else gets it). Going back
     * to one of its own aliases is allowed. 400 {@code ASSET_CODE_INVALID}; 409 {@code ASSET_CODE_TAKEN}.
     */
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = ApiError.class)
    public String change(UUID assetId, Target t, String newCode) {
        String code = AssetCodes.normalise(newCode);
        String scopeKey = AssetCodes.scopeKey(scope(), t.sectorCode(), t.branchId());
        var existing = cs.sql("SELECT asset_id, kind FROM asset_code_alias WHERE scope_key = :scope AND code = :code")
                .param("scope", scopeKey)
                .param("code", code)
                .first(r -> new Object[]{r.get("asset_id"), r.getString("kind")});
        if (existing.isPresent()) {
            boolean own = assetId.equals(existing.get()[0]);
            if (own && "CURRENT".equals(existing.get()[1])) return code;
            if (!own || !"ALIAS".equals(existing.get()[1])) throw taken(code);
        }
        cs.sql("UPDATE asset_code_alias SET kind = 'ALIAS', updated_at = now(), updated_by = :by, version = version + 1 "
                        + "WHERE asset_id = :asset AND kind = 'CURRENT'")
                .param("asset", assetId)
                .param("by", Auditor.current())
                .update();
        if (existing.isPresent()) {
            cs.sql("UPDATE asset_code_alias SET kind = 'CURRENT', updated_at = now(), updated_by = :by, version = version + 1 "
                            + "WHERE asset_id = :asset AND scope_key = :scope AND code = :code")
                    .param("asset", assetId)
                    .param("scope", scopeKey)
                    .param("code", code)
                    .param("by", Auditor.current())
                    .update();
        } else if (!claim(assetId, scopeKey, code)) {
            throw taken(code);
        }
        return code;
    }

    // ---- a change of branch under branch scope (movements)

    /**
     * Whether the asset's code can follow it to another branch. Only branch-scoped codes are per branch: the code must
     * be free in the new branch, or be one the asset itself had there. 409 {@code ASSET_CODE_TAKEN} otherwise. Nothing
     * changes; a receipt checks every asset before it moves any.
     */
    public void checkFollows(UUID assetId, UUID toBranchId) {
        Optional<String[]> move = follow(assetId, toBranchId, false);
        if (move.isPresent() && move.get()[2] != null && !assetId.toString().equals(move.get()[2])) throw taken(move.get()[0]);
    }

    /**
     * Moves the asset's current code into the new branch's scope. The code it had in the old branch stays there as one
     * of its aliases (scans still find it, nobody else gets it). Under organisation or sector scope nothing changes.
     */
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = ApiError.class)
    public void followBranch(UUID assetId, UUID toBranchId) {
        follow(assetId, toBranchId, true);
    }

    /** {code, new scope key, asset holding the code there or null}; empty when the code stays as it is. */
    private Optional<String[]> follow(UUID assetId, UUID toBranchId, boolean write) {
        if (scope() != Scope.BRANCH) return Optional.empty();
        Optional<String[]> current = cs.sql("SELECT code, scope_key FROM asset_code_alias WHERE asset_id = :asset AND kind = 'CURRENT'")
                .param("asset", assetId)
                .first(r -> new String[]{r.getString("code"), r.getString("scope_key")});
        if (current.isEmpty()) return Optional.empty();
        String code = current.get()[0];
        String newKey = AssetCodes.scopeKey(Scope.BRANCH, null, toBranchId);
        if (newKey.equals(current.get()[1])) return Optional.empty();
        Optional<Object[]> there = cs.sql("SELECT asset_id, kind FROM asset_code_alias WHERE scope_key = :scope AND code = :code")
                .param("scope", newKey)
                .param("code", code)
                .first(r -> new Object[]{r.get("asset_id"), r.getString("kind")});
        boolean own = there.isPresent() && assetId.equals(there.get()[0]) && !"RETIRED".equals(there.get()[1]);
        String holder = there.isEmpty() ? null : String.valueOf(there.get()[0]);
        if (!write) return Optional.of(new String[]{code, newKey, own ? assetId.toString() : holder});
        if (there.isPresent() && !own) throw taken(code);
        cs.sql("UPDATE asset_code_alias SET kind = 'ALIAS', updated_at = now(), updated_by = :by, version = version + 1 "
                        + "WHERE asset_id = :asset AND kind = 'CURRENT'")
                .param("asset", assetId)
                .param("by", Auditor.current())
                .update();
        if (own) {
            cs.sql("UPDATE asset_code_alias SET kind = 'CURRENT', updated_at = now(), updated_by = :by, version = version + 1 "
                            + "WHERE asset_id = :asset AND scope_key = :scope AND code = :code")
                    .param("asset", assetId)
                    .param("scope", newKey)
                    .param("code", code)
                    .param("by", Auditor.current())
                    .update();
        } else if (!claim(assetId, newKey, code)) {
            throw taken(code);
        }
        return Optional.of(new String[]{code, newKey, assetId.toString()});
    }

    /** A disposed asset's code: kept in the registry as RETIRED, so it is never given out again. */
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = ApiError.class)
    public void retire(UUID assetId) {
        cs.sql("UPDATE asset_code_alias SET kind = 'RETIRED', updated_at = now(), updated_by = :by, version = version + 1 "
                        + "WHERE asset_id = :asset AND kind = 'CURRENT'")
                .param("asset", assetId)
                .param("by", Auditor.current())
                .update();
    }

    /**
     * Keeps another organisation's code of the asset (the sender's, after a transfer) as an EXTERNAL reference in
     * {@code scopeKey} (the sender's own scope, never one of this organisation's code scopes): it never blocks this
     * organisation's codes. A code that is not a valid code, or is already kept, is skipped.
     */
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = ApiError.class)
    public void external(UUID assetId, String scopeKey, String code) {
        if (code == null || !AssetCodes.valid(code) || scopeKey == null || !scopeKey.startsWith("X:")) return;
        cs.sql("""
                        INSERT INTO asset_code_alias (id, organisation_id, asset_id, code, scope_key, kind, created_at, created_by)
                        VALUES (:id, :org, :asset, :code, :scope, 'EXTERNAL', now(), :by)
                        ON CONFLICT (organisation_id, scope_key, code) DO NOTHING""")
                .param("id", JavaUtils.genId())
                .param("org", CurrentUser.organisationId())
                .param("asset", assetId)
                .param("code", AssetCodes.normalise(code))
                .param("scope", scopeKey)
                .param("by", Auditor.current())
                .update();
    }

    // ---- blocks of numbers for devices (the sync module)

    /**
     * Numbers {@code from}..{@code to} taken from a counter for codes made offline: a code is {@code prefix} + the
     * number padded to {@code width} + {@code suffix}. Nothing else draws them, but a code typed on the web may still
     * clash; the registry checks each one when the asset arrives.
     */
    public record Reserved(String scopeKey, String counterName, String prefix, String suffix, int width, long from, long to) {
        public String render(long n) {
            return new AssetCodes.Template(prefix, suffix, width).render(n);
        }
    }

    /**
     * Reserves {@code size} numbers of the counter the target's pattern draws from (the upsert locks its row, so a
     * registration on the web never gets one of them). 409 {@code CODE_PATTERN_EXHAUSTED} when the codes would no
     * longer be valid.
     */
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = ApiError.class)
    public Reserved reserve(Target t, int size) {
        if (size < 1) throw new IllegalArgumentException("size " + size);
        Settings settings = settings();
        String scopeKey = AssetCodes.scopeKey(settings.scope(), t.sectorCode(), t.branchId());
        AssetCodes.Template template = template(settings, t);
        String counter = AssetCodes.counterKey(scopeKey, template);
        Long to = cs.sql("""
                        INSERT INTO code_counter (id, organisation_id, counter_key, value, created_at)
                        VALUES (:id, :org, :key, :size, now())
                        ON CONFLICT (organisation_id, counter_key)
                        DO UPDATE SET value = code_counter.value + EXCLUDED.value, updated_at = now(), version = code_counter.version + 1
                        RETURNING value""")
                .param("id", JavaUtils.genId())
                .param("org", CurrentUser.organisationId())
                .param("key", counter)
                .param("size", (long) size)
                .scalar(Long.class);
        if (to == null) throw new IllegalStateException("Counter " + counter + " did not return a value");
        if (!AssetCodes.valid(template.render(to))) throw exhausted();
        return new Reserved(scopeKey, counter, template.prefix(), template.suffix(), template.width(), to - size + 1, to);
    }

    /**
     * Gives back the unused end of a block: when nothing has drawn on the counter since ({@code to} is still its
     * value), the counter goes back to {@code usedUpTo}, so those numbers are handed out again. Otherwise they are
     * skipped. Returns whether the numbers went back.
     */
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = ApiError.class)
    public boolean release(String counterName, long to, long usedUpTo) {
        if (usedUpTo >= to) return false;
        return cs.sql("UPDATE code_counter SET value = :used, updated_at = now(), version = version + 1 "
                        + "WHERE counter_key = :key AND value = :to")
                .param("used", usedUpTo)
                .param("key", counterName)
                .param("to", to)
                .update() == 1;
    }

    // ---- helpers

    /** Inserts the code for the asset; false when the scope already has it (no exception, the transaction lives on). */
    private boolean claim(UUID assetId, String scopeKey, String code) {
        return cs.sql("""
                        INSERT INTO asset_code_alias (id, organisation_id, asset_id, code, scope_key, kind, created_at, created_by)
                        VALUES (:id, :org, :asset, :code, :scope, 'CURRENT', now(), :by)
                        ON CONFLICT (organisation_id, scope_key, code) DO NOTHING""")
                .param("id", JavaUtils.genId())
                .param("org", CurrentUser.organisationId())
                .param("asset", assetId)
                .param("code", code)
                .param("scope", scopeKey)
                .param("by", Auditor.current())
                .update() == 1;
    }

    /** The counter's next value; the upsert locks its row, so concurrent registrations get distinct numbers. */
    private long next(String counterKey) {
        Long value = cs.sql("""
                        INSERT INTO code_counter (id, organisation_id, counter_key, value, created_at)
                        VALUES (:id, :org, :key, 1, now())
                        ON CONFLICT (organisation_id, counter_key)
                        DO UPDATE SET value = code_counter.value + 1, updated_at = now(), version = code_counter.version + 1
                        RETURNING value""")
                .param("id", JavaUtils.genId())
                .param("org", CurrentUser.organisationId())
                .param("key", counterKey)
                .scalar(Long.class);
        if (value == null) throw new IllegalStateException("Counter " + counterKey + " did not return a value");
        return value;
    }

    private boolean taken(String scopeKey, String code) {
        return cs.sql("SELECT count(*) FROM asset_code_alias WHERE scope_key = :scope AND code = :code")
                .param("scope", scopeKey)
                .param("code", code)
                .scalar(Long.class) > 0;
    }

    /** Whether this code is the asset's current code or one of its aliases (not retired). */
    private boolean ownCode(UUID assetId, String scopeKey, String code) {
        return cs.sql("SELECT count(*) FROM asset_code_alias WHERE scope_key = :scope AND code = :code AND asset_id = :asset "
                        + "AND kind IN ('CURRENT', 'ALIAS')")
                .param("scope", scopeKey)
                .param("code", code)
                .param("asset", assetId)
                .scalar(Long.class) > 0;
    }

    private boolean codesExist() {
        return cs.sql("SELECT count(*) FROM asset_code_alias").scalar(Long.class) > 0;
    }

    private AssetCodes.Template template(Target t) {
        return template(settings(), t);
    }

    private static AssetCodes.Template template(Settings s, Target t) {
        String pattern = s.sectorPatterns().getOrDefault(t.sectorCode(), s.defaultPattern());
        return AssetCodes.template(pattern, new AssetCodes.Parts(t.sectorCode(), t.branchCode(), t.categoryCode(),
                AppTime.now().toLocalDate()));
    }

    private static ApiError taken(String code) {
        return new ApiError(HttpStatus.CONFLICT, "The code " + code + " is or was used by another asset.", "ASSET_CODE_TAKEN");
    }

    private static ApiError exhausted() {
        return new ApiError(HttpStatus.CONFLICT, "No free code is left for this pattern: widen its counter.", "CODE_PATTERN_EXHAUSTED");
    }
}
