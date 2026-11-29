package com.fixedregister.asset.application;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fixedregister.asset.domain.Asset;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What an asset search asks for; every part is optional and they all hold together (AND). Saved views store it as
 * JSON.
 * <ul>
 *   <li>{@code q}: in the name, code, tag code or description (ignoring case);</li>
 *   <li>{@code categoryId}, {@code branchId}, {@code locationId}: that one and everything below it;</li>
 *   <li>{@code statuses}, {@code conditions} (current condition): any of them;</li>
 *   <li>{@code acquiredFrom} / {@code acquiredTo}, {@code costMin} / {@code costMax}: inclusive ranges;</li>
 *   <li>{@code hasCode}, {@code hasPhoto}: with (true) or without (false);</li>
 *   <li>{@code attributes}: by field key of the sector's field definitions (so {@code sector} is required). A TEXT
 *   field takes text it contains; a number or DATE field {@code {"min": ..., "max": ...}}; a BOOLEAN field
 *   true or false; a SELECT or MULTI_SELECT field a list of options, any of which matches.</li>
 * </ul>
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record AssetFilter(String q, String sector, UUID categoryId, UUID branchId, UUID locationId,
                          UUID custodianMembershipId, List<Asset.Status> statuses, List<Asset.Condition> conditions,
                          LocalDate acquiredFrom, LocalDate acquiredTo, BigDecimal costMin, BigDecimal costMax,
                          Boolean hasCode, Boolean hasPhoto, Map<String, JsonNode> attributes) {

    public static AssetFilter none() {
        return new AssetFilter(null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
    }
}
