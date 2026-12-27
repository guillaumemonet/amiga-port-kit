description = "Fenêtre desktop d'un portage (LWJGL) : plein écran, calage 50 Hz, shaders, clavier et manettes, carte graphique."

// LWJGL : fenêtre OpenGL et manettes (GLFW) ; bibliothèques natives de la plateforme de construction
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
    "api"(project(":kit-display"))
    "implementation"(project(":kit-data"))
    // vérification et démo du rendu 2D sur la carte graphique (render2dCheck, demo2d)
    "testImplementation"(project(":kit-render2d"))
    "api"(platform("org.lwjgl:lwjgl-bom:$lwjglVersion"))
    for (m in listOf("lwjgl", "lwjgl-glfw", "lwjgl-opengl")) {
        "api"("org.lwjgl:$m")
        "runtimeOnly"("org.lwjgl:$m::$lwjglNatives")
    }
}

// Démo du mode 3D : ./gradlew :kit-display-desktop:demo3d — cube qui tourne, tir : résolution suivante
tasks.register<JavaExec>("demo3d") {
    group = "application"
    description = "Ouvre la fenêtre du kit sur un cube en 3D (GlGame)."
    classpath = project.extensions.getByType<SourceSetContainer>()["test"].runtimeClasspath
    mainClass.set("fr.eloane.kit.display.desktop.CubeDemo")
    if (project.hasProperty("gl3")) {
        args("gl3")
    }
    for (k in listOf("kit.screenshot", "kit.screenshot.after", "kit.sync")) {
        System.getProperty(k)?.let { systemProperty(k, it) }
    }
}

// Compile chaque rendu dans les deux profils d'OpenGL, sur la carte de la machine : ./gradlew :kit-display-desktop:shaderCheck
tasks.register<JavaExec>("shaderCheck") {
    group = "verification"
    description = "Compile les shaders de rendu en OpenGL 2.1 et 3.3 Core."
    classpath = project.extensions.getByType<SourceSetContainer>()["test"].runtimeClasspath
    mainClass.set("fr.eloane.kit.display.desktop.ShaderCheck")
}

// Rendu 2D (kit-render2d) sur la carte de la machine, dans les deux profils : ./gradlew :kit-display-desktop:render2dCheck
tasks.register<JavaExec>("render2dCheck") {
    group = "verification"
    description = "Compare au pixel près le rendu 2D du GPU au calcul du CPU, en OpenGL 2.1 et 3.3 Core."
    classpath = project.extensions.getByType<SourceSetContainer>()["test"].runtimeClasspath
    mainClass.set("fr.eloane.kit.display.desktop.Render2dCheck")
}

// Démo du rendu 2D : ./gradlew :kit-display-desktop:demo2d [-Pgl3] [-Psprites=20000]
tasks.register<JavaExec>("demo2d") {
    group = "application"
    description = "Des milliers de sprites en peu d'appels de dessin (kit-render2d)."
    classpath = project.extensions.getByType<SourceSetContainer>()["test"].runtimeClasspath
    mainClass.set("fr.eloane.kit.display.desktop.SpritesDemo")
    if (project.hasProperty("gl3")) {
        args("gl3")
    }
    (project.findProperty("sprites") as String?)?.let { systemProperty("sprites", it) }
    for (k in listOf("kit.screenshot", "kit.screenshot.after", "kit.sync")) {
        System.getProperty(k)?.let { systemProperty(k, it) }
    }
}

// Démo : ./gradlew :kit-display-desktop:demo — mire animée, pour essayer rendus, plein écran et manettes
tasks.register<JavaExec>("demo") {
    group = "application"
    description = "Ouvre la fenêtre du kit sur une mire animée."
    classpath = project.extensions.getByType<SourceSetContainer>()["test"].runtimeClasspath
    mainClass.set("fr.eloane.kit.display.desktop.WindowDemo")
    for (k in listOf("kit.screenshot", "kit.screenshot.after", "kit.sync")) {
        System.getProperty(k)?.let { systemProperty(k, it) }
    }
}
