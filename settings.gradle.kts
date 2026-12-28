pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "JobHunter2"

include(":shared")
include(":rules")
include(":extraction")
include(":pages")
include(":server")
include(":evals")
include(":client")
include(":iosClient")
include(":androidApp")
