package net.morphismmc.retrodfu

import java.io.BufferedOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.JarEntry
import java.util.jar.JarFile
import java.util.jar.JarOutputStream
import javax.lang.model.SourceVersion
import org.objectweb.asm.AnnotationVisitor
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type
import org.objectweb.asm.commons.ClassRemapper
import org.objectweb.asm.commons.Remapper

class ClassPatcher(roots: Collection<File>, sharedAdapterRoots: Collection<File> = emptyList()) {
    private val adapters = mutableMapOf<String, String>()
    private val requiredAdapters: Set<String>
    private val redirects = LinkedHashMap<Call, Target>()

    private data class Call(
        val isStatic: Boolean,
        val owner: String,
        val name: String,
        val descriptor: String,
    )

    private data class Target(
        val owner: String,
        val name: String,
        val descriptor: String,
        val caller: String,
    )

    init {
        discover(roots, adaptersOnly = false)
        requiredAdapters = adapters.keys.toSet()
        discover(sharedAdapterRoots, adaptersOnly = true)
    }

    private fun discover(roots: Collection<File>, adaptersOnly: Boolean) {
        for (root in roots) {
            if (!root.exists()) continue
            Files.walk(root.toPath()).use { files ->
                for (file in files.filter { it.toString().endsWith(".class") }.toList()) {
                    scan(ClassReader(Files.readAllBytes(file)), adaptersOnly)
                }
            }
        }
    }

    // Read CLASS annotations without loading classes from either game baseline.
    private fun scan(reader: ClassReader, adaptersOnly: Boolean) {
        val owner = reader.className
        reader.accept(
            object : ClassVisitor(Opcodes.ASM9) {
                override fun visitAnnotation(
                    descriptor: String,
                    visible: Boolean,
                ): AnnotationVisitor? =
                    when (descriptor) {
                        ADAPTER -> AdapterAnnotation(owner)
                        ADAPTER_LIST -> AdapterList(owner)
                        else -> null
                    }

                override fun visitMethod(
                    access: Int,
                    name: String,
                    desc: String,
                    signature: String?,
                    exceptions: Array<String>?,
                ): MethodVisitor? =
                    if (adaptersOnly) null
                    else
                        object : MethodVisitor(Opcodes.ASM9) {
                            override fun visitAnnotation(
                                descriptor: String,
                                visible: Boolean,
                            ): AnnotationVisitor? {
                                if (STUB != descriptor) return null
                                if (
                                    (access and (Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC)) !=
                                        (Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC) ||
                                        (reader.access and Opcodes.ACC_PUBLIC) == 0 ||
                                        (reader.access and Opcodes.ACC_INTERFACE) != 0
                                ) {
                                    throw IllegalArgumentException(
                                        "@Stub requires a public static method in a public class: $owner.$name"
                                    )
                                }
                                return StubAnnotation(owner, name, desc)
                            }
                        }
            },
            ClassReader.SKIP_CODE or ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES,
        )
    }

    private inner class AdapterList(private val owner: String) : AnnotationVisitor(Opcodes.ASM9) {
        override fun visitArray(name: String): AnnotationVisitor {
            require(name == "value") { "Unknown @Adapter.List attribute: $name" }
            return object : AnnotationVisitor(Opcodes.ASM9) {
                override fun visitAnnotation(name: String?, descriptor: String): AnnotationVisitor {
                    require(descriptor == ADAPTER) { "Invalid @Adapter.List entry on $owner" }
                    return AdapterAnnotation(owner)
                }
            }
        }
    }

    private inner class AdapterAnnotation(private val owner: String) :
        AnnotationVisitor(Opcodes.ASM9) {
        private var from = ""
        private var to = Type.VOID_TYPE

        override fun visit(key: String, value: Any) {
            when (key) {
                "from" -> from = value as String
                "to" -> to = value as Type
                else -> throw IllegalArgumentException("Unknown @Adapter attribute: $key")
            }
        }

        override fun visitEnd() {
            require(SourceVersion.isName(from)) {
                "Invalid @Adapter source '$from' on $owner"
            }
            require(to.sort == Type.OBJECT) { "Invalid @Adapter target $to on $owner" }
            val source = from.replace('.', '/')
            val target = to.internalName
            require(source != target) { "Self-mapping @Adapter for $from on $owner" }
            val previous = adapters.putIfAbsent(source, target)
            require(previous == null) { "Duplicate @Adapter for $from: $previous and $target" }
        }
    }

    private inner class StubAnnotation(
        private val helper: String,
        private val method: String,
        private val descriptor: String,
    ) : AnnotationVisitor(Opcodes.ASM9) {
        private var staticOwner: Type = Type.VOID_TYPE
        private var name = ""
        private var caller = ""

        override fun visit(
            key: String,
            value: Any,
        ) {
            when (key) {
                "staticOwner" -> staticOwner = value as Type
                "name" -> name = value as String
                "within" -> caller = (value as String).replace('.', '/')
                else -> throw IllegalArgumentException("Unknown @Stub attribute: $key")
            }
        }

        override fun visitEnd() {
            val isStatic = staticOwner != Type.VOID_TYPE
            val args = Type.getArgumentTypes(descriptor)
            var owner = staticOwner
            var desc = descriptor
            if (!isStatic && args.isNotEmpty()) {
                owner = args[0]
                desc =
                    Type.getMethodDescriptor(
                        Type.getReturnType(descriptor),
                        *args.copyOfRange(1, args.size),
                    )
            }
            if (owner.sort != Type.OBJECT) {
                throw IllegalArgumentException(
                    "Missing or invalid @Stub owner: $helper.$method$descriptor"
                )
            }
            val call = Call(isStatic, owner.internalName, name.ifEmpty { method }, desc)
            val target = Target(helper, method, descriptor, caller)
            val previous = redirects.putIfAbsent(call, target)
            if (previous != null) {
                throw IllegalArgumentException("Duplicate @Stub for $call: $previous and $target")
            }
        }
    }

