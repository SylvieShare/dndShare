plugins {
    id("com.android.application") version "9.5.1" apply false
    id("com.android.kotlin.multiplatform.library") version "9.5.1" apply false
    kotlin("plugin.serialization") version "2.4.21" apply false
    kotlin("multiplatform") version "2.4.21" apply false
    id("org.jetbrains.compose") version "1.12.2" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
}

val checkArchitecture by tasks.registering(Exec::class) {
    group = "verification"
    inputs.files(fileTree(projectDir) {
        include("*/src/commonMain/kotlin/**/*.kt", "androidApp/src/main/kotlin/**/*.kt", "*/build.gradle.kts", "scripts/architecture.mjs")
    })
    inputs.files(fileTree(projectDir) { include("parity/*.mjs", "scripts/*.mjs") })
    inputs.files(fileTree("vendor/android-share-ui/ui/src/commonMain/kotlin") { include("**/*.kt") })
    inputs.files("vendor/android-share-ui/catalog/check-components.mjs","vendor/android-share-ui/COMPONENTS.md")
    inputs.file("parity/vue-contract.json")
    inputs.files(fileTree("shared/content"), fileTree("texture/web"))
    inputs.file(rootProject.file("../design/visual-exceptions.json"))
    commandLine("node", "scripts/architecture.mjs")
}
subprojects {
    tasks.matching { it.name == "check" || it.name == "preBuild" }.configureEach {
        dependsOn(rootProject.tasks.named("checkArchitecture"))
    }
}
