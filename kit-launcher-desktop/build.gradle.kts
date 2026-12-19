description = "Démarrage desktop d'un portage : logo du studio, recherche des ADF avec barre de progression, écran « ADF manquants »."

dependencies {
    "api"(project(":kit-data"))
    "api"(project(":kit-display"))
    // Java ne lit pas le WebP nativement : greffon ImageIO.
    "implementation"("com.twelvemonkeys.imageio:imageio-webp:3.15.3")
}

// Le logo du studio (branding/logo.webp) devient la ressource fr/eloane/kit/launcher/logo.webp.
tasks.named<ProcessResources>("processResources") {
    from(rootProject.extra["studioLogo"]!!) {
        into("fr/eloane/kit/launcher")
    }
}

// Démo : ./gradlew :kit-launcher-desktop:demo -Pconfig=chemin/config_adf.json -Padf=dossier
tasks.register<JavaExec>("demo") {
    group = "application"
    description = "Lance l'écran de démarrage avec un config_adf.json."
    classpath = project.extensions.getByType<SourceSetContainer>()["test"].runtimeClasspath
    mainClass.set("fr.eloane.kit.launcher.LauncherDemo")
    systemProperty("java.awt.headless", "false")
    (project.findProperty("config") as String?)?.let { args(it) }
    (project.findProperty("adf") as String?)?.let { systemProperty("port.adf.dir", it) }
}
