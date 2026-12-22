pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); mavenCentral() } }
rootProject.name = "DndSharePreview"
include(":catalog", ":androidApp", ":shared", ":share-ui", ":rules", ":data")
project(":share-ui").projectDir = file("vendor/android-share-ui/ui")
check(project(":share-ui").projectDir.resolve("build.gradle.kts").isFile) {
    "Initialize android-share-ui with git submodule update --init --recursive"
}
