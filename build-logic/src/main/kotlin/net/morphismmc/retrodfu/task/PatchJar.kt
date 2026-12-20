package net.morphismmc.retrodfu.task

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.jar.JarFile
import javax.inject.Inject
import net.morphismmc.retrodfu.ClassPatcher
import org.gradle.api.file.ArchiveOperations
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.bundling.Jar

@CacheableTask
abstract class PatchJar : Jar() {
    @get:Inject abstract val archiveOps: ArchiveOperations

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val inputFile: RegularFileProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val stubClasses: ConfigurableFileCollection

    @TaskAction
    fun run() {
        val tempOutput = tempFile("patchedInput.jar")
        if (tempOutput.exists() && !tempOutput.delete()) {
            throw IOException("Failed to delete existing temp output file: $tempOutput")
        }

        ClassPatcher(stubClasses.files).patchJar(inputFile.get().asFile, tempOutput)

        JarFile(tempOutput).use { jf ->
            val mf = jf.getJarEntry("META-INF/MANIFEST.MF")
            if (mf != null) {
                val tmp = tempFile("input-manifest.MF")
                jf.getInputStream(mf).use { input ->
                    FileOutputStream(tmp).use { input.copyTo(it) }
                }
                manifest.from(tmp)
            }
        }

        exclude("META-INF/MANIFEST.MF")
        exclude("META-INF/versions/**")
        exclude("module-info.class")
        from(archiveOps.zipTree(tempOutput))
        copy()
    }

    private fun tempFile(name: String) = File(temporaryDir, name)
}
