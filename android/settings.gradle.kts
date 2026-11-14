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

rootProject.name = "transporter"

include(":app-rider")
include(":app-driver")
include(":core:model")
include(":core:network")
include(":core:designsystem")
include(":core:map")
include(":feature:auth")
