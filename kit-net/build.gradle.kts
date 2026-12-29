description = "Jeu à deux sur le réseau local à la place du câble série : recherche du maître en multicast, liaison TCP."

// Essai entre deux machines : ./gradlew :kit-net:linkCheck -Prole=master, puis -Prole=client sur l'autre
// (-Paddress=<adresse du maître> si la recherche est bloquée par le réseau ; -Pprotocol=2 d'un seul côté
// pour voir le refus d'une autre version)
tasks.register<JavaExec>("linkCheck") {
    group = "verification"
    description = "Relie deux machines et mesure la liaison (-Prole=master|client, -Paddress=<adresse du maître>)."
    classpath = project.extensions.getByType<SourceSetContainer>()["test"].runtimeClasspath
    mainClass.set("fr.eloane.kit.net.LinkCheck")
    project.findProperty("protocol")?.let { systemProperty("protocol", it) }
    args(project.findProperty("role") ?: "master")
    project.findProperty("address")?.let { args(it.toString()) }
}
