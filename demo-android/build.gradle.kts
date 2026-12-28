// Application de démonstration : PortLauncherActivity, puis une activité qui liste les disquettes.
plugins {
    id("com.android.application")
}

android {
    namespace = "fr.eloane.kit.demo"
    compileSdk = 36

    defaultConfig {
        applicationId = "fr.eloane.kit.demo"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        // Vérifie aussi kit-adf / kit-data / kit-net / kit-launcher-android (API Android disponibles dès minSdk).
        checkDependencies = true
        abortOnError = true
        disable += setOf("GradleDependency", "AndroidGradlePluginVersion", "OldTargetApi", "NewerVersionAvailable")
    }
}

dependencies {
    implementation(project(":kit-display-android"))
    implementation(project(":kit-net-android"))
}
