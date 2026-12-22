description = "Lecture des images de disquettes Amiga (ADF, ADZ, IPF, ZIP) : AmigaDOS OFS/FFS et accès brut aux secteurs."

// AdfBuilder (src/testFixtures) fabrique des ADF synthétiques pour les tests, ici et dans les portages :
//   testImplementation(testFixtures("fr.eloane.kit:kit-adf:<version>"))
apply(plugin = "java-test-fixtures")

dependencies {
    // LhaArchive décode avec Lzh (kit-amiga), le même décodeur que les fichiers =SB=
    "api"(project(":kit-amiga"))
}
