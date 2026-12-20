package net.morphismmc.retrodfu

import java.io.File
import java.nio.file.Files
import javax.lang.model.SourceVersion
import kotlin.io.path.readBytes
import net.morphismmc.retrodfu.PatchMappings.Call
import net.morphismmc.retrodfu.PatchMappings.Target
import org.objectweb.asm.AnnotationVisitor
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type

private const val STUB = "Lnet/morphismmc/retrodfu/Stub;"
private const val ADAPTER = "Lnet/morphismmc/retrodfu/Adapter;"
private const val ADAPTER_LIST = "Lnet/morphismmc/retrodfu/Adapter\$List;"

internal class PatchMappings(mappingClasses: Collection<File>) {
    val adapters: Map<String, String>
    val stubs: Map<Call, Target>

    init {
        val builder = MappingBuilder()
        builder.discover(mappingClasses)
        adapters = builder.adapters.toMap()
        stubs = builder.stubs.toMap()
    }

    data class Call(
        val isStatic: Boolean,
        val owner: String,
        val name: String,
        val descriptor: String,
    )

    data class Target(
        val owner: String,
        val name: String,
        val descriptor: String,
        val caller: String,
    )
}

private class MappingBuilder {
    val adapters = mutableMapOf<String, String>()
    val stubs = mutableMapOf<Call, Target>()

    fun discover(mappingClasses: Collection<File>) {
        for (directory in mappingClasses) {
            if (!directory.exists()) continue
            Files.walk(directory.toPath()).use { files ->
                files
                    .filter { it.toString().endsWith(".class") }
                    .forEach { file ->
                        scan(ClassReader(file.readBytes()))
                    }
            }
        }
    }

    // Read CLASS annotations without loading classes from either game target.
    private fun scan(reader: ClassReader) {
        reader.accept(
            MappingVisitor(reader),
            ClassReader.SKIP_CODE or ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES,
        )
    }

    private inner class MappingVisitor(reader: ClassReader) : ClassVisitor(Opcodes.ASM9) {
        private val owner = reader.className
        private val isPublicClass =
            (reader.access and (Opcodes.ACC_PUBLIC or Opcodes.ACC_INTERFACE)) == Opcodes.ACC_PUBLIC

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
        ): MethodVisitor {
            return object : MethodVisitor(Opcodes.ASM9) {
                override fun visitAnnotation(
                    descriptor: String,
                    visible: Boolean,
                ): AnnotationVisitor? {
                    if (descriptor != STUB) return null
                    val required = Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC
                    require(isPublicClass && (access and required) == required) {
                        "@Stub requires a public static method in a public class: $owner.$name"
                    }
                    return StubAnnotation(owner, name, desc)
                }
            }
        }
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
        private var staticOwner = Type.VOID_TYPE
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
            val owner = if (isStatic) staticOwner else args.firstOrNull()
            require(owner != null && owner.sort == Type.OBJECT) {
                "Missing or invalid @Stub owner: $helper.$method$descriptor"
            }
            val desc =
                if (isStatic) descriptor
                else
                    Type.getMethodDescriptor(
                        Type.getReturnType(descriptor),
                        *args.copyOfRange(1, args.size),
                    )
            val call = Call(isStatic, owner.internalName, name.ifEmpty { method }, desc)
            val target = Target(helper, method, descriptor, caller)
            val previous = stubs.putIfAbsent(call, target)
            require(previous == null) { "Duplicate @Stub for $call: $previous and $target" }
        }
    }
}
