pluginManagement {
    repositories {
        google()
        exclusiveContent {
            forRepository { gradlePluginPortal() }
            filter {
                includeGroup("org.jetbrains.kotlin.jvm")
                includeGroup("org.jetbrains.kotlin.plugin.compose")
            }
        }
        mavenCentral()
    }
}
dependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { google(); mavenCentral() } }
rootProject.name = "nuvia-tv"
include(":core:model", ":feature:updates", ":feature:diagnostics", ":feature:provisioning")
if (providers.gradleProperty("androidBuild").orNull == "true") {
    include(":platform:android", ":app")
    run {
        val engine = file("../nuvia-design")
        require(engine.resolve("settings.gradle.kts").isFile) { "Pinned Nuvia Design checkout required at ../nuvia-design" }
        val expectedEngine = "fc77635def47e3821da1abc111d05f2fad1b9a3f"
        val actualEngine = providers.exec {
            workingDir(engine)
            commandLine("git", "rev-parse", "HEAD")
        }.standardOutput.asText.get().trim()
        require(actualEngine == expectedEngine) {
            "Nuvia Design revision mismatch: expected $expectedEngine, found $actualEngine"
        }
        val engineChanges = providers.exec {
            workingDir(engine)
            commandLine("git", "status", "--porcelain", "--untracked-files=normal", "--", ".", ":(exclude)**/build/**", ":(exclude).gradle/**")
        }.standardOutput.asText.get().trim()
        require(engineChanges.isEmpty()) { "Nuvia Design checkout must be clean" }
        includeBuild(engine) {
            dependencySubstitution {
                substitute(module("io.nuvia:engine-core")).using(project(":engine-core"))
                substitute(module("io.nuvia:engine-ui")).using(project(":engine-ui"))
            }
        }
        include(":design:bridge", ":feature:home", ":feature:apps", ":feature:settings", ":feature:live")
    }
}
