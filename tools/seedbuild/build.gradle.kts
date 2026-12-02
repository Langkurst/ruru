import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

// Turns AutoEq ParametricEQ.txt files into .ruru-eq codes with Ruru's own codec (library/seed/build-seed runs it).
dependencies {
    implementation(project(":core:dsp"))
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.junit)
}

application {
    mainClass.set("io.github.langkurst.ruru.seedbuild.MainKt")
}
