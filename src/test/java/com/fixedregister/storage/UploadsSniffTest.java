package com.fixedregister.storage;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/** File signatures and checksums of confirmed uploads. No storage, no Spring. */
class UploadsSniffTest {

    private static byte[] isoMedia(String brand) {
        byte[] b = new byte[16];
        b[3] = 0x18;
        System.arraycopy("ftyp".getBytes(StandardCharsets.US_ASCII), 0, b, 4, 4);
        System.arraycopy(brand.getBytes(StandardCharsets.US_ASCII), 0, b, 8, 4);
        return b;
    }

    @Test
    void typesAreKnownByTheirFirstBytes() {
        assertThat(Uploads.sniff(new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A})).isEqualTo("image/png");
        assertThat(Uploads.sniff(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0})).isEqualTo("image/jpeg");
        assertThat(Uploads.sniff("%PDF-1.7".getBytes(StandardCharsets.US_ASCII))).isEqualTo("application/pdf");
        assertThat(Uploads.sniff("RIFF\0\0\0\0WEBPVP8 ".getBytes(StandardCharsets.US_ASCII))).isEqualTo("image/webp");
        assertThat(Uploads.sniff(isoMedia("heic"))).isEqualTo("image/heic");
        assertThat(Uploads.sniff(isoMedia("mif1"))).isEqualTo("image/heic");
        assertThat(Uploads.sniff(isoMedia("isom"))).isEqualTo("video/mp4");
        assertThat(Uploads.sniff(isoMedia("mp42"))).isEqualTo("video/mp4");
        assertThat(Uploads.sniff(isoMedia("qt  "))).isEqualTo("video/quicktime");
    }

    @Test
    void anythingElseIsUnknown() {
        assertThat(Uploads.sniff(new byte[0])).isNull();
        assertThat(Uploads.sniff("MZ\u0090\0".getBytes(StandardCharsets.ISO_8859_1))).isNull();
        assertThat(Uploads.sniff("RIFF\0\0\0\0WAVEfmt ".getBytes(StandardCharsets.US_ASCII))).isNull();
        assertThat(Uploads.sniff(isoMedia("3gp4"))).isNull();
        assertThat(Uploads.sniff("GIF89a".getBytes(StandardCharsets.US_ASCII))).isNull();
    }

    @Test
    void eachAreaListsOnlyItsOwnTypes() {
        // the logo and verification areas did not start accepting videos or HEIC with the new signatures
        assertThat(Uploads.IMAGE_TYPES).containsOnlyKeys("image/png", "image/jpeg");
        assertThat(Uploads.DOCUMENT_TYPES).containsOnlyKeys("image/png", "image/jpeg", "application/pdf");
        assertThat(Uploads.PHOTO_TYPES).containsOnlyKeys("image/png", "image/jpeg", "image/webp", "image/heic");
        assertThat(Uploads.VIDEO_TYPES).containsOnlyKeys("video/mp4", "video/quicktime");
    }

    @Test
    void everyConfirmGetsANewFinalKey() {
        // an upload link can be used again for minutes: confirming the same upload key twice must never land on the
        // file the first confirm produced (it may be in use, even locked as evidence)
        java.util.UUID orgId = java.util.UUID.randomUUID();
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
        ObjectStorage storage = org.mockito.Mockito.mock(ObjectStorage.class);
        String incoming = Uploads.prefix(orgId, "media") + "incoming/" + java.util.UUID.randomUUID() + ".png";
        org.mockito.Mockito.when(storage.size(ObjectStorage.Bucket.PRIVATE, incoming)).thenReturn(java.util.Optional.of((long) png.length));
        org.mockito.Mockito.when(storage.get(ObjectStorage.Bucket.PRIVATE, incoming))
                .thenReturn(java.util.Optional.of(new ObjectStorage.StoredObject(png, "image/png", png.length)));
        Uploads uploads = new Uploads(storage);

        Uploads.Confirmed first = uploads.confirmFile(orgId, "media", incoming, 1024, Uploads.PHOTO_TYPES.keySet());
        Uploads.Confirmed second = uploads.confirmFile(orgId, "media", incoming, 1024, Uploads.PHOTO_TYPES.keySet());
        assertThat(first.key()).isNotEqualTo(second.key()).startsWith(Uploads.prefix(orgId, "media")).endsWith(".png")
                .doesNotContain("/incoming/");
        assertThat(Uploads.isConfirmedKey(orgId, "media", first.key())).isTrue();
        assertThat(first.size()).isEqualTo(png.length);
        assertThat(first.contentType()).isEqualTo("image/png");
        // another organisation's upload key is not found
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> uploads.confirmFile(java.util.UUID.randomUUID(), "media", incoming, 1024,
                Uploads.PHOTO_TYPES.keySet())).hasFieldOrPropertyWithValue("status", org.springframework.http.HttpStatus.NOT_FOUND);
    }

    @Test
    void theChecksumIsSha256InHex() {
        assertThat(Uploads.sha256Hex("abc".getBytes(StandardCharsets.US_ASCII)))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }
}
