pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); mavenCentral() } }
rootProject.name = "DndSharePreview"
include(":shared", ":share-ui", ":rules", ":data")
if (providers.gradleProperty("iosOnly").orNull != "true") {
    include(":catalog", ":androidApp")
}
project(":share-ui").projectDir = file("vendor/android-share-ui/ui")
check(project(":share-ui").projectDir.resolve("build.gradle.kts").isFile) {
    "Initialize android-share-ui with git submodule update --init --recursive"
}
