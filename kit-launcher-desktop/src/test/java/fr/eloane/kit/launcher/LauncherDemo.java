package fr.eloane.kit.launcher;

import fr.eloane.kit.data.DiskSet;
import fr.eloane.kit.data.PortConfig;
import java.nio.file.Path;

/**
 * Démo du lanceur :
 * <pre>
 * ./gradlew :kit-launcher-desktop:demo -Pconfig=../template/config_adf.json -Padf=<dossier>/adf
 * </pre>
 * Sans {@code -Padf}, les dossiers par défaut sont examinés (voir {@code DataDirs}).
 */
public final class LauncherDemo {

    private LauncherDemo() {
    }

    public static void main(String[] args) throws Exception {
        PortConfig config = args.length > 0
                ? PortConfig.load(Path.of(args[0]))
                : PortConfig.parse("{ \"game\": \"Démo\", \"data\": { \"download\": { \"url\": \"https://example.org\" } } }");
        DiskSet disks = PortLauncher.launch(config, PortLauncher.Options.defaults());
        System.out.println("Disquettes prêtes : " + disks);
        for (DiskSet.Disk d : disks.disks()) {
            System.out.println("  " + d.id() + " ← " + d.source() + " : " + d.adf());
        }
        System.exit(0);
    }
}
