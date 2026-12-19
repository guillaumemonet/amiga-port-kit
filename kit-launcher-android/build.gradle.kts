// Démarrage Android d'un portage : logo du studio, recherche des ADF avec barre de progression,
// écran « disquettes introuvables » (import par le sélecteur de fichiers, page de téléchargement).

plugins {
    id("com.android.library")
    `maven-publish`
}

description = "Démarrage Android d'un portage : logo du studio, recherche des ADF, import, page de téléchargement."

android {
    namespace = "fr.eloane.kit.launcher.android"
    compileSdk = 36
    resourcePrefix = "kit_"

    defaultConfig {
        // java.nio.file (lecture des ADF, kit-data) existe depuis Android 8.0.
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    publishing {
        singleVariant("release") {
            withSourcesJar()
        }
    }
}

dependencies {
    api(project(":kit-data"))
    api(project(":kit-display"))
}

/** Copie le logo du studio (branding/logo.webp) en ressource drawable kit_studio_logo. */
abstract class StudioLogoRes : DefaultTask() {
    @get:InputFile
    abstract val logo: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val dir = outputDir.get().dir("drawable-nodpi").asFile
        dir.mkdirs()
        logo.get().asFile.copyTo(File(dir, "kit_studio_logo.webp"), overwrite = true)
    }
}

val studioLogoRes = tasks.register<StudioLogoRes>("studioLogoRes") {
    logo.set(rootProject.extra["studioLogo"] as RegularFile)
}

androidComponents {
    onVariants { variant ->
        variant.sources.res?.addGeneratedSourceDirectory(studioLogoRes, StudioLogoRes::outputDir)
    }
}

afterEvaluate {
    publishing {
        publications {
            create<MavenPublication>("release") {
                from(components["release"])
                artifactId = "kit-launcher-android"
            }
        }
    }
}
