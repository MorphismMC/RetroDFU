import groovy.json.JsonSlurper
import net.ltgt.gradle.errorprone.errorprone
import net.morphismmc.retrodfu.task.PatchFiles
import net.morphismmc.retrodfu.task.PatchJar
import org.gradle.api.tasks.testing.logging.TestLogEvent
import ru.vyarus.gradle.plugin.animalsniffer.AnimalSniffer
import ru.vyarus.gradle.plugin.animalsniffer.signature.BuildSignatureTask
import xyz.wagyourtail.jvmdg.gradle.task.DowngradeJar
import xyz.wagyourtail.jvmdg.gradle.task.ShadeJar
import xyz.wagyourtail.jvmdg.gradle.task.files.DowngradeFiles

plugins {
    java
    id("retrodfu")
    alias(libs.plugins.jvmdg)
    alias(libs.plugins.animalsniffer)
    `maven-publish`
    alias(libs.plugins.errorprone)
    alias(libs.plugins.spotless)
    alias(libs.plugins.openjavaformat)
}

group = "net.morphismmc"

val releaseConfig = JsonSlurper().parse(file("release-please-config.json")) as Map<*, *>

version = releaseConfig["release-as"] as String

java {
    toolchain.languageVersion = JavaLanguageVersion.of(25)
}

repositories {
    mavenCentral()
}

// Isolate upstream's dependencies from the older game libraries used by our tests.
val upstreamTest =
    sourceSets.create("upstreamTest") {
        java.srcDir("upstream/src/test/java")
    }
val upstreamTestCompileOnly = configurations.named(upstreamTest.compileOnlyConfigurationName)
val upstreamTestImplementation = configurations.named(upstreamTest.implementationConfigurationName)
val upstreamTestRuntimeOnly = configurations.named(upstreamTest.runtimeOnlyConfigurationName)

fun ConfigurationContainer.nonTransitive(
    name: String,
    configure: Configuration.() -> Unit = {},
) =
    create(name) {
        isCanBeConsumed = false
        isTransitive = false
        configure()
    }

val upstream =
    configurations.nonTransitive("upstream") {
        attributes {
            attribute(Usage.USAGE_ATTRIBUTE, objects.named<Usage>(Usage.JAVA_RUNTIME))
        }
    }

val mc1710 = configurations.nonTransitive("mc1710")
val mc1122 = configurations.nonTransitive("mc1122")
val gameTargets = mapOf("Mc1710" to mc1710, "Mc1122" to mc1122)
val retroTestRuntime = configurations.create("retroTestRuntime") { isCanBeConsumed = false }

dependencies {
    val dfu = "com.mojang:datafixerupper"

    compileOnly(libs.jspecify)
    errorprone(libs.errorprone)
    errorprone(libs.nullaway)

    upstream(dfu)

    // Compile against the oldest supported APIs to catch incompatible calls.
    implementation(libs.bundles.mc1710)

    upstreamTestCompileOnly(sourceSets.main.get().output)
    upstreamTestImplementation(dfu)
    upstreamTestImplementation(libs.junit)
    upstreamTestRuntimeOnly(libs.slf4j.simple)

    testImplementation(libs.junit)

    retroTestRuntime(libs.junit)
    // Test classes skip shading, so their JvmDG calls need the API jar at runtime.
    retroTestRuntime(variantOf(libs.jvmdg.java.api) { classifier("downgraded-8") }) {
        isTransitive = false
    }

    mc1710(libs.bundles.mc1710)
    mc1710(libs.mc1710.log4j.core)

    mc1122(libs.bundles.mc1122)
    mc1122(libs.mc1122.log4j.core)

    signature(variantOf(libs.java18Signature) { artifactType("signature") })
}

tasks.compileJava {
    options.release = 8
    options.errorprone {
        error("NullAway")
        option("NullAway:OnlyNullMarked", "true")
        option("NullAway:JSpecifyMode", "true")
    }
}

tasks.compileTestJava {
    options.release = 8
    options.errorprone.disable("NullAway")
}

tasks.named<JavaCompile>(upstreamTest.compileJavaTaskName) { options.errorprone.enabled = false }

// Limit formatting to our sources so Spotless skips the upstream submodule.
spotless {
    java {
        target("src/**/*.java")
    }
    kotlinGradle {
        target("*.gradle.kts")
        ktfmt(libs.versions.ktfmt.get()).kotlinlangStyle()
    }
}

val taskGroup = "retrodfu"

val projectLicense = copySpec {
    from("LICENSE") {
        into("META-INF/licenses")
        rename { "LICENSE-retrodfu.txt" }
    }
}

// patchJar reads main output directly, so the plain jar has no consumers.
tasks.jar {
    enabled = false
}

val mainOutput = sourceSets.main.map { it.output }
val mainClasses = mainOutput.map { it.classesDirs }

val patchJar =
    tasks.register<PatchJar>("patchJar") {
        group = taskGroup
        description = "Patches the upstream DFU jar"
        inputFile.fileProvider(upstream.elements.map { it.single().asFile })
        mappingClasses.from(mainClasses)
        reportFile = layout.buildDirectory.file("reports/retrodfu/$name.txt")
        archiveClassifier = "patched"
        from(mainOutput)
        with(projectLicense)
    }

