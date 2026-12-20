package net.morphismmc.retrodfu.task

import java.util.jar.JarFile
import javax.inject.Inject
import net.morphismmc.retrodfu.ClassPatcher
import org.gradle.api.file.ArchiveOperations
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.bundling.Jar

@CacheableTask
abstract class PatchJar : Jar() {
    @get:Inject abstract val archiveOps: ArchiveOperations

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val inputFile: RegularFileProperty

    @get:OutputFile abstract val reportFile: RegularFileProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val mappingClasses: ConfigurableFileCollection

    override fun copy() {
        val patched = temporaryDir.resolve("patchedInput.jar")
        val report = ClassPatcher(mappingClasses.files).patchJar(inputFile.get().asFile, patched)

        JarFile(patched).use { jar ->
            val entry = jar.getJarEntry(JarFile.MANIFEST_NAME) ?: return@use
            val inputManifest = temporaryDir.resolve("input-manifest.MF")
            jar.getInputStream(entry).use { inputManifest.writeBytes(it.readBytes()) }
            manifest.from(inputManifest)
        }

        exclude(JarFile.MANIFEST_NAME, "META-INF/versions/**", "module-info.class")
        from(archiveOps.zipTree(patched))
        super.copy()
        report.writeTo(reportFile.get().asFile)
    }
}
