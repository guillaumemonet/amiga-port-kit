package fr.eloane.kit.launcher.android;

import android.content.Context;
import fr.eloane.kit.data.DataDirs;
import fr.eloane.kit.data.DiskScanner;
import fr.eloane.kit.data.DiskSet;
import fr.eloane.kit.data.PortConfig;
import fr.eloane.kit.data.Progress;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;

/**
 * Accès du jeu à ses disquettes sur Android.
 *
 * <pre>{@code
 * // dans l'activité du jeu, lancée par PortLauncherActivity
 * DiskSet disks = PortDisks.get(this);
 * }</pre>
 *
 * <p>{@link PortLauncherActivity} remplit le cache avant de lancer le jeu. Si Android a tué puis
 * recréé le processus directement sur l'activité du jeu, {@link #get} refait la recherche
 * (rapide : les fichiers sont déjà dans le stockage de l'application).
 *
 * <p>Dossiers examinés : {@code <files>/adf} (où vont les imports), puis
 * {@code Android/data/<paquet>/files/adf}, où l'utilisateur peut copier ses fichiers par USB.
 */
public final class PortDisks {

    private static volatile DiskSet current;
    private static volatile PortConfig config;

    private PortDisks() {
    }

    /** Les disquettes du jeu (jamais null ; vide si le jeu n'en utilise pas). */
    public static DiskSet get(Context context) {
        DiskSet d = current;
        if (d == null) {
            synchronized (PortDisks.class) {
                d = current;
                if (d == null) {
                    Context app = context.getApplicationContext();
                    d = new DiskScanner(config(app), dirs(app)).scan(Progress.NONE).disks();
                    current = d;
                }
            }
        }
        return d;
    }

    static void set(DiskSet disks) {
        current = disks;
    }

    /** {@code config_adf.json}, lu dans les assets de l'application. */
    public static PortConfig config(Context context) {
        PortConfig c = config;
        if (c == null) {
            try (InputStream in = context.getAssets().open(PortConfig.FILE_NAME)) {
                c = PortConfig.load(in);
            } catch (IOException e) {
                throw new UncheckedIOException("assets/" + PortConfig.FILE_NAME + " introuvable ou illisible", e);
            }
            config = c;
        }
        return c;
    }

    /** Réglages d'affichage et de commandes (écran « Options »), dans le stockage de l'application. */
    public static fr.eloane.kit.display.DisplaySettings settings(Context context) {
        File file = new File(context.getApplicationContext().getFilesDir(), fr.eloane.kit.display.DisplaySettings.FILE_NAME);
        fr.eloane.kit.display.DisplaySettings s = fr.eloane.kit.display.DisplaySettings.load(file.toPath());
        s.threeD(config(context).render3d());
        return s;
    }

    /** Dossiers de stockage et de recherche des disquettes. */
    public static DataDirs dirs(Context context) {
        File storage = new File(context.getFilesDir(), "adf");
        File external = context.getExternalFilesDir(null);
        return external == null
                ? DataDirs.of(storage.toPath())
                : DataDirs.of(storage.toPath(), new File(external, "adf").toPath());
    }
}
