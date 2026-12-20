package net.morphismmc.retrodfu

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.JarEntry
import java.util.jar.JarFile
import java.util.jar.JarOutputStream
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteExisting
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.isRegularFile
import kotlin.io.path.readBytes
import kotlin.io.path.writeBytes

internal class ClassPatcher(mappingClasses: Collection<File>) {
    private val mappings = PatchMappings(mappingClasses)

    fun patchJar(
        input: File,
        output: File,
    ): PatchReport {
        output.toPath().toAbsolutePath().parent?.createDirectories()

        val transform = ClassTransform(mappings)
        JarFile(input).use { jar ->
            JarOutputStream(output.outputStream().buffered()).use { out ->
                for (entry in jar.entries()) {
                    transform.writeEntry(jar, entry, out)
                }
            }
        }
        return transform.report
    }

    private fun ClassTransform.writeEntry(jar: JarFile, entry: JarEntry, out: JarOutputStream) {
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
    ): PatchReport {
        val outputRoot = output.toPath().toAbsolutePath().normalize()
        val inputDirs = inputs.map { it.toPath() }
        require(inputDirs.none { outputRoot.startsWith(it.toAbsolutePath().normalize()) }) {
            "Output directory must not be inside an input directory: $output"
        }

        // Gradle can leave deleted input classes in the output tree between runs.
        deleteContents(outputRoot)

        val transform = ClassTransform(mappings)
        for (root in inputDirs) {
            Files.walk(root).use { files ->
                files
                    .filter { it.isRegularFile() }
                    .forEach { file ->
                        val relative = root.relativize(file)
                        val target = outputRoot.resolve(relative)
                        val entry = relative.invariantSeparatorsPathString
                        target.parent.createDirectories()
                        target.writeBytes(transform.apply(entry, file.readBytes()))
                    }
            }
        }
        return transform.report
    }

    private fun deleteContents(dir: Path) {
        if (!Files.isDirectory(dir)) return
        Files.walk(dir).use { paths ->
            paths.filter { it != dir }.sorted(reverseOrder()).forEach { it.deleteExisting() }
        }
    }
}
