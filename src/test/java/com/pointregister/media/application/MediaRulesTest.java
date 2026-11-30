package com.pointregister.media.application;

import com.pointregister.media.domain.Media;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MediaRulesTest {

    @Test
    void eachKindHasItsTypesAndLimit() {
        assertThat(MediaRules.types(Media.Kind.PHOTO)).containsKeys("image/jpeg", "image/heic").doesNotContainKey("video/mp4");
        assertThat(MediaRules.types(Media.Kind.VIDEO)).containsOnlyKeys("video/mp4", "video/quicktime");
        assertThat(MediaRules.types(Media.Kind.DOCUMENT)).containsKey("application/pdf");
        assertThat(MediaRules.maxBytes(Media.Kind.VIDEO)).isGreaterThan(MediaRules.maxBytes(Media.Kind.PHOTO));
    }

    @Test
    void checksums() {
        assertThat(MediaRules.checksum(null)).isNull();
        assertThat(MediaRules.checksum(" ")).isNull();
        assertThat(MediaRules.checksum(" " + "AB".repeat(32) + " ")).isEqualTo("ab".repeat(32));
        assertThatThrownBy(() -> MediaRules.checksum("ab")).hasFieldOrPropertyWithValue("details", "CHECKSUM_INVALID");
        assertThatThrownBy(() -> MediaRules.checksum("g".repeat(64))).hasFieldOrPropertyWithValue("details", "CHECKSUM_INVALID");
    }

    @Test
    void fileNamesLoseTheirFoldersAndHiddenCharacters() {
        assertThat(MediaRules.fileName("C:\\Users\\me\\Pictures\\desk.jpg")).isEqualTo("desk.jpg");
        assertThat(MediaRules.fileName("../../etc/passwd")).isEqualTo("passwd");
        assertThat(MediaRules.fileName("re\u0000port\n.pdf")).isEqualTo("report.pdf");
        assertThat(MediaRules.fileName("folder/")).isNull();
        assertThat(MediaRules.fileName(null)).isNull();
        assertThat(MediaRules.fileName("x".repeat(250) + ".pdf")).hasSize(200).endsWith(".pdf");
        // a right-to-left override would make "invoice<RLO>fdp.exe" read as "invoiceexe.pdf"
        assertThat(MediaRules.fileName("invoice\u202Efdp.exe")).isEqualTo("invoicefdp.exe");
        assertThat(MediaRules.fileName("a\u0085b\u200Bc.png")).isEqualTo("abc.png");
        // cut by characters, never inside a surrogate pair
        String camera = new String(Character.toChars(0x1F4F7));
        String cut = MediaRules.fileName(camera.repeat(250) + ".jpg");
        assertThat(cut.codePointCount(0, cut.length())).isEqualTo(200);
        assertThat(Character.isLowSurrogate(cut.charAt(0))).isFalse();
    }
}
