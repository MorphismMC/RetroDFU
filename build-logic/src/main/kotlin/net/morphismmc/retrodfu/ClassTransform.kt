package net.morphismmc.retrodfu

import net.morphismmc.retrodfu.PatchMappings.Call
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import org.objectweb.asm.commons.ClassRemapper
import org.objectweb.asm.commons.Remapper

internal class ClassTransform(private val mappings: PatchMappings) : Remapper(Opcodes.ASM9) {
    val report = PatchReport(mappings)

    override fun map(name: String): String {
        val target = mappings.adapters[name] ?: return name
        report.record(name)
        return target
    }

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
                ): MethodVisitor {
                    val delegate =
                        super.visitMethod(access, name, descriptor, signature, exceptions)
                    return CallVisitor(delegate, reader.className)
                }
            }
        reader.accept(ClassRemapper(calls, this), 0)
        return writer.toByteArray()
    }

    private inner class CallVisitor(delegate: MethodVisitor, private val caller: String) :
        MethodVisitor(Opcodes.ASM9, delegate) {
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
            val target = mappings.stubs[call]
            if (target == null || (target.caller.isNotEmpty() && target.caller != caller)) {
                super.visitMethodInsn(opcode, owner, method, desc, itf)
                return
            }
            report.record(call)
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
