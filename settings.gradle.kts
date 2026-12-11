pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
    }
}

rootProject.name = "framesync"

include("backend")
include(
    "backend:domain",
    "backend:application",
    "backend:scheduling-engine",
    "backend:infrastructure",
    "backend:bootstrap",
    "backend:offline-runner",
)
