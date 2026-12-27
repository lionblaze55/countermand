// The Linux version: a window, mouse and keyboard, and sound around the same game (:core) and the same
// screens (shared/) as the Android app. Run it with
//   ./gradlew :pc:run
// and make a build to hand out, with Java inside it, with
//   ./gradlew :pc:createDistributable      (lands in pc/build/compose/binaries/main/app/)
plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    // the screens, which the Android app is built from too
    sourceSets["main"].kotlin.srcDir("../shared/src/main/kotlin")
    // the renderer's OpenGL calls through LWJGL, shared by the Linux version and the preview tool
    sourceSets["main"].kotlin.srcDir("../shared/src/desktop/kotlin")
}
// files both versions ship (the typeface)
sourceSets["main"].resources.srcDir("../shared/src/main/assets")

val lwjgl = "3.3.4"
dependencies {
    implementation(project(":core"))
    implementation(compose.desktop.currentOs)
    for (m in listOf("lwjgl", "lwjgl-glfw", "lwjgl-opengles")) {
        implementation("org.lwjgl:$m:$lwjgl")
        runtimeOnly("org.lwjgl:$m:$lwjgl:natives-linux")
    }
    implementation("org.lwjgl:lwjgl-egl:$lwjgl")   // LWJGL finds the window's OpenGL ES through it
}

compose.desktop.application {
    mainClass = "io.github.lionblaze55.countermand.pc.MainKt"
    // Java's usual garbage collector stops the game for a few milliseconds every few seconds, which is a dropped
    // frame. This one never stops it. (Java 17 doesn't know the second option.)
    jvmArgs("-XX:+UseZGC", "-XX:+IgnoreUnrecognizedVMOptions", "-XX:+ZGenerational", "-Xmx512m")
    nativeDistributions {
        packageName = "countermand"
        // the same version as the Android app
        packageVersion = Regex("versionName = \"(.+)\"").find(rootProject.file("app/build.gradle.kts").readText())!!.groupValues[1]
        modules("java.desktop", "jdk.unsupported")   // Java's sound; memory access for LWJGL
    }
}

tasks.withType<JavaExec> { workingDir = rootDir }
