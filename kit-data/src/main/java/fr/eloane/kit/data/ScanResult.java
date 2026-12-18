package fr.eloane.kit.data;

import java.nio.file.Path;
import java.util.List;

/**
 * Résultat d'une recherche de disquettes.
 *
 * @param disks    disquettes trouvées et identifiées
 * @param missing  disquettes obligatoires introuvables (vide si rien ne manque)
 * @param complete le jeu peut démarrer
 * @param searched dossiers examinés
 * @param problems fichiers candidats illisibles, avec la raison
 */
public record ScanResult(DiskSet disks, List<PortConfig.DiskSpec> missing, boolean complete,
                         List<Path> searched, List<String> problems) {

    public ScanResult {
        missing = List.copyOf(missing);
        searched = List.copyOf(searched);
        problems = List.copyOf(problems);
    }
}
