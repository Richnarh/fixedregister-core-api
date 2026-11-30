package com.pointregister.asset.application;

import com.pointregister.exception.ApiError;
import com.pointregister.media.domain.Media;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Which rules cover an event and whether its locked files meet them. No Spring, no database. */
class EvidenceRulesTest {
    static final OffsetDateTime T0 = OffsetDateTime.parse("2026-11-01T08:00:00Z");
    static final OffsetDateTime LATER = T0.plusDays(3);
    static final EvidenceRules.Rule PHOTO_ON_REGISTER = rule(null, null, "REGISTERED", Media.Kind.PHOTO, 1, T0);
    static final EvidenceRules.Rule ICT_DOCS = rule("EDUCATION", "c2", "REGISTERED", Media.Kind.DOCUMENT, 1, T0);
    static final EvidenceRules.Rule TWO_FILES_ON_EDIT = rule("GENERAL_BUSINESS", null, "UPDATED", null, 2, T0);

    static EvidenceRules.Rule rule(String sector, String path, String type, Media.Kind kind, int min, OffsetDateTime since) {
        return new EvidenceRules.Rule(UUID.randomUUID(), sector, path, type, kind, min, null, since);
    }

    @Test
    void aRuleCoversItsEventTypeSectorAndCategorySubtree() {
        assertThat(EvidenceRules.applies(PHOTO_ON_REGISTER, "EDUCATION", "c1", "REGISTERED", LATER)).isTrue();
        assertThat(EvidenceRules.applies(PHOTO_ON_REGISTER, "EDUCATION", "c1", "UPDATED", LATER)).isFalse();
        assertThat(EvidenceRules.applies(ICT_DOCS, "EDUCATION", "c2", "REGISTERED", LATER)).isTrue();
        assertThat(EvidenceRules.applies(ICT_DOCS, "EDUCATION", "c2.c7", "REGISTERED", LATER)).isTrue();
        assertThat(EvidenceRules.applies(ICT_DOCS, "EDUCATION", "c20", "REGISTERED", LATER)).isFalse();
        assertThat(EvidenceRules.applies(ICT_DOCS, "GENERAL_BUSINESS", "c2", "REGISTERED", LATER)).isFalse();
        // an asset without a category is covered only by rules for every category
        assertThat(EvidenceRules.applies(ICT_DOCS, "EDUCATION", null, "REGISTERED", LATER)).isFalse();
        assertThat(EvidenceRules.applies(PHOTO_ON_REGISTER, "EDUCATION", null, "REGISTERED", LATER)).isTrue();
    }

    @Test
    void aRuleCoversOnlyEventsFromItsCreationOn() {
        assertThat(EvidenceRules.applies(PHOTO_ON_REGISTER, "EDUCATION", "c1", "REGISTERED", T0.minusSeconds(1))).isFalse();
        assertThat(EvidenceRules.applies(PHOTO_ON_REGISTER, "EDUCATION", "c1", "REGISTERED", T0)).isTrue();
        assertThat(EvidenceRules.check(List.of(PHOTO_ON_REGISTER), "EDUCATION", "c1", "REGISTERED", T0.minusDays(1), List.of())).isEmpty();
        // no creation time recorded: it covers everything
        assertThat(EvidenceRules.applies(rule(null, null, "REGISTERED", null, 1, null), "X", null, "REGISTERED", T0.minusYears(5))).isTrue();
    }

