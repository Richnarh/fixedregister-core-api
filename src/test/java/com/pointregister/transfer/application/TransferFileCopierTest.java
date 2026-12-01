package com.pointregister.transfer.application;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class TransferFileCopierTest {

    @Test
    void failedCopiesWaitLongerEachTimeUpToSixHours() {
        assertThat(TransferFileCopier.backoffMinutes(1)).isEqualTo(1);
        assertThat(TransferFileCopier.backoffMinutes(2)).isEqualTo(2);
        assertThat(TransferFileCopier.backoffMinutes(5)).isEqualTo(16);
        assertThat(TransferFileCopier.backoffMinutes(9)).isEqualTo(256);
        assertThat(TransferFileCopier.backoffMinutes(10)).isEqualTo(360);
        assertThat(TransferFileCopier.backoffMinutes(40)).isEqualTo(360);
        assertThat(TransferFileCopier.MAX_ATTEMPTS).isEqualTo(10);
    }

    @Test
    void theCopyIsNamedAfterTheTransfersFileSoASecondRunWritesTheSameKey() {
        UUID file = UUID.fromString("0190a1b2-0000-7000-8000-000000000001");
        assertThat(TransferFileCopier.copyName(file, "org/x/media/abc.JPG")).isEqualTo("transfer-" + file + ".jpg");
        assertThat(TransferFileCopier.copyName(file, "org/x/media/abc")).isEqualTo("transfer-" + file);
        assertThat(TransferFileCopier.copyName(file, "org/x.y/media/abc")).isEqualTo("transfer-" + file);
        assertThat(TransferFileCopier.copyName(file, "org/x/media/a.p<d>f")).isEqualTo("transfer-" + file);
        assertThat(TransferFileCopier.copyName(file, null)).isEqualTo("transfer-" + file);
    }

    @Test
    void theChecksumIsTheHexSha256OfTheBytes() {
        assertThat(TransferFileCopier.sha256("abc".getBytes(StandardCharsets.UTF_8)))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }
}
