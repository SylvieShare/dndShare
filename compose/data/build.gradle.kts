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
            api(project(":rules"))
            api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
        }
        commonTest.dependencies { implementation(kotlin("test")) }
        jvmTest.dependencies { implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2") }
    }
}

// Opt in to a local, immutable snapshot. Ordinary tests never access the public service.
if (providers.gradleProperty("stockCatalogue").isPresent) {
    val source = providers.environmentVariable("DNDSHARE_STOCK_CATALOGUE").get()
    kotlin.sourceSets.getByName("jvmTest").kotlin.srcDir(rootProject.file("parity/stock"))
    tasks.named<Test>("jvmTest") {
        val snapshot = rootProject.file(source)
        val commands = rootProject.file("build/stock-parity/commands.json")
        require(snapshot.canonicalFile != commands.canonicalFile)
        outputs.file(commands)
        systemProperty("stock.commands",commands.absolutePath)
        inputs.file(snapshot)
        systemProperty("stock.catalogue", snapshot.absolutePath)
    }
}
