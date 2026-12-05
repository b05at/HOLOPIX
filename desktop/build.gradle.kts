/*
 * HOLOPIX für Linux (.deb und .rpm) – Compose for Desktop.
 * Collage-Algorithmus, Zeitplan, Ordner-Ausnahmen, Wetter, Bildschirmschoner-Darstellung und PIN-Feld
 * kommen unverändert aus der Android-App (app/…), siehe sharedFiles.
 */
plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

val appVersion: String = System.getenv("VERSION_NAME")?.takeIf { it.isNotBlank() } ?: "1.0.0"

// Plattformneutraler Code der Android-App, der unverändert mitübersetzt wird
val sharedFiles = listOf(
    "data/Photo.kt", "data/Folders.kt", "data/Http.kt", "data/WeatherApi.kt", "data/PhotoSourceApi.kt",
    "screensaver/CollageLayout.kt", "screensaver/Similarity.kt", "screensaver/CollageEngine.kt", "screensaver/Screensaver.kt", "screensaver/Widgets.kt",
    "data/Vision.kt", "display/ScheduleModel.kt", "ui/PinPad.kt", "ui/Theme.kt",
)

val syncShared by tasks.registering(Sync::class) {
    from(rootProject.file("app/src/main/java/at/b05/holopix")) { include(sharedFiles) }
    into(layout.buildDirectory.dir("shared-src/at/b05/holopix"))
}

val genVersion by tasks.registering {
    val out = layout.buildDirectory.dir("generated-res")
    inputs.property("version", appVersion)
    outputs.dir(out)
    doLast {
        val f = out.get().file("holopix-version.txt").asFile
        f.parentFile.mkdirs()
        f.writeText(appVersion)
    }
}

kotlin {
    sourceSets["main"].kotlin.srcDir(layout.buildDirectory.dir("shared-src"))
}
sourceSets["main"].resources.srcDir(genVersion)

// KI-Modelle (YuNet, U²-Net-p) aus der Android-App mitnehmen → Ressourcen unter models/
val syncModels by tasks.registering(Sync::class) {
    from(rootProject.file("app/src/main/assets/models"))
    into(layout.buildDirectory.dir("model-res/models"))
}
sourceSets["main"].resources.srcDir(files(layout.buildDirectory.dir("model-res")).builtBy(syncModels))

tasks.named("compileKotlin") { dependsOn(syncShared) }

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.8.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.json:json:20240303")
    implementation("eu.agno3.jcifs:jcifs-ng:2.1.10")
    implementation("com.drewnoakes:metadata-extractor:2.19.0")
    implementation("com.twelvemonkeys.imageio:imageio-jpeg:3.12.0")
    implementation("com.twelvemonkeys.imageio:imageio-webp:3.12.0")
    // Lokale KI (Gesichter & Hauptmotiv)
    implementation("com.microsoft.onnxruntime:onnxruntime:1.20.0")
}

// Für `./gradlew :desktop:run` beim Entwickeln
compose.desktop {
    application {
        mainClass = "at.b05.holopix.desktop.MainKt"
        jvmArgs += listOf("-Dfile.encoding=UTF-8")
    }
}

// Alle .jar-Dateien für die Linux-Pakete (packaging/build-linux.sh).
// Die Pakete bringen keine eigene Java-Laufzeit mit, sondern nutzen die der Distribution.
// ONNX Runtime ohne die Windows-/macOS-/ARM-Bibliotheken (spart ~40 MB)
val ortLinux by tasks.registering(Jar::class) {
    archiveFileName.set("onnxruntime-linux-x64.jar")
    destinationDirectory.set(layout.buildDirectory.dir("ort"))
    from({ configurations.getByName("runtimeClasspath").filter { it.name.startsWith("onnxruntime-") }.map { zipTree(it) } }) {
        exclude("ai/onnxruntime/native/win-*/**", "ai/onnxruntime/native/osx-*/**", "ai/onnxruntime/native/linux-aarch64/**")
    }
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}

val linuxLib by tasks.registering(Sync::class) {
    from(tasks.named("jar"))
    from(configurations.named("runtimeClasspath")) { exclude("onnxruntime-*.jar") }
    from(ortLinux)
    into(layout.buildDirectory.dir("linux/lib"))
}
