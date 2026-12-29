// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import org.objectweb.asm.ClassReader
import org.objectweb.asm.Handle
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type
import org.objectweb.asm.tree.AbstractInsnNode
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.FieldInsnNode
import org.objectweb.asm.tree.InvokeDynamicInsnNode
import org.objectweb.asm.tree.JumpInsnNode
import org.objectweb.asm.tree.LdcInsnNode
import org.objectweb.asm.tree.LookupSwitchInsnNode
import org.objectweb.asm.tree.MethodInsnNode
import org.objectweb.asm.tree.MethodNode
import org.objectweb.asm.tree.TableSwitchInsnNode
import org.objectweb.asm.tree.TypeInsnNode
import java.util.zip.ZipFile

/**
 * Where the code of a jar can run into a DELOS class the jar does not hold: such a place throws NoClassDefFoundError the moment it runs. The
 * code is followed from every method that is no lambda, with the switches [off] taken as false, so what stands behind them does not count.
 * Only what loads its class counts: a call on an object of a missing class needs that object first.
 */
internal class PublicJarReach(jar: ZipFile, private val off: Set<String>) {
    private val classes = jar.entries().asSequence().filter { it.name.startsWith("com/limelight/") && it.name.endsWith(".class") }
        .map { entry -> ClassNode().also { jar.getInputStream(entry).use { bytes -> ClassReader(bytes.readBytes()).accept(it, ClassReader.SKIP_DEBUG) } } }
        .associateBy { it.name }
    private val seen = HashSet<String>()
    private val left = ArrayDeque<Pair<ClassNode, MethodNode>>()
    private val found = sortedSetOf<String>()

    /** "class.method -> missing class" of every such place. [optional]: classes that run only when something calls them. */
    fun missing(optional: (String) -> Boolean): Set<String> {
        for (type in classes.values) if (!optional(type.name) && !LOCAL.containsMatchIn(type.name))
            for (method in type.methods) if ("lambda" !in method.name) add(type, method)
        while (left.isNotEmpty()) left.removeFirst().let { (type, method) -> follow(type, method) }
        return found
    }

    private fun add(type: ClassNode, method: MethodNode) { if (seen.add("${type.name}.${method.name}${method.desc}")) left += type to method }

    private fun follow(type: ClassNode, method: MethodNode) {
        val code = method.instructions
        val open = ArrayDeque<AbstractInsnNode>()
        val done = HashSet<AbstractInsnNode>()
        code.first?.let(open::add)
        while (open.isNotEmpty()) {
            var at: AbstractInsnNode? = open.removeFirst()
            while (at != null && done.add(at)) {
                method.tryCatchBlocks.filter { it.start === at }.forEach { open += it.handler }
                use(type, method, at)
                val jump = if (at is MethodInsnNode && "${at.owner}.${at.name}" in off || at is FieldInsnNode && "${at.owner}.${at.name}" in off) generateSequence(at.next) { it.next }.first { it.opcode >= 0 } else null
                at = when {
                    jump is JumpInsnNode && jump.opcode == Opcodes.IFEQ -> jump.label
                    jump is JumpInsnNode && jump.opcode == Opcodes.IFNE -> jump.next
                    at is JumpInsnNode -> { open += at.label; if (at.opcode == Opcodes.GOTO) null else at.next }
                    at is TableSwitchInsnNode -> { open += at.labels; open += at.dflt; null }
                    at is LookupSwitchInsnNode -> { open += at.labels; open += at.dflt; null }
                    at.opcode in Opcodes.IRETURN..Opcodes.RETURN || at.opcode == Opcodes.ATHROW -> null
                    else -> at.next
                }
            }
        }
    }

    private fun use(type: ClassNode, method: MethodNode, code: AbstractInsnNode) {
        fun whole(name: String) { classes[name]?.let { made -> made.methods.filter { "lambda" !in it.name }.forEach { add(made, it) } } }
        fun called(owner: String, name: String, desc: String) { classes[owner]?.let { of -> of.methods.filter { it.name == name && it.desc == desc }.forEach { add(of, it) } } }
        fun loads(name: String) {
            val plain = name.substringAfterLast('[').removePrefix("L").removeSuffix(";")
            if (plain.startsWith("com/limelight/") && plain !in classes) found += "${type.name.substringAfterLast('/')}.${method.name.substringBefore('$').replace(DIGITS, "")} -> ${plain.substringAfterLast('/').substringBefore('$')}"
        }
        when (code) {
            is TypeInsnNode -> { loads(code.desc); if (code.opcode == Opcodes.NEW) whole(code.desc) }
            is FieldInsnNode -> if (code.opcode == Opcodes.GETSTATIC || code.opcode == Opcodes.PUTSTATIC) { loads(code.owner); whole(code.owner) }
            is MethodInsnNode -> { if (code.opcode == Opcodes.INVOKESTATIC) loads(code.owner); called(code.owner, code.name, code.desc) }
            is InvokeDynamicInsnNode -> code.bsmArgs.filterIsInstance<Handle>().forEach {
                if (it.tag == Opcodes.H_INVOKESTATIC || it.tag == Opcodes.H_NEWINVOKESPECIAL) loads(it.owner)
                called(it.owner, it.name, it.desc)
            }
            is LdcInsnNode -> (code.cst as? Type)?.let { if (it.sort == Type.OBJECT || it.sort == Type.ARRAY) loads(it.internalName) }
        }
    }

    private companion object {
        /** A lambda or an object expression: it runs only where it is made. */
        val LOCAL = Regex("\\$\\d")
        /** A lambda's own number changes with every line above it. */
        val DIGITS = Regex("_\\d+")
    }
}
