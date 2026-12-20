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

fun bucket(name: String) =
    configurations.create(name) {
        isCanBeConsumed = false
        isTransitive = false
    }

val patchTarget =
    bucket("patchTarget").apply {
        attributes.attribute(Usage.USAGE_ATTRIBUTE, objects.named<Usage>(Usage.JAVA_RUNTIME))
    }
val mc1122 = bucket("mc1122")
val mc1710 = bucket("mc1710")
val gameBaselines = mapOf("Mc1710" to mc1710, "Mc1122" to mc1122)
val retroTestRuntime = configurations.create("retroTestRuntime") { isCanBeConsumed = false }

dependencies {
    compileOnly(libs.jspecify)
    errorprone(libs.errorprone)
    errorprone(libs.nullaway)

    patchTarget("com.mojang:datafixerupper")

    // Compile against the oldest supported APIs to catch incompatible calls.
    implementation(libs.mc1710.gson)
    implementation(libs.mc1710.guava)
    implementation(libs.mc1710.log4j.api)
    implementation(libs.mc1122.fastutil)

    add(upstreamTest.implementationConfigurationName, "com.mojang:datafixerupper")
    add(upstreamTest.implementationConfigurationName, libs.junit)
    add(upstreamTest.runtimeOnlyConfigurationName, libs.slf4j.simple)

    testImplementation(libs.junit)

    retroTestRuntime(libs.junit)
    // Test classes skip shading, so their JvmDG calls need the API jar at runtime.
    retroTestRuntime(variantOf(libs.jvmdg.java.api) { classifier("downgraded-8") }) {
        isTransitive = false
    }

    mc1122(libs.mc1122.gson)
    mc1122(libs.mc1122.guava)
    mc1122(libs.mc1122.log4j.api)
    mc1122(libs.mc1122.log4j.core)
    mc1122(libs.mc1122.fastutil)

    mc1710(libs.mc1710.gson)
    mc1710(libs.mc1710.guava)
    mc1710(libs.mc1710.log4j.api)
    mc1710(libs.mc1710.log4j.core)
    // Minecraft 1.7.10 ships without fastutil.
    mc1710(libs.mc1122.fastutil)

    signature(variantOf(libs.java18Signature) { artifactType("signature") })
}

tasks.compileJava {
    options.errorprone {
        error("NullAway")
        option("NullAway:OnlyNullMarked", "true")
        option("NullAway:JSpecifyMode", "true")
    }
}

tasks.compileTestJava { options.errorprone.disable("NullAway") }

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

val patchJar =
    tasks.register<PatchJar>("patchJar") {
        group = taskGroup
        description = "Patches the upstream jar with ASM and merges in the compat classes"
        inputFile.fileProvider(patchTarget.elements.map { it.single().asFile })
        stubClasses.from(sourceSets.main.get().output.classesDirs)
        archiveClassifier = "patched"
        from(sourceSets.main.get().output)
        with(projectLicense)
    }

tasks.named<DowngradeJar>("downgradeJar") {
    group = taskGroup
    description =
        "Downgrades the patched jar to Java 8 bytecode, rewriting newer JDK API calls to JvmDG stubs"
    inputFile = patchJar.flatMap { it.archiveFile }
    classpath = sourceSets.main.get().compileClasspath
    archiveClassifier = "downgraded"
}

val shadeDowngradedApi =
    tasks.named<ShadeJar>("shadeDowngradedApi") {
        group = taskGroup
        description =
            "Shades the used JvmDG api stubs into the jar under net/morphismmc/retrodfu/shadow/jvmdg"
        shadePath = "net/morphismmc/retrodfu/shadow/jvmdg/"
        archiveClassifier = ""
    }

tasks.assemble { dependsOn(shadeDowngradedApi) }

val sourcesJar =
    tasks.register<Jar>("sourcesJar") {
        group = taskGroup
        description = "Sources jar: upstream DFU sources plus our patch classes"
        archiveClassifier = "sources"
        from("upstream/src/main/java")
        from(sourceSets.main.get().allSource)
        with(projectLicense)
    }

// Each signature must stand alone so a newer game cannot mask a missing API.
val gameSignatures = gameBaselines.map { (suffix, game) ->
    tasks
        .register<BuildSignatureTask>("animalsnifferSignature$suffix") {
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
    dependsOn(shadeDowngradedApi)
    setSource(zipTree(shadeDowngradedApi.flatMap { it.archiveFile }))
    include("**/*.class")
    // Classpath entries would exempt game APIs from signature checks.
    classpath = files()
}

tasks.withType<Test>().configureEach {
    useJUnit()
    testLogging {
        events(TestLogEvent.FAILED, TestLogEvent.SKIPPED)
        showExceptions = true
    }
}

val testTrees = listOf(sourceSets.test.get(), upstreamTest)
val testDowngrade =
    tasks.register<DowngradeFiles>("testDowngrade") {
        group = taskGroup
        description = "Downgrades the test classes to Java 8 bytecode"
        inputCollection = files(testTrees.map { it.output })
        classpath = files(testTrees.map { it.compileClasspath })
        // DowngradeFiles skips output declarations for input roots missing at configuration time.
        testTrees.forEach { outputs.dir(temporaryDir.resolve(it.name)) }
    }

val testPatch =
    tasks.register<PatchFiles>("testPatch") {
        group = taskGroup
        description = "Applies the same patch rules to the test classes"
        inputDirs.from(testDowngrade)
        adapterClasses.from(sourceSets.main.get().output.classesDirs)
        outputDir = layout.buildDirectory.dir("retrotest")
    }

val testUpstream =
    tasks.register<Test>("testUpstream") {
        group = taskGroup
        description =
            "Runs upstream's CodecTests and RoundtripTest on JDK 25 against the unmodified upstream jar"
        testClassesDirs = upstreamTest.output.classesDirs
        classpath = upstreamTest.runtimeClasspath
        shouldRunAfter("test")
    }

val java8Launcher = javaToolchains.launcherFor {
    languageVersion = JavaLanguageVersion.of(8)
}
val retroLanes = gameBaselines.map { (suffix, game) ->
    tasks.register<Test>("test$suffix") {
        group = taskGroup
        description = "Runs the downgraded suite on Java 8 with ${game.name} dependencies"
        javaLauncher = java8Launcher
        testClassesDirs = files(testPatch)
        classpath = files(game, testPatch, shadeDowngradedApi, retroTestRuntime)
        shouldRunAfter("test")
    }
}

tasks.check { dependsOn(testUpstream, retroLanes) }

publishing {
    repositories {
        maven {
            name = "MorphismMC"
            url = uri("https://repo.morphismmc.net/releases")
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
                name = "RetroDFU"
                description =
                    "Mojang's DataFixerUpper (DFU), repackaged to run on Java 8 with Minecraft 1.7.10 and 1.12.2."
                url = "https://github.com/morphismx/RetroDFU"
                licenses {
                    license {
                        name = "MIT License"
                        url = "https://opensource.org/licenses/MIT"
                    }
                }
                scm {
                    url = "https://github.com/morphismx/RetroDFU"
                    connection = "scm:git:https://github.com/morphismx/RetroDFU.git"
                    developerConnection = "scm:git:ssh://git@github.com/morphismx/RetroDFU.git"
                }
            }
        }
    }
}
