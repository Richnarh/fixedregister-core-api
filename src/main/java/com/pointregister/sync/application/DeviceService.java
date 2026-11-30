package com.pointregister.sync.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.asset.application.AssetCodeService;
import com.pointregister.asset.application.AssetService;
import com.pointregister.audit.application.AuditService;
import com.pointregister.config.Auditor;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.factory.Pagination;
import com.pointregister.identity.application.TokenService;
import com.pointregister.records.PagedResult;
import com.pointregister.sync.domain.Device;
import com.pointregister.sync.domain.DeviceCodeBlock;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.CurrentUser;
import com.pointregister.utils.JavaUtils;
import com.pointregister.utils.RequestContext;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.*;

/**
 * Devices: registered by a member for themself, listed and revoked by their owner or by whoever holds
 * {@code DEVICE_MANAGE}. Another member's device, or another organisation's, answers 404. A revoked device is refused
 * on its next request ({@link #denialFor}). Blocks of asset-code numbers let a device make codes offline.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class DeviceService {
    public static final String DEVICE_REVOKED = "DEVICE_REVOKED";
    public static final String DEVICE_UNKNOWN = "DEVICE_UNKNOWN";

    private final CrudService cs;
    private final AccessService access;
    private final AssetService assets;
    private final AuditService audit;
    private final TokenService tokens;

    public DeviceService(CrudService cs, AccessService access, AssetService assets, AuditService audit, TokenService tokens) {
        this.tokens = tokens;
        this.cs = cs;
        this.access = access;
        this.assets = assets;
        this.audit = audit;
    }

    public record NewDevice(String name, Device.Platform platform, String appVersion) {
    }

    public record DeviceView(UUID id, UUID membershipId, String memberName, String name, Device.Platform platform,
                             String appVersion, OffsetDateTime lastSyncAt, OffsetDateTime revokedAt, String revokedBy,
                             OffsetDateTime createdAt, long version) {
    }

    /** {@code size} defaults to {@value SyncRules#DEFAULT_BLOCK}. */
    public record NewBlock(UUID categoryId, UUID branchId, Integer size) {
    }

    /** {@code usedUpTo}: the highest number the device used (none: only what the server saw arrive). */
    public record BlockReturn(Long usedUpTo) {
    }

    public record BlockView(UUID id, UUID deviceId, String scopeKey, String counterName, String prefix, String suffix,
                            int width, long rangeFrom, long rangeTo, long usedUpTo, OffsetDateTime expiresAt,
                            OffsetDateTime returnedAt, boolean numbersReused, long version) {
    }

    // ---- devices

    /** Registers a device of the signed-in member. 400 {@code NAME_REQUIRED}, {@code PLATFORM_REQUIRED}, {@code APP_VERSION_INVALID}. */
    @Transactional
    public DeviceView register(NewDevice in) {
        requireMember();
        String name = JavaUtils.trimToNull(in.name());
        if (name == null || name.length() > 80) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Name the device (at most 80 characters).", "NAME_REQUIRED");
        }
        if (in.platform() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose ANDROID or IOS.", "PLATFORM_REQUIRED");
        Device d = new Device();
        d.setId(JavaUtils.genId());
        d.setOrganisationId(CurrentUser.organisationId());
        d.setMembershipId(CurrentUser.membershipId());
        d.setName(name);
        d.setPlatform(in.platform());
        d.setAppVersion(appVersion(in.appVersion()));
        d.setSessionId(RequestContext.current().sessionId());
        cs.save(d);
        cs.flush();
        takeSession(d, d.getSessionId());
        return view(d, names(List.of(d)));
    }

    /** The member's own devices; with {@code DEVICE_MANAGE}, every member's ({@code membershipId}: one member's). */
    public PagedResult<DeviceView> list(Pageable pageable, UUID membershipId, boolean includeRevoked) {
        boolean all = access.can("DEVICE_MANAGE");
        UUID only = all ? membershipId : CurrentUser.membershipId();
        Pagination<Device> pagination = new Pagination<>(Device.class, cs);
        PagedResult<Device> page = pagination.page(pageable, qb -> {
            qb.whereIsNull(Device._deletedAt);
            if (only != null) qb.andWhere(Device._membershipId, only);
            if (!includeRevoked) qb.andWhereIsNull(Device._revokedAt);
            if (!pageable.getSort().isSorted()) qb.orderByDesc(Device._createdAt).thenByAsc(Device._id);
        });
        Map<UUID, String> names = names(page.pageResult());
        return pagination.map(page, d -> view(d, names));
    }

    /**
     * Revokes a device (own, or any with {@code DEVICE_MANAGE}): its sign-in session ends (refresh tokens revoked, access
     * tokens refused from now on, see {@link #sessionRevoked}) and its open code blocks are closed. Revoking again
     * changes nothing.
     */
    @Transactional
    public DeviceView revoke(UUID id) {
        Device d = manageable(id);
        if (!d.isRevoked()) {
            OffsetDateTime now = AppTime.now();
            d.setRevokedAt(now);
            d.setRevokedBy(Auditor.current());
            cs.save(d);
            for (DeviceCodeBlock b : DeviceCodeBlock.query(cs.getEm()).where(DeviceCodeBlock._deviceId, d.getId())
                    .andWhereIsNull(DeviceCodeBlock._returnedAt).list()) {
                b.setReturnedAt(now);
                cs.save(b);
            }
            cs.flush();
            int ended = 0;
            if (d.getSessionId() != null) {
                // checked on every request, in whatever organisation the session is now
                cs.sql("""
                                INSERT INTO revoked_session (session_id, organisation_id, device_id, revoked_at, revoked_by)
                                VALUES (:session, :org, :device, now(), :by) ON CONFLICT (session_id) DO NOTHING""")
                        .param("session", d.getSessionId())
                        .param("org", d.getOrganisationId())
                        .param("device", d.getId())
                        .param("by", Auditor.current())
                        .update();
                ended = tokens.revokeFamily(d.getSessionId());
            }
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("name", d.getName());
            details.put("membershipId", d.getMembershipId().toString());
            details.put("sessionEnded", ended > 0);
            audit.record(CurrentUser.organisationId(), CurrentUser.id(), "DEVICE_REVOKED", "device", d.getId(), details);
        }
        return view(d, names(List.of(d)));
    }

    // ---- the device sending this request

    /**
     * Null when the device may go on; {@value #DEVICE_REVOKED} once revoked; {@value #DEVICE_UNKNOWN} when it is not a
     * device of the signed-in member (another member's or organisation's, or none).
     */
    public String denialFor(UUID deviceId) {
        if (deviceId == null || RequestContext.find().map(RequestContext::isSupport).orElse(true)) return DEVICE_UNKNOWN;
        Device d = cs.findById(Device.class, deviceId).orElse(null);
        if (d == null || d.getDeletedAt() != null || !d.getMembershipId().equals(CurrentUser.membershipId())) return DEVICE_UNKNOWN;
        return d.isRevoked() ? DEVICE_REVOKED : null;
    }

    /** The signed-in member's device, usable (401 {@code DEVICE_UNKNOWN}, {@code DEVICE_REVOKED}); the row is locked. */
    @Transactional
    public Device own(UUID deviceId) {
        String denial = denialFor(deviceId);
        if (denial != null) throw deviceDenied(denial);
        Device d = cs.getById(Device.class, deviceId);
        cs.getEm().refresh(d, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        if (d.isRevoked()) throw deviceDenied(DEVICE_REVOKED);
        return d;
    }

    /**
     * Records the app version the device now runs (sent with each request) and, once its session has ended (it signed
     * in again), the session it is on now, so revoking it ends the session it is really on. A device never leaves a
     * live session for another: a second sign-in naming the device cannot pull it away from revocation.
     */
    @Transactional
    public void seen(Device d, String appVersion) {
        if (appVersion != null && SyncRules.validVersion(appVersion) && !appVersion.trim().equals(d.getAppVersion())) {
            d.setAppVersion(appVersion.trim());
            cs.save(d);
        }
        UUID session = RequestContext.find().map(RequestContext::sessionId).orElse(null);
        if (session != null && !session.equals(d.getSessionId()) && !tokens.familyActive(d.getSessionId())) {
            takeSession(d, session);
        }
    }

    /**
     * Puts the device on the session; any other device of the organisation on it gives it up (one device per session,
     * so revoking a stale entry never signs out the phone in use). SQL only: bookkeeping, no version, no audit row.
     */
    private void takeSession(Device d, UUID session) {
        if (session == null) return;
        cs.sql("UPDATE device SET session_id = NULL WHERE session_id = :session AND id <> :device AND revoked_at IS NULL")
                .param("session", session)
                .param("device", d.getId())
                .update();
        cs.sql("UPDATE device SET session_id = :session WHERE id = :device")
                .param("session", session)
                .param("device", d.getId())
                .update();
        d.setSessionId(session);
    }

    /**
     * Whether this sign-in session belonged to a revoked device: its access tokens are refused at once (its refresh
     * tokens were revoked with the device), in any organisation, whether or not the request names the device.
     */
    public boolean sessionRevoked(UUID sessionId) {
        if (sessionId == null) return false;
        return cs.sql("SELECT count(*) FROM revoked_session WHERE session_id = :session").param("session", sessionId)
                .scalar(Long.class) > 0;
    }

    public static ApiError deviceDenied(String code) {
        return new ApiError(HttpStatus.UNAUTHORIZED, DEVICE_REVOKED.equals(code)
                ? "This device was revoked. Sign in on a registered device." : "This device is not registered to you.", code);
    }

    // ---- code blocks

    /**
     * Reserves code numbers for the device's offline registrations of this category (and branch). 409
     * {@code TOO_MANY_BLOCKS} past {@value SyncRules#MAX_OPEN_BLOCKS} open blocks; 400 {@code BLOCK_SIZE_INVALID}.
     */
    @Transactional
    public BlockView reserve(UUID deviceId, NewBlock in) {
        Device d = own(deviceId);
        int size = in.size() == null ? SyncRules.DEFAULT_BLOCK : in.size();
        if (size < 1 || size > SyncRules.MAX_BLOCK) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "A block holds 1 to " + SyncRules.MAX_BLOCK + " numbers.", "BLOCK_SIZE_INVALID");
        }
        OffsetDateTime now = AppTime.now();
        long open = DeviceCodeBlock.query(cs.getEm()).where(DeviceCodeBlock._deviceId, d.getId())
                .andWhereIsNull(DeviceCodeBlock._returnedAt).andWhere(DeviceCodeBlock._expiresAt, ">", now).count();
        if (open >= SyncRules.MAX_OPEN_BLOCKS) {
            throw new ApiError(HttpStatus.CONFLICT, "This device holds " + open + " open blocks: return some first.", "TOO_MANY_BLOCKS");
        }
        AssetCodeService.Reserved r = assets.reserveCodes(in.categoryId(), in.branchId(), size);
        DeviceCodeBlock b = new DeviceCodeBlock();
        b.setId(JavaUtils.genId());
        b.setOrganisationId(CurrentUser.organisationId());
        b.setDeviceId(d.getId());
        b.setScopeKey(r.scopeKey());
        b.setCounterName(r.counterName());
        b.setPrefix(r.prefix());
        b.setSuffix(r.suffix());
        b.setWidth(r.width());
        b.setRangeFrom(r.from());
        b.setRangeTo(r.to());
        b.setUsedUpTo(r.from() - 1);
        b.setExpiresAt(now.plus(SyncRules.BLOCK_LIFETIME));
        cs.save(b);
        cs.flush();
        return view(b, false);
    }

    /**
     * Returns the unused numbers of a block: no more codes are taken from it. When nothing else drew on the counter
     * since, the numbers go back to it. 404 {@code BLOCK_NOT_FOUND}; returning again changes nothing.
     */
    @Transactional
    public BlockView returnBlock(UUID deviceId, UUID blockId, BlockReturn in) {
        Device d = own(deviceId);
        DeviceCodeBlock b = block(d, blockId);
        if (b.getReturnedAt() != null) return view(b, false);
        if (in != null && in.usedUpTo() != null) {
            b.setUsedUpTo(Math.clamp(Math.max(b.getUsedUpTo(), in.usedUpTo()), b.getRangeFrom() - 1, b.getRangeTo()));
        }
        b.setReturnedAt(AppTime.now());
        cs.save(b);
        cs.flush();
        boolean reused = assets.releaseCodes(b.getCounterName(), b.getRangeTo(), b.getUsedUpTo());
        return view(b, reused);
    }

    /**
     * The number of {@code code} in one of the device's open blocks, after checking it belongs there; 400
     * {@code CODE_BLOCK_INVALID} when the block is unknown, returned or expired, or the code is not one of its own.
     */
    @Transactional
    public long useCode(Device d, UUID blockId, String code) {
        DeviceCodeBlock b;
        try {
            b = block(d, blockId);
        } catch (ApiError e) {
            throw blockInvalid("This code block is not one of the device's.");
        }
        // a code made before the block was returned or expired still counts: the device was offline
        Long n = SyncRules.blockNumber(code, b.getPrefix(), b.getSuffix(), b.getWidth());
        if (n == null || n < b.getRangeFrom() || n > b.getRangeTo()) throw blockInvalid("The code " + code + " is not from this block.");
        // plain SQL: bookkeeping of every offline code, not a change anyone audits
        cs.sql("UPDATE device_code_block SET used_up_to = GREATEST(used_up_to, :n) WHERE id = :block")
                .param("n", n)
                .param("block", b.getId())
                .update();
        return n;
    }

    // ---- helpers

    private DeviceCodeBlock block(Device d, UUID blockId) {
        DeviceCodeBlock b = blockId == null ? null : cs.findById(DeviceCodeBlock.class, blockId).orElse(null);
        if (b == null || b.getDeletedAt() != null || !b.getDeviceId().equals(d.getId())) {
            throw new ApiError(HttpStatus.NOT_FOUND, "Code block not found", "BLOCK_NOT_FOUND");
        }
        return b;
    }

    private Device manageable(UUID id) {
        Device d = id == null ? null : cs.findById(Device.class, id).orElse(null);
        if (d == null || d.getDeletedAt() != null
                || (!d.getMembershipId().equals(CurrentUser.membershipId()) && !access.can("DEVICE_MANAGE"))) {
            throw new ApiError(HttpStatus.NOT_FOUND, "Device not found", "DEVICE_NOT_FOUND");
        }
        return d;
    }

    private static void requireMember() {
        if (RequestContext.current().isSupport()) {
            throw new ApiError(HttpStatus.FORBIDDEN, "Not available in a support session.", "NOT_IN_SUPPORT_SESSION");
        }
    }

    static String appVersion(String version) {
        if (!SyncRules.validVersion(version)) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Send the app's version, e.g. 1.4.2.", "APP_VERSION_INVALID");
        }
        return version.trim();
    }

    private static ApiError blockInvalid(String message) {
        return new ApiError(HttpStatus.BAD_REQUEST, message, "CODE_BLOCK_INVALID");
    }

    private Map<UUID, String> names(List<Device> devices) {
        Set<UUID> ids = new HashSet<>();
        devices.forEach(d -> ids.add(d.getMembershipId()));
        return ids.isEmpty() ? Map.of() : access.memberNames(ids);
    }

    private static DeviceView view(Device d, Map<UUID, String> names) {
        return new DeviceView(d.getId(), d.getMembershipId(), names.get(d.getMembershipId()), d.getName(), d.getPlatform(),
                d.getAppVersion(), d.getLastSyncAt(), d.getRevokedAt(), d.getRevokedBy(), d.getCreatedAt(), d.getVersion());
    }

    static BlockView view(DeviceCodeBlock b, boolean reused) {
        return new BlockView(b.getId(), b.getDeviceId(), b.getScopeKey(), b.getCounterName(), b.getPrefix(), b.getSuffix(),
                b.getWidth(), b.getRangeFrom(), b.getRangeTo(), b.getUsedUpTo(), b.getExpiresAt(), b.getReturnedAt(), reused,
                b.getVersion());
    }
}
