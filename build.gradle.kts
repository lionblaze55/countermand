// Plugin versions for every module, kept in step with Holotrace.
plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.1.0" apply false
    id("org.jetbrains.kotlin.jvm") version "2.1.0" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.0" apply false
    id("org.jetbrains.compose") version "1.7.3" apply false
}

// One way to lay the code out, so nobody has to think about it. This is ktfmt with Kotlin's own style guide:
//   ./gradlew format        rewrites every Kotlin file that is not laid out that way
//   ./gradlew formatCheck   only says which ones would change (the build on GitHub runs it)
val ktfmt: Configuration by configurations.creating
dependencies { ktfmt("com.facebook:ktfmt:0.54:jar-with-dependencies") { isTransitive = false } }
fun formatting(name: String, vararg flags: String) =
    tasks.register<JavaExec>(name) {
        group = "verification"
        classpath = ktfmt
        mainClass.set("com.facebook.ktfmt.cli.Main")
        val files = fileTree(rootDir) { include("*/src/**/*.kt"); exclude("**/build/**") }
        args(listOf("--kotlinlang-style") + flags + files.map { it.path })
    }
formatting("format")
formatting("formatCheck", "--dry-run", "--set-exit-if-changed")
