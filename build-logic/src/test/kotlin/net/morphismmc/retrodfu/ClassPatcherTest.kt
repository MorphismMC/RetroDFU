package net.morphismmc.retrodfu

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.jar.JarOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.objectweb.asm.AnnotationVisitor
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type

class ClassPatcherTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun classWithFieldOf(
        name: String,
        fieldType: String,
    ): ByteArray {
        val cw = ClassWriter(0)
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null)
        cw.visitField(Opcodes.ACC_PUBLIC, "f", "L$fieldType;", null, null).visitEnd()
        cw.visitEnd()
        return cw.toByteArray()
    }

    @Test
    fun patchDirsRenamesTypesAndLeavesUnaffectedClassesUntouched() {
        val `in` = tmp.newFolder("in").toPath()
        Files.write(
            `in`.resolve("Rules.class"),
            adapters("old.Outer\$Inner" to "Lreplacement/Logger;"),
        )
        val unaffected = classWithFieldOf("a/Plain", "java/lang/String")
        Files.write(`in`.resolve("Plain.class"), unaffected)
        Files.write(`in`.resolve("User.class"), classWithFieldOf("a/User", "old/Outer\$Inner"))
        val out = tmp.newFolder("out").toPath()

        ClassPatcher(listOf(`in`.toFile())).patchDirs(listOf(`in`.toFile()), out.toFile())

        assertArrayEquals(unaffected, Files.readAllBytes(out.resolve("Plain.class")))
        val renamed =
            String(Files.readAllBytes(out.resolve("User.class")), StandardCharsets.ISO_8859_1)
        assertTrue(renamed.contains("replacement/Logger"))
        assertFalse(renamed.contains("old/Outer\$Inner"))
    }

    @Test
    fun patchDirsRemovesStaleOutputFiles() {
        val `in` = tmp.newFolder("in").toPath()
        Files.writeString(`in`.resolve("kept.txt"), "kept")
        val out = tmp.newFolder("out").toPath()
        Files.createDirectories(out.resolve("sub"))
        Files.writeString(out.resolve("sub").resolve("stale.txt"), "stale")

        ClassPatcher(listOf(`in`.toFile())).patchDirs(listOf(`in`.toFile()), out.toFile())

        assertTrue(Files.exists(out.resolve("kept.txt")))
        assertFalse(Files.exists(out.resolve("sub")))
    }

    private fun redirect(helper: String): ByteArray {
        val cw = ClassWriter(0)
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, helper, null, "java/lang/Object", null)
        val method =
            cw.visitMethod(
                Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC or Opcodes.ACC_NATIVE,
                "size",
                "(Ljava/lang/String;)I",
                null,
                null,
            )
        val rule = method.visitAnnotation("Lnet/morphismmc/retrodfu/Stub;", false)
        rule.visit("name", "length")
        rule.visit("within", "example.Cache")
        rule.visitEnd()
        method.visitEnd()
        cw.visitEnd()
        return cw.toByteArray()
    }

    private fun caller(owner: String, receiver: String = "java/lang/String"): ByteArray {
        val cw = ClassWriter(0)
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, owner, null, "java/lang/Object", null)
        val method =
            cw.visitMethod(
                Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC,
                "run",
                "(L$receiver;)I",
                null,
                null,
            )
        method.visitCode()
        method.visitVarInsn(Opcodes.ALOAD, 0)
        method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, receiver, "length", "()I", false)
        method.visitInsn(Opcodes.IRETURN)
        method.visitMaxs(1, 1)
        method.visitEnd()
        cw.visitEnd()
        return cw.toByteArray()
    }

    @Test
    fun onlyTheScopedCallerCountsTowardsCoverage() {
        val `in` = tmp.newFolder("in").toPath()
        val out = tmp.newFolder("out").toPath()
        Files.write(`in`.resolve("Compat.class"), redirect("example/Compat"))
        val other = caller("example/Other")
        Files.write(`in`.resolve("Other.class"), other)
        val inputs = listOf(`in`.toFile())
        val patcher = ClassPatcher(inputs)
        assertThrows(IllegalStateException::class.java) { patcher.patchDirs(inputs, out.toFile()) }
        Files.write(`in`.resolve("Cache.class"), caller("example/Cache"))
        patcher.patchDirs(inputs, out.toFile())
        assertArrayEquals(other, Files.readAllBytes(out.resolve("Other.class")))
        val patched =
            String(Files.readAllBytes(out.resolve("Cache.class")), StandardCharsets.ISO_8859_1)
        assertTrue(patched.contains("example/Compat"))
        assertFalse(patched.contains("length"))
    }

    @Test
    fun duplicateStubsFailDuringDiscovery() {
        val `in` = tmp.newFolder("in").toPath()
        Files.write(`in`.resolve("First.class"), redirect("example/First"))
        Files.write(`in`.resolve("Second.class"), redirect("example/Second"))
        val error =
            assertThrows(IllegalArgumentException::class.java) {
                ClassPatcher(listOf(`in`.toFile()))
            }
        assertTrue(error.message!!.contains("Duplicate @Stub"))
    }

    private fun adapters(vararg rules: Pair<String, String>): ByteArray {
        val writer = ClassWriter(0)
        writer.visit(
            Opcodes.V1_8,
            Opcodes.ACC_PUBLIC,
            "example/Rules",
            null,
            "java/lang/Object",
            null,
        )
        val descriptor = "Lnet/morphismmc/retrodfu/Adapter;"
        fun writeRule(annotation: AnnotationVisitor, rule: Pair<String, String>) {
            annotation.visit("from", rule.first)
            annotation.visit("to", Type.getType(rule.second))
            annotation.visitEnd()
        }
        if (rules.size == 1) {
            writeRule(writer.visitAnnotation(descriptor, false), rules.single())
        } else {
            val container = writer.visitAnnotation("Lnet/morphismmc/retrodfu/Adapter\$List;", false)
            val array = container.visitArray("value")
            for (rule in rules) writeRule(array.visitAnnotation(null, descriptor), rule)
            array.visitEnd()
            container.visitEnd()
        }
        writer.visitEnd()
        return writer.toByteArray()
    }

    @Test
    fun repeatedAdaptersRewriteFactoryOwnerAndDescriptorsOnce() {
        val input = tmp.newFolder("input")
        val out = tmp.newFolder("out")
        input
            .resolve("Rules.class")
            .writeBytes(
                adapters(
                    "old.Factory" to "Lreplacement/Factory;",
                    "old.Value" to "Lreplacement/Value;",
                )
            )
        val writer = ClassWriter(0)
        writer.visit(
            Opcodes.V1_8,
            Opcodes.ACC_PUBLIC,
            "example/User",
            null,
            "java/lang/Object",
            null,
        )
        val method =
            writer.visitMethod(Opcodes.ACC_STATIC, "run", "(Lold/Value;)Lold/Value;", null, null)
        method.visitCode()
        method.visitMethodInsn(
            Opcodes.INVOKESTATIC,
            "old/Factory",
            "create",
            "()Lold/Value;",
            false,
        )
        method.visitInsn(Opcodes.ARETURN)
        method.visitMaxs(1, 1)
        method.visitEnd()
        writer.visitEnd()
        input.resolve("User.class").writeBytes(writer.toByteArray())

        val shared = tmp.newFolder("shared")
        shared.resolve("Shared.class").writeBytes(adapters("replacement.Value" to "Lother/Value;"))
        ClassPatcher(listOf(input), listOf(shared)).patchDirs(listOf(input), out)
        val calls = mutableListOf<String>()
        ClassReader(out.resolve("User.class").readBytes())
            .accept(
                object : ClassVisitor(Opcodes.ASM9) {
                    override fun visitMethod(
                        access: Int,
                        name: String,
                        descriptor: String,
                        signature: String?,
                        exceptions: Array<String>?,
                    ): MethodVisitor {
                        assertEquals("(Lreplacement/Value;)Lreplacement/Value;", descriptor)
                        return object : MethodVisitor(Opcodes.ASM9) {
                            override fun visitMethodInsn(
                                opcode: Int,
                                owner: String,
                                name: String,
                                descriptor: String,
                                isInterface: Boolean,
                            ) {
                                calls.add("$owner.$name$descriptor")
                            }
                        }
                    }
                },
                0,
            )
        assertEquals(listOf("replacement/Factory.create()Lreplacement/Value;"), calls)
    }

    @Test
    fun sharedAdaptersRunBeforeLocalStubsAndIgnoreSharedStubs() {
        val shared = tmp.newFolder("shared")
        shared
            .resolve("Rules.class")
            .writeBytes(
                adapters("old.Text" to "Ljava/lang/String;", "old.Unused" to "Lreplacement/Unused;")
            )
        shared.resolve("Main.class").writeBytes(redirect("example/Main"))
        val input = tmp.newFolder("input")
        input.resolve("Compat.class").writeBytes(redirect("example/Compat"))
        input.resolve("Cache.class").writeBytes(caller("example/Cache", "old/Text"))
        val out = tmp.newFolder("out")
        ClassPatcher(listOf(input), listOf(shared)).patchDirs(listOf(input), out)
        val patched = out.resolve("Cache.class").readText(StandardCharsets.ISO_8859_1)
        assertTrue(patched.contains("example/Compat"))
        assertFalse(patched.contains("old/Text"))
        assertFalse(out.resolve("Main.class").exists())
    }

    @Test
    fun localAdaptersRequireAMatchOnEveryRun() {
        val input = tmp.newFolder("input")
        val output = tmp.newFolder("out")
        val user = input.resolve("User.class")
        val original = classWithFieldOf("example/User", "old/Value")
        user.writeBytes(original)
        val roots = listOf(input)
        ClassPatcher(roots).patchDirs(roots, output)
        assertArrayEquals(original, output.resolve("User.class").readBytes())
        input.resolve("Rules.class").writeBytes(adapters("old.Value" to "Lreplacement/Value;"))
        val patcher = ClassPatcher(roots)
        patcher.patchDirs(roots, output)
        user.delete()
        val error =
            assertThrows(IllegalStateException::class.java) { patcher.patchDirs(roots, output) }
        assertTrue(error.message!!.contains("old/Value"))
    }

    @Test
    fun jarRequiresAllDeclaredAdapters() {
        val rules = tmp.newFolder("rules")
        rules.resolve("Rules.class").writeBytes(adapters("old.Value" to "Lreplacement/Value;"))
        val jar = tmp.newFile("empty.jar")
        JarOutputStream(jar.outputStream()).close()
        val patcher = ClassPatcher(listOf(rules))
        val error =
            assertThrows(IllegalStateException::class.java) {
                patcher.patchJar(jar, tmp.newFile("patched.jar"))
            }
        assertTrue(error.message!!.contains("old/Value"))
    }

    @Test
    fun invalidAdaptersFailDuringDiscovery() {
        val input = tmp.newFolder("input")
        for (invalid in
            listOf(
                adapters("" to "Lreplacement/Type;"),
                adapters("old/Type" to "Lreplacement/Type;"),
                adapters("old.Type" to "I"),
                adapters("old.Type" to "[Lreplacement/Type;"),
                adapters("old.Type" to "Lold/Type;"),
                adapters("old.Type" to "Lreplacement/Type;", "old.Type" to "Lother/Type;"),
            )) {
            input.resolve("Rules.class").writeBytes(invalid)
            val error =
                assertThrows(IllegalArgumentException::class.java) { ClassPatcher(listOf(input)) }
            assertTrue(error.message!!.contains("@Adapter"))
        }
    }
}
