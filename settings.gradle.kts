// Countermand's Gradle modules, laid out like Holotrace's:
//   :core   the game itself in plain Kotlin: rules, data, maps, bots (renderer and sound follow).
//           No Android code, so it builds and tests on any computer.
//   :desktop a tool that plays the game off-screen on a computer and saves pictures, for checking without a phone.
//   :app     the Android app: game view, touch, buttons.
// Still to come (see docs/Porting.md): :pc (Linux), with the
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
include(":core", ":desktop", ":app")
