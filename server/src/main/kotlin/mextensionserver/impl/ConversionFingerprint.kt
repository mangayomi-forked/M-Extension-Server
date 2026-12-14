package mextensionserver.impl

import io.github.oshai.kotlinlogging.KotlinLogging
import mextensionserver.BuildConfig
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * Identifies the code that turns an APK into a loadable extension JAR.
 *
 * The converted-JAR cache is keyed by this value. It used to be keyed by the
 * release revision, which the published builds always carried as `r1`, so a
 * conversion made by an older engine was reused after an upgrade and kept its
 * old, broken classes: a fixed converter never ran for APKs that had already
 * been converted. Asking the converter itself for its identity means any change
 * to the conversion code changes the key, so an upgrade always converts again,
 * and there is no constant anybody has to remember to bump.
 *
 * [value] covers every class the server ships with, not only the conversion
 * classes: the converter's own code reaches into the exported Android shims and
 * its output depends on the dex2jar library, and both arrive in the same
 * artifact. Hashing classes alone keeps unrelated resources out.
 */
internal object ConversionFingerprint {
    private val logger = KotlinLogging.logger {}
    private const val LENGTH = 16

    /** Read on first use: only code that loads an extension ever needs it. */
    val value: String by lazy { compute() }

    /**
     * Fingerprint of [entries], given as entry name and content identity.
     * Public to the tests so they can prove that a changed converter changes
     * the result, whatever the release revision says.
     */
    internal fun digest(entries: Iterable<Pair<String, ByteArray>>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        entries
            .sortedBy { (name, _) -> name }
            .forEach { (name, identity) ->
                digest.update(name.toByteArray())
                digest.update(identity)
            }
        return digest
            .digest()
            .joinToString("") { byte -> "%02x".format(byte) }
            .take(LENGTH)
    }

    private fun compute(): String {
        val codeSource = codeSource()
        if (codeSource == null) {
            logger.warn { "Cannot fingerprint the converter; falling back to the build revision" }
            return BuildConfig.REVISION
        }
        return try {
            digest(if (codeSource.isDirectory) directoryIdentities(codeSource) else archiveIdentities(codeSource))
        } catch (error: Exception) {
            logger.warn(error) { "Cannot fingerprint the converter; falling back to the build revision" }
            BuildConfig.REVISION
        }
    }

    private fun codeSource(): File? =
        ConversionFingerprint::class.java.protectionDomain?.codeSource?.location?.toURI()?.let { location ->
            File(location).takeIf(File::exists)
        }

    /**
     * A directory of classes, as a development build has. The classes are small
     * and few there, so their content is hashed directly.
     */
    private fun directoryIdentities(root: File): List<Pair<String, ByteArray>> {
        val entries = mutableListOf<Pair<String, ByteArray>>()
        root
            .walkTopDown()
            .filter { it.isFile && it.name.endsWith(".class") }
            .forEach { file ->
                entries +=
                    file.relativeTo(root).invariantSeparatorsPath to file.readBytes()
            }
        return entries
    }

    /**
     * A shipped archive. Every entry already carries the CRC-32 and the size of
     * its uncompressed content in the archive index, which change with the
     * content and can be read without unpacking the class.
     */
    private fun archiveIdentities(archive: File): List<Pair<String, ByteArray>> {
        val entries = mutableListOf<Pair<String, ByteArray>>()
        ZipFile(archive).use { zip ->
            zip
                .entries()
                .asSequence()
                .filter { !it.isDirectory && it.name.endsWith(".class") }
                .forEach { entry ->
                    entries +=
                        entry.name to "${entry.size}:${entry.crc}".toByteArray()
                }
        }
        return entries
    }
}
