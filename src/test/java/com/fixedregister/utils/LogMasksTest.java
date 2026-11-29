package com.fixedregister.utils;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LogMasksTest {
    @Test
    void masksAddressesAndLineBreaks() {
        assertThat(LogMasks.email("jane.doe@example.com")).isEqualTo("j***@example.com");
        assertThat(LogMasks.email("nonsense")).isEqualTo("***");
        assertThat(LogMasks.emails(new String[]{"a@x.test", "bob@y.test"})).isEqualTo("[a***@x.test, b***@y.test]");
        assertThat(LogMasks.safe("550 <jane.doe@example.com> unknown\r\nFAKE ERROR"))
                .isEqualTo("550 <j***@example.com> unknown??FAKE ERROR");
        assertThat(LogMasks.safe("for o'brien@x.test and jöhn@y.test")).isEqualTo("for o***@x.test and j***@y.test");
        assertThat(LogMasks.safe("/x?email=jane%40example.com")).isEqualTo("/x?email=j***%40example.com");
    }
}
