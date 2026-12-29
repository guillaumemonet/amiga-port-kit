// Bibliothèque commune des portages Amiga → Java du studio Eloane.
// Java 17 pour rester utilisable par les modules Android des portages (minSdk 26).

plugins {
    id("com.android.library") version "9.5.3" apply false
    id("com.android.application") version "9.5.3" apply false
    id("com.android.lint") version "9.5.3" apply false
}

allprojects {
    group = "fr.eloane.kit"
    version = "1.1.1"
    repositories {
        google()
        mavenCentral()
    }
}

/** Logo du studio, source unique pour le desktop et Android. */
val studioLogo = layout.projectDirectory.file("branding/logo.webp")
extra["studioLogo"] = studioLogo

// Modules Android : mêmes avertissements de compilation que les modules Java.
subprojects {
    plugins.withId("com.android.base") {
        tasks.withType<JavaCompile>().configureEach {
            options.compilerArgs.addAll(listOf("-Xlint:all", "-Xlint:-serial"))
        }
    }
}

// Modules Java purs (les modules Android ont leur propre build).
configure(listOf(project(":kit-amiga"), project(":kit-adf"), project(":kit-data"), project(":kit-display"), project(":kit-render2d"),
        project(":kit-launcher-desktop"),
        project(":kit-display-desktop"), project(":kit-audio"), project(":kit-audio-desktop"), project(":kit-net"), project(":kit-oracle"))) {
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

    // Licence et mentions des auteurs tiers dans chaque jar (exigées avec les binaires).
    // Un dossier par module : au même chemin, les jars se heurteraient dans un APK.
    tasks.withType<Jar>().configureEach {
        from(rootProject.files("LICENSE", "THIRD-PARTY.md")) { into("META-INF/licenses/${project.name}") }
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
        // vraie image IPF pour IpfImageTest : -Dkit.ipf=<image.ipf> -Dkit.ipf.sha256=<empreinte de l'ADF décodé>
        // vraie image de CD pour IsoImageTest : -Dkit.iso=<image.iso|.bin> -Dkit.iso.data=<dossier extrait>
        // corpus de vrais fichiers packés (jamais versionné), voir docs/depack.md : -Dkit.depack.corpus=<dossier>
        for (k in listOf("kit.lha", "kit.lha.data", "kit.iso", "kit.iso.data", "kit.ipf", "kit.ipf.sha256", "kit.depack.corpus")) {
            System.getProperty(k)?.let { systemProperty(k, it) }
        }
    }

    extensions.configure<PublishingExtension> {
        publications {
            create<MavenPublication>("maven") {
                from(components["java"])
                pom {
                    licenses {
                        license {
                            name.set("MIT")
                            url.set("https://opensource.org/license/mit")
                        }
                    }
                }
            }
        }
    }
}

// Javadoc de tout le kit en un seul site (publiée sur GitHub Pages, branche gh-pages) :
//   ./gradlew javadocSite  →  build/docs/javadoc-site
// Avec le SDK Android, les modules Android y sont aussi (android.jar et classes R générées).
val javadocSite = tasks.register<Javadoc>("javadocSite") {
    group = "documentation"
    description = "Javadoc de tous les modules du kit, en un seul site."
    setDestinationDir(layout.buildDirectory.dir("docs/javadoc-site").get().asFile)
    title = "amiga-port-kit $version"
    (options as StandardJavadocDocletOptions).apply {
        encoding = "UTF-8"
        docEncoding = "UTF-8"
        charSet = "UTF-8"
        windowTitle = "amiga-port-kit $version"
        addStringOption("Xdoclint:none", "-quiet")
    }
}

gradle.projectsEvaluated {
    javadocSite.configure {
        for (p in subprojects) {
            val sets = p.extensions.findByType<SourceSetContainer>()
            if (sets != null) {
                for (name in listOf("main", "testFixtures")) {
                    val set = sets.findByName(name) ?: continue
                    source(set.allJava)
                    classpath += set.compileClasspath + set.output
                }
            }
            val android = p.extensions.findByType<com.android.build.api.variant.LibraryAndroidComponentsExtension>()
            if (android != null) {
                source(p.fileTree("src/main/java") { include("**/*.java") })
                classpath += files(android.sdkComponents.bootClasspath)
                classpath += files(p.layout.buildDirectory.file("intermediates/compile_r_class_jar/release/generateReleaseRFile/R.jar"))
                dependsOn("${p.path}:generateReleaseRFile")
            }
        }
    }
}
