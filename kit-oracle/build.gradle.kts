description = "Oracle de vérification des portages (jamais livré dans un jeu) : un Amiga virtuel en Java (68000, " +
        "chip RAM, CIA, puces Agnus/Denise/Paula en OCS et AGA) qui fait tourner le code d'origine pour comparer le " +
        "portage natif image par image, pixel par pixel. Voir docs/oracle.md."

tasks.withType<Test>().configureEach {
    maxHeapSize = "2g"
}
