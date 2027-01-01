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
        jvmTest.get().resources.srcDir(rootProject.file("fixtures/verified"))
        commonMain.dependencies {
            api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.10.0")
        }
        jvmTest.dependencies { implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2") }
        commonTest.dependencies { implementation(kotlin("test")) }
        jvmTest.get().resources.srcDir(rootProject.file("fixtures/reference"))
        jvmTest.get().resources.srcDir(rootProject.file("fixtures/maps"))
        jvmTest.get().resources.srcDir(rootProject.file("shared/content/props"))
    }
}

// Run contract tests against the same catalogue profiles shipped by Compose.
tasks.named<Test>("jvmTest") {
    dependsOn(":shared:exportRules")
    val profiles = rootProject.file("shared/build/generated/playerRules")
    inputs.files(profiles.resolve("creation.json"), profiles.resolve("red.json"))
    // The test host builds the Go dispatcher outside Kotlin's dependency graph.
    inputs.files(rootProject.file("../go.mod"), rootProject.file("../internal/cyberpunkred/core.json"))
    for (source in listOf("engine/cli", "../internal/cyberpunkred", "../internal/sheetrules")) {
        inputs.files(rootProject.fileTree(source) { include("*.go"); exclude("*_test.go") })
            .withPathSensitivity(PathSensitivity.RELATIVE)
    }
    systemProperty("creation.profiles", profiles.absolutePath)
}

// Optional public catalogue replay. Keep the network and the snapshot out of ordinary tests.
val wizardMatrix = providers.gradleProperty("wizardMatrix").orNull
if (wizardMatrix != null) {
    require(wizardMatrix in setOf("", "baseline")) { "Use -PwizardMatrix or -PwizardMatrix=baseline" }
    val baseline = wizardMatrix == "baseline"
    val matrix = rootProject.file("build/creation-parity/" + if (baseline) "baseline.json" else "matrix.json")
    kotlin.sourceSets.getByName("jvmTest").kotlin.srcDir(rootProject.file("parity/wizard"))
    if (baseline) {
        tasks.register<Exec>("restoreWizardBaseline") {
            val script = rootProject.file("../scripts/wizard_baseline.py")
            inputs.files(script, rootProject.file("parity/wizard-v1.json.gz"))
            outputs.file(matrix)
            commandLine(if (System.getProperty("os.name").startsWith("Windows")) "python" else "python3", script)
        }
    }
    tasks.named<Test>("jvmTest") {
        if (baseline) dependsOn("restoreWizardBaseline")
        if (baseline) {
            val origins = rootProject.file("parity/wizard-origins.json")
            inputs.file(origins)
            systemProperty("creation.origins", origins.absolutePath)
        }
        inputs.file(matrix)
        systemProperty("creation.matrix", matrix.absolutePath)
    }
}
