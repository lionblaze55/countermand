// The desktop preview: plays a battle off-screen with the real game code and saves pictures of it, the
// buttons included. The board is drawn with OpenGL ES through LWJGL, the buttons with Compose for Desktop
// from the same files the phone uses (shared/), and the two are laid over each other. Run it with
//   ./gradlew :desktop:run          (PNGs land in desktop/out/)
plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
    application
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    // the screens the phone shows, built here against Compose for Desktop
    sourceSets["main"].kotlin.srcDir("../shared/src/main/kotlin")
    // the renderer's OpenGL calls through LWJGL, shared by the Linux version and the preview tool
    sourceSets["main"].kotlin.srcDir("../shared/src/desktop/kotlin")
}

val lwjgl = "3.3.4"
val natives = "natives-linux"

dependencies {
    implementation(project(":core"))
    implementation(compose.desktop.currentOs)
    implementation("org.lwjgl:lwjgl:$lwjgl")
    implementation("org.lwjgl:lwjgl-egl:$lwjgl")
    implementation("org.lwjgl:lwjgl-opengles:$lwjgl")
    runtimeOnly("org.lwjgl:lwjgl:$lwjgl:$natives")
    runtimeOnly("org.lwjgl:lwjgl-opengles:$lwjgl:$natives")
}

application {
    mainClass.set("io.github.lionblaze55.countermand.desktop.PreviewKt")
}

// Mesa's EGL picks its platform from this: "surfaceless" draws without a window or display.
tasks.named<JavaExec>("run") {
    environment("EGL_PLATFORM", "surfaceless")
    workingDir = rootDir
}
