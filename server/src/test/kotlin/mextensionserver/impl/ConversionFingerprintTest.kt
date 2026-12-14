package mextensionserver.impl

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ConversionFingerprintTest {
    @Test
    fun `a changed converter class changes the cache key`() {
        val before =
            ConversionFingerprint.digest(
                listOf(
                    "mextensionserver/util/BytecodeEditor.class" to byteArrayOf(1, 2, 3),
                    "mextensionserver/util/PackageTools.class" to byteArrayOf(4, 5, 6),
                ),
            )
        val after =
            ConversionFingerprint.digest(
                listOf(
                    "mextensionserver/util/BytecodeEditor.class" to byteArrayOf(1, 2, 3),
                    // The same class after a fix: a new key, so every APK is
                    // converted again instead of reusing the old JAR.
                    "mextensionserver/util/PackageTools.class" to byteArrayOf(4, 5, 7),
                ),
            )

        assertNotEquals(before, after)
    }

    @Test
    fun `the key ignores entry order but not names`() {
        val entries =
            listOf(
                "mextensionserver/util/BytecodeEditor.class" to byteArrayOf(1, 2, 3),
                "mextensionserver/util/PackageTools.class" to byteArrayOf(4, 5, 6),
            )
        assertEquals(ConversionFingerprint.digest(entries), ConversionFingerprint.digest(entries.reversed()))
        assertNotEquals(
            ConversionFingerprint.digest(entries),
            ConversionFingerprint.digest(
                listOf(
                    "mextensionserver/util/PackageTools.class" to byteArrayOf(1, 2, 3),
                    "mextensionserver/util/BytecodeEditor.class" to byteArrayOf(4, 5, 6),
                ),
            ),
        )
    }

    @Test
    fun `the running converter produces a stable key`() {
        val first = ConversionFingerprint.value
        assertEquals(first, ConversionFingerprint.value)
        assertTrue(first.isNotBlank())
        // A development build fingerprints its class directory; a release jar
        // fingerprints its archive. Either way it must not silently become the
        // build revision unless the code source cannot be read at all.
        assertEquals(16, first.length, "unexpected fallback key: $first")
    }
}
