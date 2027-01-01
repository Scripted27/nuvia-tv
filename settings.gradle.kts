pluginManagement { repositories { google(); gradlePluginPortal(); mavenCentral() } }
dependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { google(); mavenCentral() } }
rootProject.name = "nuvia-tv"
include(":core:model", ":feature:updates", ":feature:diagnostics", ":feature:provisioning")
if (providers.gradleProperty("androidBuild").orNull == "true") {
    include(":platform:android", ":app")
    if (providers.gradleProperty("engineBuild").orNull == "true") {
        val engine = file("../nuvia-design")
        require(engine.resolve("settings.gradle.kts").isFile) { "Pinned Nuvia Design checkout required at ../nuvia-design" }
        includeBuild(engine) {
            dependencySubstitution {
                substitute(module("io.nuvia:engine-core")).using(project(":engine-core"))
                substitute(module("io.nuvia:engine-ui")).using(project(":engine-ui"))
            }
        }
        include(":design:bridge", ":feature:home", ":feature:apps", ":feature:settings", ":feature:live")
    }
}
