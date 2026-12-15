package org.crdroid.memorycenter.ui

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class FormattersTest {
    @Test
    fun `formats bytes and relative timestamps deterministically`() {
        assertThat(Formatters.formatBytes(2L * 1024L * 1024L * 1024L)).isEqualTo("2.00 GB")
        assertThat(Formatters.formatBytes(512L * 1024L * 1024L)).isEqualTo("512 MB")
        assertThat(Formatters.formatKb(4096L)).isEqualTo("4 MB")
        assertThat(Formatters.formatRelativeTime(0L, 1_000_000L)).isEqualTo("Never opened")
        assertThat(Formatters.formatRelativeTime(1_000_000L - 3600_000L, 1_000_000L + 3600_000L)).isEqualTo("2h ago")
    }
}