    @Test
    void lockedFilesCountByKindOrAll() {
        List<EvidenceRules.Rule> rules = List.of(PHOTO_ON_REGISTER, ICT_DOCS, TWO_FILES_ON_EDIT);
        List<EvidenceRules.Check> registered = EvidenceRules.check(rules, "EDUCATION", "c2.c7", "REGISTERED", LATER,
                List.of(Media.Kind.PHOTO, Media.Kind.PHOTO));
        // two rules on one event, one met and one not: each holds on its own
        assertThat(registered).hasSize(2);
        assertThat(registered.get(0).met()).isTrue();
        assertThat(registered.get(0).have()).isEqualTo(2);
        assertThat(registered.get(1).met()).isFalse();
        assertThat(registered.get(1).have()).isZero();
        List<EvidenceRules.Check> edited = EvidenceRules.check(rules, "GENERAL_BUSINESS", "c9", "UPDATED", LATER,
                List.of(Media.Kind.PHOTO, Media.Kind.DOCUMENT));
        assertThat(edited).singleElement().satisfies(c -> {
            assertThat(c.kind()).isNull();
            assertThat(c.have()).isEqualTo(2);
            assertThat(c.met()).isTrue();
        });
        assertThat(EvidenceRules.check(rules, "EDUCATION", "c1", "UPDATED", LATER, List.of())).isEmpty();
    }

    @Test
    void anAnyKindRuleCountsTheFilesThatAlsoMeetAKindRule() {
        EvidenceRules.Rule onePhoto = rule(null, null, "REGISTERED", Media.Kind.PHOTO, 1, T0);
        EvidenceRules.Rule twoFiles = rule(null, null, "REGISTERED", null, 2, T0);
        List<EvidenceRules.Check> one = EvidenceRules.check(List.of(onePhoto, twoFiles), "S", "c1", "REGISTERED", LATER,
                List.of(Media.Kind.PHOTO));
        assertThat(one).extracting(EvidenceRules.Check::met).containsExactly(true, false);
        List<EvidenceRules.Check> two = EvidenceRules.check(List.of(onePhoto, twoFiles), "S", "c1", "REGISTERED", LATER,
                List.of(Media.Kind.PHOTO, Media.Kind.VIDEO));
        assertThat(two).extracting(EvidenceRules.Check::met).containsExactly(true, true);
    }

    @Test
    void onlyEventsARuleCanNameAreEligible() {
        assertThat(EvidenceRules.eligible("REGISTERED")).isTrue();
        assertThat(EvidenceRules.eligible("UPDATED")).isTrue();
        assertThat(EvidenceRules.eligible("MEDIA_ATTACHED")).isFalse();
        assertThat(EvidenceRules.eligible("MEDIA_LOCKED")).isFalse();
        // Phase 3 workflow events
        assertThat(EvidenceRules.eligible("ASSIGNED")).isTrue();
        assertThat(EvidenceRules.eligible("DAMAGE_REPORTED")).isTrue();
        assertThat(EvidenceRules.eligible("DISPOSED")).isTrue();
        assertThat(EvidenceRules.eligible("STOCKTAKE_COUNTED")).isFalse();
        // every type a rule names is one the ledger writes
        for (String t : EvidenceRules.EVENT_TYPES) {
            assertThat(com.pointregister.asset.domain.AssetEventType.of(t)).as(t).isNotNull();
        }
    }

    @Test
    void rulesNameKnownEventsAndSensibleCounts() {
        assertThat(EvidenceRules.eventType(" registered ")).isEqualTo("REGISTERED");
        assertThatThrownBy(() -> EvidenceRules.eventType("MEDIA_ATTACHED")).isInstanceOf(ApiError.class).hasMessageContaining("REGISTERED");
        assertThatThrownBy(() -> EvidenceRules.eventType(null)).isInstanceOf(ApiError.class);
        assertThat(EvidenceRules.minCount(null)).isEqualTo(1);
        assertThat(EvidenceRules.minCount(3)).isEqualTo(3);
        assertThatThrownBy(() -> EvidenceRules.minCount(0)).isInstanceOf(ApiError.class);
        assertThatThrownBy(() -> EvidenceRules.minCount(11)).isInstanceOf(ApiError.class);
        assertThat(EvidenceService.description("  ")).isNull();
        assertThatThrownBy(() -> EvidenceService.description("x".repeat(201))).isInstanceOf(ApiError.class);
    }
}
