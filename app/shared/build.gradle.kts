import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.android.kmp.library)
}

// The screens and the connection controller every Ruru app shares.
kotlin {
    jvm("desktop") {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    androidLibrary {
        namespace = "io.github.langkurst.ruru.shared"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
        androidResources { enable = true }
    }
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "RuruShared"
            isStatic = true
        }
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":core:session"))
            api(project(":core:vendors"))
            api(project(":core:dsp"))
            api(project(":core:sleep"))
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.ui)
            implementation(libs.compose.resources)
            // The library's answers (a list of shared equaliser profiles) are read as JSON.
            implementation(libs.kotlinx.serialization.json)
        }
        // Reads pw-dump's JSON for the Linux equaliser (a library the app already ships).
        // Computers and iPhones draw with the same library (Skia), so they share that code.
        val skiko = "src/skikoMain/kotlin"
        iosMain { kotlin.srcDir(skiko) }
        val desktopMain by getting {
            kotlin.srcDir(skiko)
            dependencies {
                implementation(libs.kotlinx.serialization.json)
                implementation(libs.jna) // the administrator prompt for the Equalizer APO installer (ShellExecuteEx)
            }
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }
        // The wide layout is tested by drawing it off screen (an ImageComposeScene), which needs the native renderer.
        val desktopTest by getting {
            dependencies { implementation(compose.desktop.currentOs) }
        }
    }
}

// RURU_VERSION in common code comes from gradle.properties, so the apps and installers agree.
val ruruVersion: String = providers.gradleProperty("ruru.version").get()
val generateVersion by tasks.registering {
    val out = layout.buildDirectory.dir("generated/ruru/kotlin")
    val version = ruruVersion
    inputs.property("version", version)
    outputs.dir(out)
    doLast {
        val file = out.get().file("io/github/langkurst/ruru/app/RuruVersion.kt").asFile
        file.parentFile.mkdirs()
        file.writeText("package io.github.langkurst.ruru.app\n\n/** Generated from gradle.properties (ruru.version). */\nconst val RURU_VERSION = \"$version\"\n")
    }
}
kotlin.sourceSets.commonMain { kotlin.srcDir(generateVersion) }

compose.resources {
    publicResClass = true
    packageOfResClass = "io.github.langkurst.ruru.ui.res"
}

// Only phones play the sleep recordings (Android and iPhone Sleep). Leaving them out of the desktop jar keeps
// 2.7 MB out of every Windows, Mac and Linux installer.
tasks.named<Jar>("desktopJar") { exclude("**/files/sleep/*.m4a") }

// A failed test shows its whole stack in the CI log, not only the line it failed on.
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    testLogging {
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showStackTraces = true
    }
}
