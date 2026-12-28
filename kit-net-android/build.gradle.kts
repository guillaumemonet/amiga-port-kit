// Jeu à deux sur le réseau local, côté Android : permissions et verrou multicast.
plugins {
    id("com.android.library")
    `maven-publish`
}

description = "Jeu à deux sur le réseau local, côté Android : permissions et verrou multicast."

android {
    namespace = "fr.eloane.kit.net.android"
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
    api(project(":kit-net"))
}

afterEvaluate {
    publishing {
        publications {
            create<MavenPublication>("release") {
                from(components["release"])
                artifactId = "kit-net-android"
            }
        }
    }
}
