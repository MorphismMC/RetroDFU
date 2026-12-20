plugins {
    `kotlin-dsl`
    alias(libs.plugins.detekt)
    alias(libs.plugins.spotless)
}

group = "net.morphismmc.retrodfu"

repositories {
    mavenCentral()
}

detekt {
    source.setFrom(fileTree(".") { include("src/**/*.kt", "*.gradle.kts") })
}

spotless {
    kotlin {
        target("src/**/*.kt")
        ktfmt(libs.versions.ktfmt.get()).kotlinlangStyle()
    }
    kotlinGradle {
        target("*.gradle.kts")
        ktfmt(libs.versions.ktfmt.get()).kotlinlangStyle()
    }
}

dependencies {
    implementation(libs.asm)
    implementation(libs.asm.commons)
    testImplementation(libs.junit)
}

gradlePlugin {
    plugins {
        create("retrodfu") {
            id = "retrodfu"
            implementationClass = "net.morphismmc.retrodfu.RetroDFUPlugin"
        }
    }
}