tasks.named<DowngradeJar>("downgradeJar") {
    group = taskGroup
    description = "Downgrades the patched jar to Java 8"
    inputFile = patchJar.flatMap { it.archiveFile }
    classpath = sourceSets.main.get().compileClasspath
    archiveClassifier = "downgraded"
}

val shadeDowngradedApi =
    tasks.named<ShadeJar>("shadeDowngradedApi") {
        group = taskGroup
        description = "Bundles the required JvmDG stubs"
        shadePath = "net/morphismmc/retrodfu/shadow/jvmdg/"
        archiveClassifier = ""
    }

tasks.assemble { dependsOn(shadeDowngradedApi) }

// Each signature must stand alone so a newer game cannot mask a missing API.
val gameSignatures = gameTargets.map { (suffix, game) ->
    tasks
        .register<BuildSignatureTask>("animalsnifferSignature$suffix") {
            description = "Builds an API signature for Java 8 and ${game.name} dependencies"
            signatures(configurations.signature.get())
            files(game)
        }
        .map { it.outputFiles }
}

animalsniffer {
    defaultTargets("main")
    signatures = files(gameSignatures)
    // Animal Sniffer cannot model signature-polymorphic MethodHandle.invokeExact.
    ignore("sun.misc", "java.lang.invoke.MethodHandle")
}

tasks.named<AnimalSniffer>("animalsnifferMain") {
    setSource(zipTree(shadeDowngradedApi.flatMap { it.archiveFile }))
    include("**/*.class")
    // Classpath entries would exempt game APIs from signature checks.
    classpath = files()
}

tasks.withType<Test>().configureEach {
    useJUnit()
    testLogging {
        events(TestLogEvent.FAILED, TestLogEvent.SKIPPED)
    }
}

val testUpstream =
    tasks.register<Test>("testUpstream") {
        group = taskGroup
        description = "Runs the original DFU test suite on JDK 25"
        testClassesDirs = upstreamTest.output.classesDirs
        classpath = upstreamTest.runtimeClasspath
        shouldRunAfter(tasks.test)
    }

tasks.check { dependsOn(testUpstream) }

val downgradeTestClasses =
    tasks.register<DowngradeFiles>("downgradeTestClasses") {
        group = taskGroup
        description = "Downgrades upstream tests to Java 8"
        inputCollection = files(upstreamTest.output.classesDirs)
        classpath = upstreamTest.compileClasspath
        // JvmDG skips output declarations for input directories missing during configuration.
        outputs.dir(temporaryDir.resolve(upstreamTest.name))
    }

val patchTestClasses =
    tasks.register<PatchFiles>("patchTestClasses") {
        group = taskGroup
        description = "Applies compatibility mappings to upstream tests"
        inputDirs.from(downgradeTestClasses)
        mappingClasses.from(mainClasses, downgradeTestClasses)
        reportFile = layout.buildDirectory.file("reports/retrodfu/$name.txt")
        outputDir = layout.buildDirectory.dir("retrotest")
    }

val java8Launcher = javaToolchains.launcherFor {
    languageVersion = JavaLanguageVersion.of(8)
}

tasks.test { javaLauncher = java8Launcher }

gameTargets.forEach { (suffix, game) ->
    val gameTest =
        tasks.register<Test>("test$suffix") {
            group = taskGroup
            description = "Runs tests on Java 8 with ${game.name} dependencies"
            javaLauncher = java8Launcher
            testClassesDirs =
                files(
                    sourceSets.test.get().output.classesDirs,
                    patchTestClasses.flatMap { it.outputDir },
                )
            classpath = files(game, testClassesDirs, shadeDowngradedApi, retroTestRuntime)
            shouldRunAfter(tasks.test)
        }

    tasks.check { dependsOn(gameTest) }
}

val sourcesJar =
    tasks.register<Jar>("sourcesJar") {
        group = taskGroup
        description = "Packages RetroDFU and upstream DFU sources"
        archiveClassifier = "sources"
        from("upstream/src/main/java")
        from(sourceSets.main.get().allSource)
        with(projectLicense)
    }

publishing {
    repositories {
        maven("https://repo.morphismmc.net/releases") {
            name = "MorphismMC"
            credentials {
                username = providers.environmentVariable("MORPHISMMC_MAVEN_USERNAME").getOrElse("")
                password = providers.environmentVariable("MORPHISMMC_MAVEN_PASSWORD").getOrElse("")
            }
        }
    }

    publications {
        create<MavenPublication>("mavenJava") {
            artifact(shadeDowngradedApi)
            artifact(sourcesJar)

            pom {
                val repository = "github.com/MorphismMC/RetroDFU"
                name = "RetroDFU"
                description =
                    "Mojang's DataFixerUpper (DFU), repackaged to run on Java 8 with Minecraft 1.7.10 and 1.12.2."
                url = "https://$repository"
                licenses {
                    license {
                        name = "MIT License"
                        url = "https://opensource.org/licenses/MIT"
                    }
                }
                scm {
                    url = "https://$repository"
                    connection = "scm:git:https://$repository.git"
                    developerConnection = "scm:git:ssh://git@$repository.git"
                }
            }
        }
    }
}
