// Sortie son Android d'un portage : AudioTrack, pause avec l'application.
plugins {
    id("com.android.library")
    `maven-publish`
}

description = "Sortie son Android d'un portage : AudioTrack, pause avec l'application."

android {
    namespace = "fr.eloane.kit.audio.android"
    compileSdk = 36
    defaultConfig {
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
    api(project(":kit-audio"))
}

afterEvaluate {
    publishing {
        publications {
            create<MavenPublication>("release") {
                from(components["release"])
                artifactId = "kit-audio-android"
            }
        }
    }
}
