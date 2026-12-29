package com.github.kr328.clash.service.widget

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class WidgetFormattingTest {
    @Test fun decodesAllCounterScales() {
        for (scale in 0..3) {
            val packed = (scale.toLong() shl 30) or 123
            assertEquals(listOf(123L, 1259L, 1289748L, 1320702443L)[scale], WidgetFormatting.unpack(packed))
        }
    }
    @Test fun separatesUnsignedUploadAndDownloadHalves() {
        val traffic = (0xc0000002L shl 32) or 0x80000003L
        assertEquals(21474836L, WidgetFormatting.upload(traffic))
        assertEquals(31457L, WidgetFormatting.download(traffic))
    }
    @Test fun masksSignExtensionAndSupportsLargestCounter() {
        assertEquals((0x3fffffffL shl 30) / 100L, WidgetFormatting.unpack(-1))
        assertEquals(0, WidgetFormatting.download(0))
    }
    @Test fun matchesNativePackedExamples() {
        assertEquals(1024L, WidgetFormatting.unpack(1024))
        assertEquals(160L * 1024, WidgetFormatting.unpack(0x40000000L or 16000))
        assertEquals(1572864L, WidgetFormatting.unpack(0x80000000L or 150))
        assertEquals(2L shl 30, WidgetFormatting.unpack(0xc0000000L or 200))
    }
    @Test fun formatsZeroAndUnitBoundaries() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            assertEquals("0 B", WidgetFormatting.bytes(-4))
            assertEquals("1023 B", WidgetFormatting.bytes(1023))
            assertEquals("1.0 KB", WidgetFormatting.bytes(1024))
            assertEquals("1.5 MB", WidgetFormatting.bytes(1572864))
            assertEquals("1.0 GB/s", WidgetFormatting.rate(1L shl 30))
        } finally { Locale.setDefault(previous) }
    }
}
