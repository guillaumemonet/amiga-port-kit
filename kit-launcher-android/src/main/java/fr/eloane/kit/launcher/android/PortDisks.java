package fr.eloane.kit.launcher.android;

import android.content.Context;
import fr.eloane.kit.data.DataDirs;
import fr.eloane.kit.data.DiskSet;
import fr.eloane.kit.data.PortConfig;
import fr.eloane.kit.data.PortEditions;
import fr.eloane.kit.data.Progress;
import fr.eloane.kit.data.Saves;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;

/**
 * Accès du jeu à ses disquettes et à ses sauvegardes sur Android.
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
 * <p>Un jeu publié en plusieurs éditions (disquettes, CD32…) les déclare dans
 * {@code config_adf.json} ({@code "editions"}, voir {@link PortEditions}) ; la première trouvée
 * est retenue, et {@link #edition} dit laquelle.
 *
 * <p>Dossiers examinés : {@code <files>/adf} (où vont les imports), puis
 * {@code Android/data/<paquet>/files/adf}, où l'utilisateur peut copier ses fichiers par USB.
 */
public final class PortDisks {

    private static volatile DiskSet current;
    private static volatile PortConfig edition;
    private static volatile PortConfig config;
    private static volatile PortEditions editions;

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
                    PortEditions.Found f = editions(app).scan(dirs(app), Progress.NONE);
                    edition = f.edition();
                    d = f.result().disks();
                    current = d;
                }
            }
        }
        return d;
    }

    /**
     * L'édition dont viennent les données de {@link #get} : la configuration principale, ou une
     * des éditions qu'elle nomme dans {@code "editions"} (le CD32, par exemple).
     */
    public static PortConfig edition(Context context) {
        get(context);
        return edition;
    }

    /**
     * Les sauvegardes du jeu, dans le dossier {@code saves} du stockage privé de l'application
     * (effacé avec elle à la désinstallation).
     */
    public static Saves saves(Context context) {
        return Saves.of(new File(context.getApplicationContext().getFilesDir(), Saves.DIR).toPath());
    }

    static void set(DiskSet disks, PortConfig found) {
        edition = found;
        current = disks;
    }

    /**
     * {@code config_adf.json} et les éditions qu'il nomme dans {@code "editions"}, lues dans les
     * assets de l'application.
     */
    public static PortEditions editions(Context context) {
        PortEditions e = editions;
        if (e == null) {
            Context app = context.getApplicationContext();
            try {
                e = PortEditions.load(config(app), name -> app.getAssets().open(name));
            } catch (IOException ex) {
                throw new UncheckedIOException("assets : " + ex.getMessage(), ex);
            }
            editions = e;
        }
        return e;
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
        s.gpu2d(config(context).gpu2d());
        return s;
    }

    /** Dossiers de stockage et de recherche des disquettes. */
    public static DataDirs dirs(Context context) {
        File storage = new File(context.getFilesDir(), "adf");
        File external = context.getExternalFilesDir(null);
        if (external != null) {
            // créé par l'application elle-même, pour pouvoir relire ce que l'utilisateur y copie par USB
            new File(external, "adf").mkdirs();
        }
        return external == null
                ? DataDirs.of(storage.toPath())
                : DataDirs.of(storage.toPath(), new File(external, "adf").toPath());
    }
}
