package mextensionserver.util

import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import java.net.URLClassLoader
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * R8 erases trivial constructors, so dex2jar turns `new Child` followed by
 * `Parent.<init>` into `new Parent`. Two unrelated children of the same parent
 * then look identical, and the repair used to hand their identities out in
 * whatever order the classes were read. An extension whose filter groups are
 * built that way ended up with the groups swapped: search cast one group's
 * children to the other group's child type and threw
 * `ClassCastException: class g3 cannot be cast to class o3` inside the
 * extension.
 *
 * The recording of what each DEX method allocates is what disambiguates them.
 */
class BytecodeEditorDexAllocationTest {
    @Test
    fun `allocations keep the type recorded in the dex`() {
        val jar = Files.createTempFile("bytecode-editor-allocations", ".jar")
        try {
            writeJar(
                jar,
                linkedMapOf(
                    // Read order is the opposite of the allocation order, so a
                    // repair that ignores the dex cannot pass by accident.
                    "First.class" to concrete("First"),
                    "Second.class" to concrete("Second"),
                    "Base.class" to base(),
                    "Fixture.class" to fixture(),
                ),
            )

            BytecodeEditor.fixAndroidClasses(
                jar,
                mapOf(
                    BytecodeEditor.allocationKey("Fixture", "build", "()[Ljava/lang/Object;") to
                        listOf("Second", "First"),
                ),
            )

            URLClassLoader(arrayOf(jar.toUri().toURL()), javaClass.classLoader).use { loader ->
                val built = Class.forName("Fixture", true, loader).getMethod("build").invoke(null) as Array<*>
                assertEquals(listOf("Second", "First"), built.map { it?.javaClass?.name })
            }
        } finally {
            Files.deleteIfExists(jar)
        }
    }

    @Test
    fun `an unrelated allocation record leaves the classes untouched`() {
        val jar = Files.createTempFile("bytecode-editor-allocations", ".jar")
        try {
            writeJar(
                jar,
                linkedMapOf(
                    "First.class" to concrete("First"),
                    "Second.class" to concrete("Second"),
                    "Base.class" to base(),
                    "Fixture.class" to fixture(),
                ),
            )

            // The recorded method has a different allocation count, which means
            // the record does not describe this bytecode and must not be applied.
            BytecodeEditor.fixAndroidClasses(
                jar,
                mapOf(
                    BytecodeEditor.allocationKey("Fixture", "build", "()[Ljava/lang/Object;") to
                        listOf("Second"),
                ),
            )

            URLClassLoader(arrayOf(jar.toUri().toURL()), javaClass.classLoader).use { loader ->
                val built = Class.forName("Fixture", true, loader).getMethod("build").invoke(null) as Array<*>
                assertEquals(setOf("First", "Second"), built.map { it?.javaClass?.name }.toSet())
            }
        } finally {
            Files.deleteIfExists(jar)
        }
    }

    private fun writeJar(
        jar: Path,
        entries: Map<String, ByteArray>,
    ) {
        ZipOutputStream(Files.newOutputStream(jar).buffered()).use { output ->
            entries.forEach { (name, bytes) ->
                output.putNextEntry(ZipEntry(name))
                output.write(bytes)
                output.closeEntry()
            }
        }
    }

    private fun base(): ByteArray {
        val writer = ClassWriter(0)
        writer.visit(
            Opcodes.V1_8,
            Opcodes.ACC_PUBLIC or Opcodes.ACC_ABSTRACT,
            "Base",
            null,
            "java/lang/Object",
            null,
        )
        writer
            .visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Ljava/lang/String;Ljava/lang/String;)V", null, null)
            .apply {
                visitCode()
                visitVarInsn(Opcodes.ALOAD, 0)
                visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false)
                visitInsn(Opcodes.RETURN)
                visitMaxs(1, 3)
                visitEnd()
            }
        writer.visitEnd()
        return writer.toByteArray()
    }

    /** A child of [base] whose constructor the DEX no longer contains. */
    private fun concrete(name: String): ByteArray {
        val writer = ClassWriter(0)
        writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC or Opcodes.ACC_FINAL, name, null, "Base", null)
        writer.visitEnd()
        return writer.toByteArray()
    }

    private fun fixture(): ByteArray {
        val writer = ClassWriter(0)
        writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC or Opcodes.ACC_FINAL, "Fixture", null, "java/lang/Object", null)
        writer
            .visitMethod(
                Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC,
                "build",
                "()[Ljava/lang/Object;",
                null,
                null,
            ).apply {
                visitCode()
                val descriptor = "(Ljava/lang/String;Ljava/lang/String;)V"
                listOf("one", "two").forEachIndexed { index, first ->
                    visitTypeInsn(Opcodes.NEW, "Base")
                    visitInsn(Opcodes.DUP)
                    visitLdcInsn(first)
                    visitLdcInsn("value-$index")
                    visitMethodInsn(Opcodes.INVOKESPECIAL, "Base", "<init>", descriptor, false)
                    visitVarInsn(Opcodes.ASTORE, index)
                }
                visitInsn(Opcodes.ICONST_2)
                visitTypeInsn(Opcodes.ANEWARRAY, "java/lang/Object")
                visitInsn(Opcodes.DUP)
                visitInsn(Opcodes.ICONST_0)
                visitVarInsn(Opcodes.ALOAD, 0)
                visitInsn(Opcodes.AASTORE)
                visitInsn(Opcodes.DUP)
                visitInsn(Opcodes.ICONST_1)
                visitVarInsn(Opcodes.ALOAD, 1)
                visitInsn(Opcodes.AASTORE)
                visitInsn(Opcodes.ARETURN)
                visitMaxs(4, 2)
                visitEnd()
            }
        writer.visitEnd()
        return writer.toByteArray()
    }
}
