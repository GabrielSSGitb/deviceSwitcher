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

rootProject.name = "DeviceSwitcher"

include(":app")

include(":core:model")
include(":core:common")
include(":core:designsystem")
include(":core:data")

include(":discovery:api")
include(":discovery:network")
include(":discovery:bluetooth")

include(":control:api")
include(":control:protocols")

include(":feature:radar")
include(":feature:devicedetail")
include(":feature:settings")

include(":agent-desktop")
