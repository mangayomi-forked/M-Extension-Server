package mextensionserver.util

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import android.content.pm.PackageInfo
import android.content.pm.Signature
import android.os.Bundle
import com.googlecode.d2j.Method
import com.googlecode.d2j.dex.Dex2jar
import com.googlecode.d2j.reader.MultiDexFileReader
import com.googlecode.d2j.reader.Op
import com.googlecode.d2j.visitors.DexClassVisitor
import com.googlecode.d2j.visitors.DexCodeVisitor
import com.googlecode.d2j.visitors.DexFileVisitor
import com.googlecode.d2j.visitors.DexMethodVisitor
import com.googlecode.dex2jar.tools.BaksmaliBaseDexExceptionHandler
import io.github.oshai.kotlinlogging.KotlinLogging
import net.dongliu.apk.parser.ApkFile
import net.dongliu.apk.parser.ApkParsers
import xyz.nulldev.androidcompat.pm.toPackageInfo
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.net.URLClassLoader
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object PackageTools {
    private val logger = KotlinLogging.logger {}

    const val EXTENSION_FEATURE = "tachiyomi.extension"
    const val METADATA_SOURCE_CLASS = "tachiyomi.extension.class"
    const val METADATA_SOURCE_FACTORY = "tachiyomi.extension.factory"
    const val METADATA_NSFW = "tachiyomi.extension.nsfw"
    const val LIB_VERSION_MIN = 1.3
    const val LIB_VERSION_MAX = 1.5

    /**
     * Convert dex to jar, a wrapper for the dex2jar library
     */
    fun dex2jar(
        dexFile: File,
        jarFile: File,
    ) {
        // adopted from com.googlecode.dex2jar.tools.Dex2jarCmd.doCommandLine
        // source at: https://github.com/DexPatcher/dex2jar/tree/v2.1-20190905-lanchon/dex-tools/src/main/java/com/googlecode/dex2jar/tools/Dex2jarCmd.java

        val jarFilePath = jarFile.toPath()
        val dexData = Files.readAllBytes(dexFile.toPath())
        val allocations = readAllocationTypes(dexData)
        val reader = MultiDexFileReader.open(dexData)
        val handler = BaksmaliBaseDexExceptionHandler()
        val translated = ByteArrayOutputStream()
        Dex2jar
            .from(reader)
            .withExceptionHandler(handler)
            .reUseReg(false)
            .topoLogicalSort()
            .skipDebug(true)
            .optimizeSynchronized(false)
            .printIR(false)
            .noCode(false)
            .skipExceptions(false)
            .dontSanitizeNames(true)
            .doTranslate(translated)
        writeTranslatedClasses(translated, jarFile)
        if (handler.hasException()) {
            val errorFile: Path =
                jarFilePath.parent.resolve("${dexFile.nameWithoutExtension}-error.txt")
            logger.error(
                """
                Detail Error Information in File $errorFile
                Please report this file to one of following link if possible (any one).
                https://sourceforge.net/p/dex2jar/tickets/
                https://bitbucket.org/pxb1988/dex2jar/issues
                https://github.com/pxb1988/dex2jar/issues
                dex2jar@googlegroups.com
                """.trimIndent(),
            )
            handler.dump(errorFile, emptyArray<String>())
        } else {
            BytecodeEditor.fixAndroidClasses(jarFilePath, allocations)
        }
    }

    /**
     * Reads the concrete type of every object allocation in the DEX.
     *
     * dex2jar keeps only the class that declares the invoked constructor, so a
     * class whose trivial constructor R8 erased arrives as an allocation of its
     * ancestor. The DEX still names the allocated class, and it names it in an
     * order dex2jar's output does not preserve, so the list is built in
     * constructor invocation order, which is the order the translated bytecode
     * uses for the same constructor calls.
     *
     * The DEX verifier only lets an uninitialized reference be passed to its
     * own constructor, so a register that holds one cannot be reused before
     * that call. Pairing the two needs no dataflow beyond remembering which
     * register each `new-instance` wrote.
     */
    private fun readAllocationTypes(dexData: ByteArray): Map<String, List<String>> {
        val allocations = mutableMapOf<String, List<String>>()
        MultiDexFileReader.open(dexData).accept(
            object : DexFileVisitor() {
                override fun visit(
                    access: Int,
                    name: String,
                    superName: String,
                    itfs: Array<out String>,
                ): DexClassVisitor {
                    val className = name.removeSurrounding("L", ";")
                    return object : DexClassVisitor() {
                        override fun visitMethod(
                            access: Int,
                            method: Method,
                        ): DexMethodVisitor =
                            object : DexMethodVisitor() {
                                override fun visitCode(): DexCodeVisitor =
                                    object : DexCodeVisitor() {
                                        private val uninitialized = mutableMapOf<Int, String>()
                                        private val constructed = mutableListOf<String>()

                                        override fun visitTypeStmt(
                                            op: Op,
                                            a: Int,
                                            b: Int,
                                            type: String,
                                        ) {
                                            if (op == Op.NEW_INSTANCE) {
                                                uninitialized[a] = type.removeSurrounding("L", ";")
                                            }
                                        }

                                        override fun visitMethodStmt(
                                            op: Op,
                                            args: IntArray,
                                            method: Method,
                                        ) {
                                            if (
                                                op != Op.INVOKE_DIRECT &&
                                                op != Op.INVOKE_DIRECT_RANGE
                                            ) {
                                                return
                                            }
                                            if (method.name != "<init>" || args.isEmpty()) return
                                            uninitialized.remove(args[0])?.let(constructed::add)
                                        }

                                        override fun visitEnd() {
                                            if (constructed.isEmpty()) return
                                            // An allocation whose constructor could not be
                                            // paired makes the order meaningless.
                                            if (uninitialized.isNotEmpty()) return
                                            allocations[
                                                BytecodeEditor.allocationKey(
                                                    className,
                                                    method.name,
                                                    method.desc,
                                                ),
                                            ] = constructed.toList()
                                        }
                                    }
                            }
                    }
                }
            },
        )
        return allocations
    }

    private fun writeTranslatedClasses(
        translated: ByteArrayOutputStream,
        jarFile: File,
    ) {
        val seenEntries = mutableSetOf<String>()
        DataInputStream(translated.toByteArray().inputStream()).use { input ->
            ZipOutputStream(jarFile.outputStream().buffered()).use { output ->
                while (input.available() > 0) {
                    val nameLength = input.readInt()
                    require(nameLength in 1..1_048_576) {
                        "Invalid translated class name length: $nameLength"
                    }
                    val name = input.readNBytes(nameLength).toString(Charsets.UTF_8)
                    val classLength = input.readInt()
                    require(classLength in 1..translated.size()) {
                        "Invalid translated class size for $name: $classLength"
                    }
                    val classBytes = input.readNBytes(classLength)
                    require(classBytes.size == classLength) {
                        "Incomplete translated class data for $name"
                    }

                    val entryName = "$name.class"
                    if (!seenEntries.add(entryName)) continue
                    output.putNextEntry(ZipEntry(entryName))
                    output.write(classBytes)
                    output.closeEntry()
                }
            }
        }
    }

    /** A modified version of `xyz.nulldev.androidcompat.pm.InstalledPackage.info` */
    fun getPackageInfo(apkFilePath: String): PackageInfo {
        val apk = File(apkFilePath)
        return ApkParsers.getMetaInfo(apk).toPackageInfo(apk).apply {
            ApkFile(apk).use { parsed ->
                logger.trace { parsed.manifestXml }

                applicationInfo.metaData =
                    Bundle().apply {
                        manifestMetadata(parsed.manifestXml).forEach { (name, value) ->
                            putString(name, value)
                        }
                    }

                signatures =
                    (
                        parsed.apkSingers.flatMap { it.certificateMetas }
                        // + parsed.apkV2Singers.flatMap { it.certificateMetas }
                    ) // Blocked by: https://github.com/hsiafan/apk-parser/issues/72
                        .map { Signature(it.data) }
                        .toTypedArray()
            }
        }
    }

    private fun manifestMetadata(manifestXml: String): Map<String, String> {
        val metadata = linkedMapOf<String, String>()
        val attributePattern =
            Regex("""(?:android:)?(name|value)\s*=\s*(["'])(.*?)\2""")

        Regex("""<meta-data\b[^>]*>""")
            .findAll(manifestXml)
            .forEach { tag ->
                val attributes =
                    attributePattern
                        .findAll(tag.value)
                        .associate { match ->
                            match.groupValues[1] to decodeXmlAttribute(match.groupValues[3])
                        }
                val name = attributes["name"] ?: return@forEach
                val value = attributes["value"] ?: return@forEach
                metadata[name] = value
            }
        return metadata
    }

    private fun decodeXmlAttribute(value: String): String =
        value
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")

    data class LoadedSource(
        val instance: Any,
        val classLoader: URLClassLoader,
    )

    /**
     * loads the extension main class called [className] from the jar located at [jarPath]
     * It may return an instance of HttpSource or SourceFactory depending on the extension.
     */
    fun loadExtensionSources(
        jarFile: File,
        className: String,
        apkFile: File? = null,
    ): LoadedSource {
        val urls = mutableListOf(jarFile.toURI().toURL())
        apkFile?.let { urls.add(it.toURI().toURL()) } // Add APK for resources
        val classLoader = URLClassLoader(urls.toTypedArray(), PackageTools::class.java.classLoader)
        try {
            val classToLoad = Class.forName(className, false, classLoader)
            return LoadedSource(
                instance = classToLoad.getDeclaredConstructor().newInstance(),
                classLoader = classLoader,
            )
        } catch (error: Throwable) {
            classLoader.close()
            throw error
        }
    }
}
