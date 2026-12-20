// Bibliothèque commune des portages Amiga → Java du studio Eloane.
// Java 17 pour rester utilisable par les modules Android des portages (minSdk 26).

plugins {
    id("com.android.library") version "9.5.3" apply false
    id("com.android.application") version "9.5.3" apply false
    id("com.android.lint") version "9.5.3" apply false
}

allprojects {
    group = "fr.eloane.kit"
    version = "0.9.0"
    repositories {
        google()
        mavenCentral()
    }
}

/** Logo du studio, source unique pour le desktop et Android. */
val studioLogo = layout.projectDirectory.file("branding/logo.webp")
extra["studioLogo"] = studioLogo

// Modules Java purs (les modules Android ont leur propre build).
configure(listOf(project(":kit-amiga"), project(":kit-adf"), project(":kit-data"), project(":kit-display"), project(":kit-launcher-desktop"),
        project(":kit-display-desktop"), project(":kit-audio"), project(":kit-audio-desktop"))) {
    apply(plugin = "java-library")
    apply(plugin = "maven-publish")
    // Avec Android, le lint de demo-android vérifie aussi ces modules (API disponibles dès minSdk 26).
    if (rootProject.findProject(":kit-launcher-android") != null && !name.endsWith("-desktop")) {
        apply(plugin = "com.android.lint")
    }

    extensions.configure<JavaPluginExtension> {
        withSourcesJar()
        withJavadocJar()
    }

    tasks.withType<JavaCompile>().configureEach {
        options.release.set(17)
        options.encoding = "UTF-8"
        options.compilerArgs.addAll(listOf("-Xlint:all", "-Xlint:-serial"))
    }

    tasks.withType<Javadoc>().configureEach {
        (options as StandardJavadocDocletOptions).apply {
            encoding = "UTF-8"
            addStringOption("Xdoclint:none", "-quiet")
        }
    }

    dependencies {
        "testImplementation"(platform("org.junit:junit-bom:5.11.4"))
        "testImplementation"("org.junit.jupiter:junit-jupiter")
        "testRuntimeOnly"("org.junit.platform:junit-platform-launcher")
    }

    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
        systemProperty("java.awt.headless", System.getProperty("java.awt.headless", "true"))
        // vraie archive LHA pour LhaArchiveTest : -Dkit.lha=<archive.lha> -Dkit.lha.data=<dossier extrait>
        // vraie image de CD pour IsoImageTest : -Dkit.iso=<image.iso|.bin> -Dkit.iso.data=<dossier extrait>
        // corpus de vrais fichiers packés (jamais versionné), voir docs/depack.md : -Dkit.depack.corpus=<dossier>
        for (k in listOf("kit.lha", "kit.lha.data", "kit.iso", "kit.iso.data", "kit.depack.corpus")) {
            System.getProperty(k)?.let { systemProperty(k, it) }
        }
    }

    extensions.configure<PublishingExtension> {
        publications {
            create<MavenPublication>("maven") {
                from(components["java"])
            }
        }
    }
}
