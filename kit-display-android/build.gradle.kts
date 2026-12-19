// Affichage Android d'un portage : vue OpenGL ES (shaders du kit, calage 50 Hz), pad tactile, manettes.

plugins {
    id("com.android.library")
    `maven-publish`
}

description = "Affichage Android d'un portage : vue OpenGL ES, calage 50 Hz, shaders, pad tactile et manettes."

android {
    namespace = "fr.eloane.kit.display.android"
    compileSdk = 36
    resourcePrefix = "kit_"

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
    api(project(":kit-display"))
    api(project(":kit-launcher-android"))
}

afterEvaluate {
    publishing {
        publications {
            create<MavenPublication>("release") {
                from(components["release"])
                artifactId = "kit-display-android"
            }
        }
    }
}
