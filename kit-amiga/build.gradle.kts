description = "Formats Amiga en Java pur : dépackers (RNC, PowerPacker, Imploder, Crunch-Mania, ByteKiller, StoneCracker, " +
        "=SB=, TPWM, LZH de LHA) et exécutables à hunks. Voir docs/depack.md."

// PackFixtures (src/testFixtures) fabrique des données packées synthétiques pour les tests, ici et dans les portages :
//   testImplementation(testFixtures("fr.eloane.kit:kit-amiga:<version>"))
apply(plugin = "java-test-fixtures")

tasks.withType<Test>().configureEach {
    maxHeapSize = "2g"
}