    private inner class Transform : Remapper(Opcodes.ASM9) {
        private val unmatchedAdapters = requiredAdapters.toMutableSet()

        override fun map(name: String): String {
            val target = adapters[name] ?: return name
            unmatchedAdapters.remove(name)
            return target
        }

        private val matched = HashSet<Call>()

        fun apply(
            entry: String,
            bytes: ByteArray,
        ): ByteArray {
            if (!entry.endsWith(".class") || entry.endsWith("module-info.class")) return bytes
            val reader = ClassReader(bytes)
            val writer = ClassWriter(0)
            val calls =
                object : ClassVisitor(Opcodes.ASM9, writer) {
                    override fun visitMethod(
                        access: Int,
                        name: String,
                        descriptor: String,
                        signature: String?,
                        exceptions: Array<String>?,
                    ): MethodVisitor =
                        object :
                            MethodVisitor(
                                Opcodes.ASM9,
                                super.visitMethod(access, name, descriptor, signature, exceptions),
                            ) {
                            override fun visitMethodInsn(
                                opcode: Int,
                                owner: String,
                                method: String,
                                desc: String,
                                itf: Boolean,
                            ) {
                                if (opcode == Opcodes.INVOKESPECIAL) {
                                    super.visitMethodInsn(opcode, owner, method, desc, itf)
                                    return
                                }
                                val call = Call(opcode == Opcodes.INVOKESTATIC, owner, method, desc)
                                val target = redirects[call]
                                if (
                                    target == null ||
                                        (target.caller.isNotEmpty() &&
                                            target.caller != reader.className)
                                ) {
                                    super.visitMethodInsn(opcode, owner, method, desc, itf)
                                    return
                                }
                                matched.add(call)
                                // The receiver already sits below the arguments on the stack.
                                super.visitMethodInsn(
                                    Opcodes.INVOKESTATIC,
                                    target.owner,
                                    target.name,
                                    target.descriptor,
                                    false,
                                )
                            }
                        }
                }
            reader.accept(ClassRemapper(calls, this), 0)
            return writer.toByteArray()
        }

        fun checkCoverage() {
            check(unmatchedAdapters.isEmpty()) { "Unused @Adapter mappings: $unmatchedAdapters" }
            for (call in redirects.keys) {
                if (call !in matched) {
                    throw IllegalStateException("No call matched $call for ${redirects[call]}")
                }
            }
        }
    }

    fun patchJar(
        input: File,
        output: File,
    ) {
        val target = output.toPath()
        target.toAbsolutePath().parent?.let { Files.createDirectories(it) }

        val tx = Transform()
        JarFile(input).use { jar ->
            JarOutputStream(BufferedOutputStream(Files.newOutputStream(target))).use { out ->
                for (entry in jar.entries()) {
                    tx.writeEntry(jar, entry, out)
                }
                tx.checkCoverage()
            }
        }
    }

    private fun Transform.writeEntry(jar: JarFile, entry: JarEntry, out: JarOutputStream) {
        out.putNextEntry(JarEntry(entry.name))
        if (!entry.isDirectory) {
            val bytes = jar.getInputStream(entry).use { it.readBytes() }
            out.write(apply(entry.name, bytes))
        }
        out.closeEntry()
    }

    fun patchDirs(
        inputs: Collection<File>,
        output: File,
    ) {
        val outputRoot = output.toPath().toAbsolutePath().normalize()
        val roots = inputs.toList()

        for (input in roots) {
            val root = input.toPath().toAbsolutePath().normalize()
            if (outputRoot.startsWith(root)) {
                throw IllegalArgumentException(
                    "Output directory must not be inside an input directory: $output"
                )
            }
        }

        // Gradle can leave deleted input classes in the output tree between runs.
        deleteContents(outputRoot)

        val tx = Transform()
        for (input in roots) {
            val root = input.toPath()
            Files.walk(root).use { files ->
                for (file in files.filter { Files.isRegularFile(it) }.toList()) {
                    val relative = root.relativize(file)
                    val target = outputRoot.resolve(relative)
                    Files.createDirectories(target.parent)
                    Files.write(
                        target,
                        tx.apply(
                            relative.toString().replace(File.separatorChar, '/'),
                            Files.readAllBytes(file),
                        ),
                    )
                }
            }
        }
        tx.checkCoverage()
    }

    companion object {
        private const val STUB = "Lnet/morphismmc/retrodfu/Stub;"
        private const val ADAPTER = "Lnet/morphismmc/retrodfu/Adapter;"
        private const val ADAPTER_LIST = "Lnet/morphismmc/retrodfu/Adapter\$List;"

        private fun deleteContents(dir: Path) {
            if (!Files.isDirectory(dir)) return
            Files.walk(dir).use { paths ->
                for (p in paths.sorted(Comparator.reverseOrder<Path>()).toList()) {
                    if (p != dir) Files.delete(p)
                }
            }
        }
    }
}
