pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

rootProject.name = "amiga-port-kit"

include("kit-amiga", "kit-adf", "kit-data", "kit-display", "kit-render2d", "kit-launcher-desktop", "kit-display-desktop",
        "kit-audio", "kit-audio-desktop", "kit-net", "kit-oracle")

// Modules Android : seulement si un SDK est disponible (local.properties ou ANDROID_HOME),
// pour que le build desktop fonctionne aussi sur une machine sans Android.
val sdk = run {
    val local = file("local.properties")
    val props = java.util.Properties()
    if (local.isFile) local.inputStream().use { props.load(it) }
    props.getProperty("sdk.dir") ?: System.getenv("ANDROID_HOME") ?: System.getenv("ANDROID_SDK_ROOT")
}
if (sdk != null && file(sdk).isDirectory) {
    include("kit-launcher-android", "kit-display-android", "kit-audio-android", "kit-net-android", "demo-android")
} else {
    logger.lifecycle("amiga-port-kit : pas de SDK Android, modules Android ignorés")
}
