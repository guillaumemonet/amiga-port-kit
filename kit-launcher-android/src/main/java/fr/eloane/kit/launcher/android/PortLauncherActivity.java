package fr.eloane.kit.launcher.android;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.OpenableColumns;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import fr.eloane.kit.data.DataDirs;
import fr.eloane.kit.data.DiskDownloader;
import fr.eloane.kit.data.DiskImporter;
import fr.eloane.kit.data.DiskScanner;
import fr.eloane.kit.data.DiskSet;
import fr.eloane.kit.data.PortConfig;
import fr.eloane.kit.data.ScanResult;
import fr.eloane.kit.display.DisplaySettings;
import fr.eloane.kit.display.OptionList;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;

/**
 * Activité de démarrage commune des portages Android : logo du studio pendant la recherche des
 * disquettes, barre de progression, puis écran d'aide si elles manquent.
 *
 * <p>À déclarer comme activité de lancement dans le manifeste du portage :
 * <pre>{@code
 * <activity android:name="fr.eloane.kit.launcher.android.PortLauncherActivity"
 *           android:theme="@style/kit_LauncherTheme"
 *           android:configChanges="orientation|screenSize|screenLayout|keyboardHidden"
 *           android:exported="true">
 *     <intent-filter>
 *         <action android:name="android.intent.action.MAIN" />
 *         <category android:name="android.intent.category.LAUNCHER" />
 *     </intent-filter>
 *     <meta-data android:name="fr.eloane.kit.GAME_ACTIVITY" android:value="mon.jeu.GameActivity" />
 *     <!-- facultatif : durée minimale du logo en millisecondes (1500 par défaut) -->
 *     <meta-data android:name="fr.eloane.kit.MIN_SPLASH_MS" android:value="1500" />
 * </activity>
 * }</pre>
 *
 * Le fichier {@code config_adf.json} va dans {@code src/main/assets/}. L'activité du jeu récupère
 * ses disquettes avec {@link PortDisks#get}. Pour un autre enchaînement, surcharger
 * {@link #onDisksReady}.
 */
public class PortLauncherActivity extends Activity {

    /** Meta-data : nom complet de l'activité du jeu. */
    public static final String META_GAME_ACTIVITY = "fr.eloane.kit.GAME_ACTIVITY";
    /** Meta-data : durée minimale d'affichage du logo, en millisecondes. */
    public static final String META_MIN_SPLASH = "fr.eloane.kit.MIN_SPLASH_MS";

    private static final int REQUEST_IMPORT = 0x4adf;
    private static final long DEFAULT_MIN_SPLASH_MS = 1500;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    private PortConfig config;
    private DataDirs dirs;
    private ProgressStripView strip;
    private TextView status;
    private TextView info;
    private final List<Button> buttons = new ArrayList<>();

    /** Avancement réel du travail en cours, lu par l'animation. */
    private volatile float work;
    private volatile String statusText = "";
    private boolean finished;
    /** « Options » demandé sur l'écran de démarrage. */
    private boolean optionsAsked;

