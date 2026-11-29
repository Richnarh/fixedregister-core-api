package com.fixedregister.asset.application;

import com.fixedregister.exception.ApiError;
import com.fixedregister.media.domain.Media;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Which rules cover an event and whether its locked files meet them. No Spring, no database. */
class EvidenceRulesTest {
    static final EvidenceRules.Rule PHOTO_ON_REGISTER = new EvidenceRules.Rule(UUID.randomUUID(), null, null, "REGISTERED",
            Media.Kind.PHOTO, 1, "A photo of every new asset");
    static final EvidenceRules.Rule ICT_DOCS = new EvidenceRules.Rule(UUID.randomUUID(), "EDUCATION", "c2", "REGISTERED",
            Media.Kind.DOCUMENT, 1, "The invoice of ICT equipment");
    static final EvidenceRules.Rule TWO_FILES_ON_EDIT = new EvidenceRules.Rule(UUID.randomUUID(), "GENERAL_BUSINESS", null, "UPDATED",
            null, 2, null);

    @Test
    void aRuleCoversItsEventTypeSectorAndCategorySubtree() {
        assertThat(EvidenceRules.applies(PHOTO_ON_REGISTER, "EDUCATION", "c1", "REGISTERED")).isTrue();
        assertThat(EvidenceRules.applies(PHOTO_ON_REGISTER, "EDUCATION", "c1", "UPDATED")).isFalse();
        assertThat(EvidenceRules.applies(ICT_DOCS, "EDUCATION", "c2", "REGISTERED")).isTrue();
        assertThat(EvidenceRules.applies(ICT_DOCS, "EDUCATION", "c2.c7", "REGISTERED")).isTrue();
        assertThat(EvidenceRules.applies(ICT_DOCS, "EDUCATION", "c20", "REGISTERED")).isFalse();
        assertThat(EvidenceRules.applies(ICT_DOCS, "GENERAL_BUSINESS", "c2", "REGISTERED")).isFalse();
        assertThat(EvidenceRules.applies(ICT_DOCS, "EDUCATION", null, "REGISTERED")).isFalse();
    }

    @Test
    void lockedFilesCountByKindOrAll() {
        List<EvidenceRules.Rule> rules = List.of(PHOTO_ON_REGISTER, ICT_DOCS, TWO_FILES_ON_EDIT);
        List<EvidenceRules.Check> registered = EvidenceRules.check(rules, "EDUCATION", "c2.c7", "REGISTERED",
                List.of(Media.Kind.PHOTO, Media.Kind.PHOTO));
        assertThat(registered).hasSize(2);
        assertThat(registered.get(0).met()).isTrue();
        assertThat(registered.get(0).have()).isEqualTo(2);
        assertThat(registered.get(1).met()).isFalse();
        assertThat(registered.get(1).have()).isZero();
        List<EvidenceRules.Check> edited = EvidenceRules.check(rules, "GENERAL_BUSINESS", "c9", "UPDATED",
                List.of(Media.Kind.PHOTO, Media.Kind.DOCUMENT));
        assertThat(edited).singleElement().satisfies(c -> {
            assertThat(c.kind()).isNull();
            assertThat(c.have()).isEqualTo(2);
            assertThat(c.met()).isTrue();
        });
        assertThat(EvidenceRules.check(rules, "EDUCATION", "c1", "UPDATED", List.of())).isEmpty();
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
    }
}
