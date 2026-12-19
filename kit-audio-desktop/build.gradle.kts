description = "Sortie son desktop d'un portage : OpenAL (LWJGL), Java Sound en secours."

// LWJGL : OpenAL ; bibliothèques natives de la plateforme de construction (comme kit-display-desktop)
val lwjglVersion = "3.3.6"
val lwjglNatives = run {
    val os = System.getProperty("os.name").lowercase()
    val arm = System.getProperty("os.arch") == "aarch64"
    when {
        os.contains("win") -> "natives-windows"
        os.contains("mac") -> if (arm) "natives-macos-arm64" else "natives-macos"
        else -> if (arm) "natives-linux-arm64" else "natives-linux"
    }
}

dependencies {
    "api"(project(":kit-audio"))
    "api"(platform("org.lwjgl:lwjgl-bom:$lwjglVersion"))
    for (m in listOf("lwjgl", "lwjgl-openal")) {
        "api"("org.lwjgl:$m")
        "runtimeOnly"("org.lwjgl:$m::$lwjglNatives")
    }
}

// Écoute : ./gradlew :kit-audio-desktop:listen -Pmod=<fichier.mod> — joue un module sur la sortie choisie
tasks.register<JavaExec>("listen") {
    group = "application"
    description = "Joue un module ProTracker par la sortie son du kit (-Pmod=<fichier>, -Dkit.audio=openal|javasound)."
    classpath = project.extensions.getByType<SourceSetContainer>()["test"].runtimeClasspath
    mainClass.set("fr.eloane.kit.audio.desktop.Listen")
    project.findProperty("mod")?.let { args(it.toString()) }
    System.getProperty("kit.audio")?.let { systemProperty("kit.audio", it) }
}
