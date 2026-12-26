// Countermand's Gradle modules, laid out like Holotrace's:
//   :core   the game itself in plain Kotlin: rules, data, maps (bots, renderer and sound follow).
//           No Android code, so it builds and tests on any computer.
// Still to come, in this order (see docs/Porting.md): :pc (Linux and Windows), :app (Android), with the
// screens, match loop and networking they share in shared/.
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
rootProject.name = "Countermand"
include(":core")
