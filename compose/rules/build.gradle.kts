import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

plugins {
    kotlin("multiplatform")
    kotlin("plugin.serialization")
}

kotlin {
    jvm { compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs { browser() }
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        jvmTest.get().kotlin.srcDir(rootProject.file("engine/testing"))
        commonMain.dependencies {
            api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.10.0")
        }
        jvmTest.dependencies { implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2") }
        commonTest.dependencies { implementation(kotlin("test")) }
        jvmTest.get().resources.srcDir(rootProject.file("../native/fixtures"))
        jvmTest.get().resources.srcDir(rootProject.file("../frontend/tests/maps/fixtures/data"))
        jvmTest.get().resources.srcDir(rootProject.file("../native/androidApp/src/main/resources/maps/builtin"))
    }
}

// Run contract tests against the same catalogue profiles shipped by Compose.
tasks.named<Test>("jvmTest") {
    dependsOn(":shared:exportRules")
    val profiles = rootProject.file("shared/build/generated/playerRules")
    inputs.files(profiles.resolve("creation.json"), profiles.resolve("red.json"))
    systemProperty("creation.profiles", profiles.absolutePath)
}
