// Countermand's Gradle modules, laid out like Holotrace's:
//   :core   the game itself in plain Kotlin: rules, data, maps, bots (renderer and sound follow).
//           No Android code, so it builds and tests on any computer.
//   :desktop a tool that plays the game off-screen on a computer and saves pictures, buttons included, for
//           checking without a phone.
//   :app     the Android app: game view, touch, buttons.
// :app and :desktop also build the screens in shared/, each against its own Compose.
//   :pc      the Linux version: window, mouse and keyboard, sound, updater.
// :pc builds the screens in shared/ as well.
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
include(":core", ":desktop", ":app", ":pc")