    // ------------------------------------------------------------------ cycle de vie

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        config = PortDisks.config(this);
        dirs = PortDisks.dirs(this);
        showSplash();
        startSplashScan();
    }

    @Override
    protected void onDestroy() {
        finished = true;
        worker.shutdownNow();
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    /**
     * Les disquettes sont prêtes. Par défaut : lance l'activité déclarée par la meta-data
     * {@value #META_GAME_ACTIVITY} et ferme le lanceur.
     */
    protected void onDisksReady(DiskSet disks) {
        String game = meta(META_GAME_ACTIVITY);
        if (game == null) {
            Toast.makeText(this, R.string.kit_no_game_activity, Toast.LENGTH_LONG).show();
            return;
        }
        Intent i = new Intent().setClassName(this, game);
        startActivity(i);
        finish();
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }

    // ------------------------------------------------------------------ écran de démarrage

    private void showSplash() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(getColor(R.color.kit_background));

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.kit_studio_logo);
        logo.setAdjustViewBounds(true);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        // 70 % du petit côté de l'écran, sans dépasser 45 % du grand (paysage) : même taille relative partout.
        int w = getResources().getDisplayMetrics().widthPixels;
        int h = getResources().getDisplayMetrics().heightPixels;
        int logoWidth = (int) Math.min(Math.min(w, h) * 0.70f, Math.max(w, h) * 0.45f);
        root.addView(logo, new FrameLayout.LayoutParams(logoWidth, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        status = text(12, R.color.kit_muted, Typeface.NORMAL);
        FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
        sp.setMargins(dp(16), 0, dp(16), dp(14));
        root.addView(status, sp);

        TextView options = text(14, R.color.kit_cyan, Typeface.BOLD);
        options.setText(OptionList.text("options"));
        options.setPadding(dp(16), dp(12), dp(16), dp(12));
        options.setOnClickListener(v -> {
            optionsAsked = true;
            options.setText(OptionList.text("options").concat(" …"));
        });
        root.addView(options, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END));

        strip = new ProgressStripView(this);
        root.addView(strip, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4), Gravity.BOTTOM));

        setContentView(applyInsets(root));
    }

    /**
     * Recherche avec le logo. La barre affiche le plus petit de l'avancement réel et du temps
     * écoulé rapporté à la durée minimale : elle se remplit régulièrement même quand la recherche
     * est instantanée, et n'arrive au bout que lorsque tout est prêt.
     */
    /** Ressource du format {@code "files"} (dossier de fichiers) ou des disquettes. */
    private int res(int disks, int files) {
        return config != null && config.data().usesFiles() ? files : disks;
    }

    private void startSplashScan() {
        long start = SystemClock.uptimeMillis();
        long min = minSplashMs();
        statusText = getString(res(R.string.kit_searching, R.string.kit_files_searching));
        Runnable frame = new Runnable() {
            @Override
            public void run() {
                if (finished) {
                    return;
                }
                float time = min == 0 ? 1f : (SystemClock.uptimeMillis() - start) / (float) min;
                strip.setFraction(Math.min(work, time));
                status.setText(statusText);
                strip.postOnAnimation(this);
            }
        };
        strip.postOnAnimation(frame);

        worker.execute(() -> {
            ScanResult r = new DiskScanner(config, dirs).scan((f, name) -> {
                work = (float) f * 0.999f;
                statusText = name.isEmpty() ? getString(res(R.string.kit_searching, R.string.kit_files_searching)) : getString(R.string.kit_reading, name);
            });
            work = 1f;
            statusText = r.complete() ? getString(R.string.kit_ready) : "";
            long left = min - (SystemClock.uptimeMillis() - start);
            SystemClock.sleep(Math.max(0, left) + 120);
            main.post(() -> {
                if (finished) {
                    return;
                }
                strip.removeCallbacks(frame);
                strip.setFraction(1f);
                done(r, null);
            });
        });
    }

    private void done(ScanResult r, String message) {
        if (r.complete()) {
            PortDisks.set(r.disks());
            if (optionsAsked) {
                optionsAsked = false;
                showOptions(OptionList.text("play"), () -> onDisksReady(r.disks()));
            } else {
                onDisksReady(r.disks());
            }
        } else {
            showMissing(r, message);
        }
    }

    // ------------------------------------------------------------------ disquettes manquantes

    private void showMissing(ScanResult r, String message) {
        buttons.clear();
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(getColor(R.color.kit_background));

        ScrollView scroll = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(24), dp(16), dp(24), dp(24));
        scroll.addView(col);

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.kit_studio_logo);
        logo.setAdjustViewBounds(true);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        col.addView(logo, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(110)));

        col.addView(spaced(text(21, R.color.kit_text, Typeface.BOLD), getString(res(R.string.kit_missing_title, R.string.kit_files_missing_title)), 12));
        col.addView(spaced(text(14, R.color.kit_text, Typeface.NORMAL), getString(res(R.string.kit_missing_intro, R.string.kit_files_missing_intro), config.game()), 8));
        String missing = r.missing().isEmpty() ? getString(res(R.string.kit_missing_none, R.string.kit_files_missing_none))
                : getString(R.string.kit_missing_list, r.missing().stream().map(PortConfig.DiskSpec::label)
                        .collect(Collectors.joining(", ")));
        col.addView(spaced(text(14, R.color.kit_missing, Typeface.BOLD), missing, 6));

        info = text(13, R.color.kit_muted, Typeface.NORMAL);
        col.addView(spaced(info, message == null ? "" : message, 12));

        PortConfig.Download download = config.data().download().filter(PortConfig.Download::enabled).orElse(null);
        // Téléchargement direct : seulement si l'application déclare la permission INTERNET.
        boolean direct = download != null && download.direct()
                && checkSelfPermission(android.Manifest.permission.INTERNET) == PackageManager.PERMISSION_GRANTED;
        String desc = null;
        if (download != null) {
            String host = direct ? download.files().get(0).url().getHost() : download.url().getHost();
            desc = (download.description().trim().isEmpty() ? "" : download.description() + " — ") + host;
        }
        if (direct) {
            col.addView(button(getString(res(R.string.kit_fetch, R.string.kit_files_fetch)), true, v -> fetch(download)), buttonParams(16));
            col.addView(spaced(text(12, R.color.kit_muted, Typeface.NORMAL), desc, 6));
        }
        if (config.data().localImport()) {
            col.addView(button(getString(R.string.kit_import), !direct, v -> pickFiles()), buttonParams(direct ? 12 : 16));
        }
        if (download != null && !direct) {
            col.addView(button(getString(R.string.kit_download), !config.data().localImport(), v -> openDownload(download.url())),
                    buttonParams(10));
            col.addView(spaced(text(12, R.color.kit_muted, Typeface.NORMAL), desc, 6));
        }
        if (download != null && download.sources().isPresent()) {
            // lien vers les sources officielles (licence libre, données comprises)
            java.net.URI src = download.sources().get();
            TextView link = text(13, R.color.kit_cyan, Typeface.NORMAL);
            link.setPaintFlags(link.getPaintFlags() | android.graphics.Paint.UNDERLINE_TEXT_FLAG);
            link.setOnClickListener(v -> openDownload(src));
            col.addView(spaced(link, getString(R.string.kit_sources, src.getHost() + src.getPath()), 10));
        }
        col.addView(button(OptionList.text("options"), false,
                v -> showOptions(OptionList.text("back"), () -> showMissing(r, message))), buttonParams(10));
        col.addView(button(getString(R.string.kit_retry), false, v -> rescan(null)), buttonParams(10));
        col.addView(button(getString(R.string.kit_quit), false, v -> finish()), buttonParams(10));
        // le studio, sur chaque portage (pas de don dans le jeu : seulement un lien vers son site)
        java.net.URI studio = java.net.URI.create(getString(R.string.kit_studio_url));
        TextView studioLink = text(12, R.color.kit_muted, Typeface.NORMAL);
        studioLink.setOnClickListener(v -> openDownload(studio));
        col.addView(spaced(studioLink, getString(R.string.kit_studio, studio.getHost()), 16));
        if (dirs.search().size() > 1) {
            col.addView(spaced(text(12, R.color.kit_muted, Typeface.NORMAL),
                    getString(R.string.kit_copy_hint, dirs.search().get(1).toString()), 16));
        }

        root.addView(scroll, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        strip = new ProgressStripView(this);
        root.addView(strip, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4), Gravity.BOTTOM));
        setContentView(applyInsets(root));
    }

    // ------------------------------------------------------------------ options

    /** Écran « Options » ; les réglages sont enregistrés à chaque changement. */
    private void showOptions(String primary, Runnable done) {
        buttons.clear();
        DisplaySettings settings = PortDisks.settings(this);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(getColor(R.color.kit_background));
        ScrollView scroll = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(24), dp(12), dp(24), dp(24));
        scroll.addView(col);

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.kit_studio_logo);
        logo.setAdjustViewBounds(true);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        col.addView(logo, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(70)));
        col.addView(spaced(text(21, R.color.kit_text, Typeface.BOLD), OptionList.text("options"), 8));

        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        col.addView(list);
        fillOptions(list, settings);

        col.addView(button(primary, true, v -> done.run()), buttonParams(20));
        col.addView(button(getString(R.string.kit_quit), false, v -> finish()), buttonParams(10));
        root.addView(scroll, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(applyInsets(root));
        if (list.getChildCount() > 1) {
            list.getChildAt(1).requestFocus();
        }
    }

    /** Les lignes d'options ; refaites après chaque changement (certaines dépendent des autres). */
    private void fillOptions(LinearLayout list, DisplaySettings settings) {
        View focused = list.findFocus();
        String focusedKey = focused != null && focused.getTag() instanceof String k ? k : null;
        list.removeAllViews();
        String section = null;
        View refocus = null;
        for (OptionList.Option o : OptionList.android(settings)) {
            if (!o.section().equals(section)) {
                section = o.section();
                TextView h = text(12, R.color.kit_cyan, Typeface.BOLD);
                h.setAllCaps(true);
                list.addView(spaced(h, section, 18));
            }
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(8), dp(6), dp(4), dp(6));
            row.setFocusable(true);
            row.setTag(o.key());
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(8));
            bg.setColor(0x00000000);
            row.setBackground(bg);
            row.setOnFocusChangeListener((v, has) -> bg.setColor(has ? 0xFF0A2C4A : 0x00000000));

            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            TextView label = text(15, R.color.kit_text, Typeface.NORMAL);
            label.setText(o.label());
            texts.addView(label);
            if (!o.hint().isEmpty()) {
                TextView hint = text(12, R.color.kit_muted, Typeface.NORMAL);
                hint.setText(o.hint());
                texts.addView(hint);
            }
            row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView less = text(22, R.color.kit_cyan, Typeface.BOLD);
            less.setText("‹");
            less.setPadding(dp(14), 0, dp(6), 0);
            TextView value = text(15, R.color.kit_text, Typeface.BOLD);
            value.setText(o.value());
            value.setGravity(Gravity.CENTER);
            TextView more = text(22, R.color.kit_cyan, Typeface.BOLD);
            more.setText("›");
            more.setPadding(dp(6), 0, dp(14), 0);
            row.addView(less);
            row.addView(value, new LinearLayout.LayoutParams(dp(130), ViewGroup.LayoutParams.WRAP_CONTENT));
            row.addView(more);

            Runnable changed = () -> {
                settings.save();
                fillOptions(list, settings);
            };
            less.setOnClickListener(v -> {
                o.previous();
                changed.run();
            });
            View.OnClickListener next = v -> {
                o.next();
                changed.run();
            };
            more.setOnClickListener(next);
            row.setOnClickListener(next);
            // manette ou clavier : gauche et droite changent la valeur
            row.setOnKeyListener((v, code, e) -> {
                if (e.getAction() != android.view.KeyEvent.ACTION_DOWN) {
                    return false;
                }
                if (code == android.view.KeyEvent.KEYCODE_DPAD_LEFT) {
                    o.previous();
                } else if (code == android.view.KeyEvent.KEYCODE_DPAD_RIGHT) {
                    o.next();
                } else {
                    return false;
                }
                changed.run();
                return true;
            });
            list.addView(row);
            if (o.key().equals(focusedKey)) {
                refocus = row;
            }
        }
        if (refocus != null) {
            refocus.requestFocus();
        }
    }

    private void pickFiles() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*")
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try {
            startActivityForResult(i, REQUEST_IMPORT);
        } catch (ActivityNotFoundException e) {
            info.setText(e.getMessage());
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_IMPORT || resultCode != RESULT_OK || data == null) {
            return;
        }
        List<Uri> uris = new ArrayList<>();
        if (data.getClipData() != null) {
            for (int k = 0; k < data.getClipData().getItemCount(); k++) {
                uris.add(data.getClipData().getItemAt(k).getUri());
            }
        } else if (data.getData() != null) {
            uris.add(data.getData());
        }
        if (!uris.isEmpty()) {
            importUris(uris);
        }
    }

    private void importUris(List<Uri> uris) {
        setBusy(true);
        worker.execute(() -> {
            DiskImporter importer = new DiskImporter(dirs.storage(), config);
            int written = 0;
            List<String> problems = new ArrayList<>();
            for (int k = 0; k < uris.size(); k++) {
                Uri u = uris.get(k);
                String name = displayName(u);
                float f = (float) k / uris.size();
                main.post(() -> {
                    strip.setFraction(f);
                    info.setText(getString(R.string.kit_importing, name));
                });
                try (InputStream in = getContentResolver().openInputStream(u)) {
                    if (in == null) {
                        problems.add(name);
                        continue;
                    }
                    DiskImporter.Result r = importer.importStream(name, in);
                    written += r.written().size();
                    problems.addAll(r.problems());
                } catch (Exception e) {
                    problems.add(name + " : " + e.getMessage());
                }
            }
            String msg = written == 0 ? getString(res(R.string.kit_nothing_imported, R.string.kit_files_nothing_imported)) : getResources().getQuantityString(res(R.plurals.kit_imported, R.plurals.kit_files_imported), written, written);
            if (!problems.isEmpty()) {
                msg += "\n" + problems.stream().limit(3).collect(Collectors.joining("\n"));
            }
            String m = msg;
            main.post(() -> rescan(m));
        });
    }

    /** Téléchargement direct ({@code data.download.files}), demandé par l'utilisateur. */
    private void fetch(PortConfig.Download d) {
        setBusy(true);
        worker.execute(() -> {
            DiskImporter.Result r = new DiskDownloader(dirs.storage(), "amiga-port-kit (" + config.id() + ")", config)
                    .download(d.files(), (f, name) -> main.post(() -> {
                        strip.setFraction((float) f);
                        if (!name.isEmpty()) {
                            info.setText(getString(R.string.kit_fetching, name));
                        }
                    }));
            int written = r.written().size();
            String msg = written > 0 ? getResources().getQuantityString(res(R.plurals.kit_imported, R.plurals.kit_files_imported), written, written)
                    : getString(r.problems().isEmpty() ? res(R.string.kit_nothing_imported, R.string.kit_files_nothing_imported) : R.string.kit_fetch_failed);
            if (!r.problems().isEmpty()) {
                msg += "\n" + r.problems().stream().limit(3).collect(Collectors.joining("\n"));
            }
            String m = msg;
            main.post(() -> rescan(m));
        });
    }

    private void rescan(String message) {
        setBusy(true);
        worker.execute(() -> {
            ScanResult r = new DiskScanner(config, dirs).scan((f, name) -> main.post(() -> {
                strip.setFraction((float) f);
                if (!name.isEmpty()) {
                    info.setText(getString(R.string.kit_reading, name));
                }
            }));
            if (r.complete()) {
                SystemClock.sleep(250);
            }
            main.post(() -> {
                if (!finished) {
                    done(r, message);
                }
            });
        });
    }

    private void openDownload(java.net.URI url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url.toString())));
        } catch (ActivityNotFoundException e) {
            ClipboardManager cb = getSystemService(ClipboardManager.class);
            if (cb != null) {
                cb.setPrimaryClip(ClipData.newPlainText("url", url.toString()));
            }
            info.setText(getString(R.string.kit_browser_failed, url.toString()));
        }
    }

    private void setBusy(boolean busy) {
        for (Button b : buttons) {
            b.setEnabled(!busy);
            b.setAlpha(busy ? 0.5f : 1f);
        }
    }

    // ------------------------------------------------------------------ utilitaires

    private String displayName(Uri u) {
        try (Cursor c = getContentResolver().query(u, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && !c.isNull(0)) {
                return c.getString(0);
            }
        } catch (RuntimeException e) {
            // nom inconnu
        }
        String last = u.getLastPathSegment();
        return last == null ? "disk.adf" : last;
    }

    private String meta(String key) {
        try {
            ActivityInfo ai = getPackageManager().getActivityInfo(getComponentName(), PackageManager.GET_META_DATA);
            return ai.metaData == null ? null : ai.metaData.get(key) == null ? null : String.valueOf(ai.metaData.get(key));
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    private long minSplashMs() {
        String v = meta(META_MIN_SPLASH);
        try {
            return v == null ? DEFAULT_MIN_SPLASH_MS : Math.max(0, Long.parseLong(v.trim()));
        } catch (NumberFormatException e) {
            return DEFAULT_MIN_SPLASH_MS;
        }
    }

    private TextView text(float sp, int color, int style) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(getColor(color));
        t.setTypeface(Typeface.create(Typeface.SANS_SERIF, style));
        return t;
    }

    private View spaced(TextView t, String s, int topDp) {
        t.setText(s);
        t.setPadding(0, dp(topDp), 0, 0);
        return t;
    }

    private Button button(String label, boolean primary, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        b.setTextColor(getColor(primary ? R.color.kit_background : R.color.kit_text));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(8));
        if (primary) {
            bg.setColor(getColor(R.color.kit_cyan));
        } else {
            bg.setColor(0x00000000);
            bg.setStroke(dp(1), getColor(R.color.kit_cyan));
        }
        b.setBackground(bg);
        b.setStateListAnimator(null);
        b.setOnClickListener(l);
        buttons.add(b);
        return b;
    }

    private LinearLayout.LayoutParams buttonParams(int topDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        p.topMargin = dp(topDp);
        return p;
    }

    /** Écran bord à bord (Android 15+) : le contenu évite les barres système. */
    private View applyInsets(View root) {
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int l;
            int t;
            int r;
            int b;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                l = i.left;
                t = i.top;
                r = i.right;
                b = i.bottom;
            } else {
                l = insets.getSystemWindowInsetLeft();
                t = insets.getSystemWindowInsetTop();
                r = insets.getSystemWindowInsetRight();
                b = insets.getSystemWindowInsetBottom();
            }
            v.setPadding(l, t, r, b);
            return insets;
        });
        return root;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
