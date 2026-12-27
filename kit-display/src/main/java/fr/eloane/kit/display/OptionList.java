package fr.eloane.kit.display;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

/**
 * Le contenu de l'écran « Options » du lanceur, commun au desktop et à Android : chaque
 * plateforme le dessine à sa façon. Les textes sont en français ou en anglais selon la langue
 * du système.
 */
public final class OptionList {

    private OptionList() {
    }

    /** Une option : un libellé, des valeurs, la valeur choisie. */
    public static final class Option {
        private final String section;
        private final String key;
        private final List<String> values;
        private final IntSupplier get;
        private final IntConsumer set;

        Option(String section, String key, List<String> values, IntSupplier get, IntConsumer set) {
            this.section = section;
            this.key = key;
            this.values = List.copyOf(values);
            this.get = get;
            this.set = set;
        }

        /** Titre de la rubrique (« Affichage », « Commandes »). */
        public String section() {
            return text("section." + section);
        }

        public String key() {
            return key;
        }

        public String label() {
            return text(key);
        }

        /** Une phrase d'explication. */
        public String hint() {
            return text(key + ".hint");
        }

        public List<String> values() {
            return values;
        }

        public int index() {
            return Math.max(0, Math.min(values.size() - 1, get.getAsInt()));
        }

        public String value() {
            return values.get(index());
        }

        public void select(int i) {
            set.accept(Math.floorMod(i, values.size()));
        }

        public void next() {
            select(index() + 1);
        }

        public void previous() {
            select(index() - 1);
        }
    }

    /**
     * Les options du desktop.
     *
     * @param monitors    libellés des écrans, l'écran principal en premier
     * @param resolutions résolutions {largeur, hauteur} de l'écran choisi, sans doublon
     */
    public static List<Option> desktop(DisplaySettings s, List<String> monitors, List<int[]> resolutions) {
        List<Option> list = new ArrayList<>();
        list.add(new Option("display", "mode", List.of(text("mode.window"), text("mode.fullscreen")),
                () -> s.fullscreen() ? 1 : 0, i -> s.fullscreen(i == 1)));
        if (monitors.size() > 1) {
            list.add(new Option("display", "monitor", monitors, s::monitor, s::monitor));
        }
        List<String> res = new ArrayList<>();
        res.add(text("resolution.desktop"));
        for (int[] r : resolutions) {
            res.add(r[0] + " × " + r[1]);
        }
        list.add(new Option("display", "resolution", res, () -> {
            for (int i = 0; i < resolutions.size(); i++) {
                if (resolutions.get(i)[0] == s.fullscreenWidth() && resolutions.get(i)[1] == s.fullscreenHeight()) {
                    return i + 1;
                }
            }
            return 0;
        }, i -> {
            if (i == 0) {
                s.fullscreenSize(0, 0);
            } else {
                s.fullscreenSize(resolutions.get(i - 1)[0], resolutions.get(i - 1)[1]);
            }
        }));
        List<String> scales = new ArrayList<>();
        scales.add(text("window.auto"));
        for (int k = 1; k <= 6; k++) {
            scales.add("× " + k);
        }
        list.add(new Option("display", "window", scales, s::windowScale, s::windowScale));
        addPicture(list, s);
        list.add(new Option("controls", "gamepads", List.of(text("on"), text("off")),
                () -> s.gamepads() ? 0 : 1, i -> s.gamepads(i == 0)));
        return list;
    }

    /** Les options d'Android. */
    public static List<Option> android(DisplaySettings s) {
        List<Option> list = new ArrayList<>();
        addPicture(list, s);
        list.add(new Option("controls", "touch.pad", values("touch.pad", DisplaySettings.TouchPad.values()),
                () -> s.touchPad().ordinal(), i -> s.touchPad(DisplaySettings.TouchPad.values()[i])));
        list.add(new Option("controls", "touch.skin", values("touch.skin", DisplaySettings.Skin.values()),
                () -> s.skin().ordinal(), i -> s.skin(DisplaySettings.Skin.values()[i])));
        list.add(new Option("controls", "touch.stick", values("touch.stick", DisplaySettings.Stick.values()),
                () -> s.stick().ordinal(), i -> s.stick(DisplaySettings.Stick.values()[i])));
        list.add(new Option("controls", "touch.size", values("size", DisplaySettings.Size.values()),
                () -> s.touchSize().ordinal(), i -> s.touchSize(DisplaySettings.Size.values()[i])));
        list.add(new Option("controls", "touch.opacity", values("strength", DisplaySettings.Strength.values()),
                () -> s.touchOpacity().ordinal(), i -> s.touchOpacity(DisplaySettings.Strength.values()[i])));
        list.add(new Option("controls", "haptics", List.of(text("yes"), text("no")),
                () -> s.haptics() ? 0 : 1, i -> s.haptics(i == 0)));
        list.add(new Option("controls", "gamepads", List.of(text("on"), text("off")),
                () -> s.gamepads() ? 0 : 1, i -> s.gamepads(i == 0)));
        return list;
    }

    private static void addPicture(List<Option> list, DisplaySettings s) {
        if (s.threeD()) {
            list.add(new Option("display", "render3d", values("render3d", DisplaySettings.Render3D.values()),
                    () -> s.render3d().ordinal(), i -> s.render3d(DisplaySettings.Render3D.values()[i])));
        }
        if (s.gpu2d()) {
            list.add(new Option("display", "render2d", values("render2d", DisplaySettings.Render2D.values()),
                    () -> s.render2d().ordinal(), i -> s.render2d(DisplaySettings.Render2D.values()[i])));
            if (s.render2d() == DisplaySettings.Render2D.GPU) {
                list.add(new Option("display", "lighting", values("lighting", DisplaySettings.Lighting.values()),
                        () -> s.lighting().ordinal(), i -> s.lighting(DisplaySettings.Lighting.values()[i])));
                list.add(new Option("display", "effects", values("effects", DisplaySettings.Effects.values()),
                        () -> s.effects().ordinal(), i -> s.effects(DisplaySettings.Effects.values()[i])));
            }
        }
        list.add(new Option("display", "shader", values("shader", DisplaySettings.Shader.values()),
                () -> s.shader().ordinal(), i -> s.shader(DisplaySettings.Shader.values()[i])));
        DisplaySettings.Shader sh = s.shader();
        if (sh == DisplaySettings.Shader.SCANLINES || sh == DisplaySettings.Shader.CRT) {
            list.add(new Option("display", "scanlines", values("strength", DisplaySettings.Strength.values()),
                    () -> s.scanlines().ordinal(), i -> s.scanlines(DisplaySettings.Strength.values()[i])));
        }
        if (sh == DisplaySettings.Shader.CRT) {
            list.add(new Option("display", "curvature", List.of(text("yes"), text("no")),
                    () -> s.curvature() ? 0 : 1, i -> s.curvature(i == 0)));
        }
        list.add(new Option("display", "scaling", values("scaling", DisplaySettings.Scaling.values()),
                () -> s.scaling().ordinal(), i -> s.scaling(DisplaySettings.Scaling.values()[i])));
        list.add(new Option("display", "aspect", values("aspect", DisplaySettings.Aspect.values()),
                () -> s.aspect().ordinal(), i -> s.aspect(DisplaySettings.Aspect.values()[i])));
        list.add(new Option("display", "sync", values("sync", DisplaySettings.Sync.values()),
                () -> s.sync().ordinal(), i -> s.sync(DisplaySettings.Sync.values()[i])));
    }

    private static List<String> values(String prefix, Enum<?>[] all) {
        List<String> out = new ArrayList<>();
        for (Enum<?> e : all) {
            out.add(text(prefix + "." + e.name().toLowerCase(Locale.ROOT)));
        }
        return out;
    }

    // ------------------------------------------------------------------ textes

    private static final Map<String, String> FR = Map.ofEntries(
            Map.entry("options", "Options"),
            Map.entry("play", "Jouer"),
            Map.entry("back", "Retour"),
            Map.entry("resume", "Reprendre"),
            Map.entry("touch.skin", "Thème du pad"),
            Map.entry("touch.skin.hint", "Une console autour de l'image, ou des boutons transparents sur l'image."),
            Map.entry("touch.skin.a1200", "Amiga 1200"),
            Map.entry("touch.skin.workbench", "Workbench 1.3"),
            Map.entry("touch.skin.cd32", "CD32"),
            Map.entry("touch.skin.copper", "Copper néon"),
            Map.entry("touch.skin.glass", "Transparent"),
            Map.entry("touch.stick", "Direction"),
            Map.entry("touch.stick.hint", "Croix fixe, ou stick qui se pose sous le pouce."),
            Map.entry("touch.stick.dpad", "Croix"),
            Map.entry("touch.stick.stick", "Stick"),
            Map.entry("gpu", "Carte graphique : %s"),
            Map.entry("gpu.unknown", "Carte graphique : vue au premier lancement du jeu"),
            Map.entry("monitor.primary", "Écran %d (principal) — %s"),
            Map.entry("monitor.other", "Écran %d — %s"),
            Map.entry("section.display", "Affichage"),
            Map.entry("section.controls", "Commandes"),
            Map.entry("yes", "Oui"),
            Map.entry("no", "Non"),
            Map.entry("on", "Activées"),
            Map.entry("off", "Désactivées"),
            Map.entry("mode", "Mode"),
            Map.entry("mode.hint", "F11 ou Alt+Entrée bascule pendant le jeu."),
            Map.entry("mode.window", "Fenêtre"),
            Map.entry("mode.fullscreen", "Plein écran"),
            Map.entry("monitor", "Écran"),
            Map.entry("monitor.hint", "L'écran du plein écran."),
            Map.entry("resolution", "Résolution plein écran"),
            Map.entry("resolution.hint", "La fréquence est choisie seule : un multiple de 50 Hz si l'écran en propose."),
            Map.entry("resolution.desktop", "Celle du bureau"),
            Map.entry("window", "Taille de la fenêtre"),
            Map.entry("window.hint", "En multiples de l'image du jeu."),
            Map.entry("window.auto", "Automatique"),
            Map.entry("render3d", "Résolution de la 3D"),
            Map.entry("render3d.hint", "Amiga : les gros pixels d'origine. Écran : la 3D à la résolution de l'écran."),
            Map.entry("render3d.amiga", "Amiga"),
            Map.entry("render3d.lores", "Basse résolution"),
            Map.entry("render3d.hires", "Haute résolution"),
            Map.entry("render3d.screen", "Écran"),
            Map.entry("render2d", "Moteur graphique"),
            Map.entry("render2d.hint", "Processeur : l'image d'origine. Carte graphique : la même image, avec l'éclairage en plus."),
            Map.entry("render2d.cpu", "Processeur"),
            Map.entry("render2d.gpu", "Carte graphique"),
            Map.entry("lighting", "Éclairage"),
            Map.entry("lighting.hint", "Des lumières autour du héros et des effets ; le jeu ne change pas."),
            Map.entry("lighting.off", "Aucun"),
            Map.entry("lighting.basic", "Basique"),
            Map.entry("lighting.advanced", "Avancé (relief)"),
            Map.entry("lighting.complete", "Complet (relief et halo)"),
            Map.entry("effects", "Effets"),
            Map.entry("effects.hint", "Modernes : eau qui reflète et ondule, téléportations lumineuses ; le jeu ne change pas."),
            Map.entry("effects.original", "D'origine"),
            Map.entry("effects.modern", "Modernes"),
            Map.entry("shader", "Rendu"),
            Map.entry("shader.hint", "Scanlines et CRT demandent une image assez grande. F12 change le rendu pendant le jeu."),
            Map.entry("shader.sharp", "Pixels nets"),
            Map.entry("shader.smooth", "Lissé"),
            Map.entry("shader.scanlines", "Scanlines"),
            Map.entry("shader.crt", "Écran CRT"),
            Map.entry("scanlines", "Intensité des lignes"),
            Map.entry("scanlines.hint", "Lignes sombres entre les lignes de l'image."),
            Map.entry("curvature", "Écran bombé"),
            Map.entry("curvature.hint", "Courbure et coins arrondis du tube."),
            Map.entry("strength.light", "Légère"),
            Map.entry("strength.medium", "Moyenne"),
            Map.entry("strength.strong", "Forte"),
            Map.entry("scaling", "Agrandissement"),
            Map.entry("scaling.hint", "Pixels entiers : tous les pixels ont la même taille, avec des bords noirs."),
            Map.entry("scaling.fit", "Remplir l'écran"),
            Map.entry("scaling.integer", "Pixels entiers"),
            Map.entry("aspect", "Proportions"),
            Map.entry("aspect.hint", "Écran 4:3 : l'image élargie comme sur un téléviseur de l'époque."),
            Map.entry("aspect.square", "Pixels carrés"),
            Map.entry("aspect.tv", "Écran 4:3"),
            Map.entry("sync", "Synchronisation"),
            Map.entry("sync.hint", "Sur l'écran : défilement fluide (jeu un peu plus lent à 144 Hz). 50 Hz strict : vitesse exacte."),
            Map.entry("sync.auto", "Sur l'écran"),
            Map.entry("sync.strict", "50 Hz strict"),
            Map.entry("gamepads", "Manettes"),
            Map.entry("gamepads.hint", "Croix ou stick gauche : directions ; A : tir."),
            Map.entry("touch.pad", "Pad tactile"),
            Map.entry("touch.pad.hint", "Automatique : caché quand une manette ou un clavier sert, revient au toucher."),
            Map.entry("touch.pad.auto", "Automatique"),
            Map.entry("touch.pad.always", "Toujours"),
            Map.entry("touch.pad.never", "Jamais"),
            Map.entry("touch.size", "Taille du pad"),
            Map.entry("touch.size.hint", "Taille du stick et des boutons."),
            Map.entry("size.small", "Petit"),
            Map.entry("size.medium", "Moyen"),
            Map.entry("size.large", "Grand"),
            Map.entry("touch.opacity", "Opacité du pad"),
            Map.entry("touch.opacity.hint", "Plus légère, le jeu se voit mieux sous les boutons."),
            Map.entry("haptics", "Vibrations"),
            Map.entry("haptics.hint", "Une vibration courte à l'appui d'un bouton."));

    private static final Map<String, String> EN = Map.ofEntries(
            Map.entry("options", "Options"),
            Map.entry("play", "Play"),
            Map.entry("back", "Back"),
            Map.entry("resume", "Resume"),
            Map.entry("touch.skin", "Pad theme"),
            Map.entry("touch.skin.hint", "A console around the picture, or see-through buttons over it."),
            Map.entry("touch.skin.a1200", "Amiga 1200"),
            Map.entry("touch.skin.workbench", "Workbench 1.3"),
            Map.entry("touch.skin.cd32", "CD32"),
            Map.entry("touch.skin.copper", "Copper neon"),
            Map.entry("touch.skin.glass", "See-through"),
            Map.entry("touch.stick", "Direction"),
            Map.entry("touch.stick.hint", "A fixed D-pad, or a stick that lands under the thumb."),
            Map.entry("touch.stick.dpad", "D-pad"),
            Map.entry("touch.stick.stick", "Stick"),
            Map.entry("gpu", "Graphics card: %s"),
            Map.entry("gpu.unknown", "Graphics card: seen when the game first starts"),
            Map.entry("monitor.primary", "Screen %d (main) — %s"),
            Map.entry("monitor.other", "Screen %d — %s"),
            Map.entry("section.display", "Display"),
            Map.entry("section.controls", "Controls"),
            Map.entry("yes", "Yes"),
            Map.entry("no", "No"),
            Map.entry("on", "On"),
            Map.entry("off", "Off"),
            Map.entry("mode", "Mode"),
            Map.entry("mode.hint", "F11 or Alt+Enter switches during the game."),
            Map.entry("mode.window", "Window"),
            Map.entry("mode.fullscreen", "Full screen"),
            Map.entry("monitor", "Screen"),
            Map.entry("monitor.hint", "The screen used in full screen."),
            Map.entry("resolution", "Full screen resolution"),
            Map.entry("resolution.hint", "The refresh rate is chosen for you: a multiple of 50 Hz when the screen has one."),
            Map.entry("resolution.desktop", "The desktop's"),
            Map.entry("window", "Window size"),
            Map.entry("window.hint", "In multiples of the game's picture."),
            Map.entry("window.auto", "Automatic"),
            Map.entry("render3d", "3D resolution"),
            Map.entry("render3d.hint", "Amiga: the original chunky pixels. Screen: the 3D at the screen's resolution."),
            Map.entry("render3d.amiga", "Amiga"),
            Map.entry("render3d.lores", "Low resolution"),
            Map.entry("render3d.hires", "High resolution"),
            Map.entry("render3d.screen", "Screen"),
            Map.entry("render2d", "Graphics engine"),
            Map.entry("render2d.hint", "Processor: the original picture. Graphics card: the same picture, with the lighting on top."),
            Map.entry("render2d.cpu", "Processor"),
            Map.entry("render2d.gpu", "Graphics card"),
            Map.entry("lighting", "Lighting"),
            Map.entry("lighting.hint", "Lights around the hero and the effects; the game does not change."),
            Map.entry("lighting.off", "None"),
            Map.entry("lighting.basic", "Basic"),
            Map.entry("lighting.advanced", "Advanced (relief)"),
            Map.entry("lighting.complete", "Complete (relief and halo)"),
            Map.entry("effects", "Effects"),
            Map.entry("effects.hint", "Modern: water that reflects and ripples, glowing teleports; the game does not change."),
            Map.entry("effects.original", "Original"),
            Map.entry("effects.modern", "Modern"),
            Map.entry("shader", "Rendering"),
            Map.entry("shader.hint", "Scanlines and CRT need a large enough picture. F12 changes it during the game."),
            Map.entry("shader.sharp", "Sharp pixels"),
            Map.entry("shader.smooth", "Smooth"),
            Map.entry("shader.scanlines", "Scanlines"),
            Map.entry("shader.crt", "CRT screen"),
            Map.entry("scanlines", "Line strength"),
            Map.entry("scanlines.hint", "Dark lines between the lines of the picture."),
            Map.entry("curvature", "Curved screen"),
            Map.entry("curvature.hint", "Curve and rounded corners of the tube."),
            Map.entry("strength.light", "Light"),
            Map.entry("strength.medium", "Medium"),
            Map.entry("strength.strong", "Strong"),
            Map.entry("scaling", "Scaling"),
            Map.entry("scaling.hint", "Whole pixels: every pixel the same size, with black borders."),
            Map.entry("scaling.fit", "Fill the screen"),
            Map.entry("scaling.integer", "Whole pixels"),
            Map.entry("aspect", "Aspect"),
            Map.entry("aspect.hint", "4:3 screen: the picture widened as on a television of the time."),
            Map.entry("aspect.square", "Square pixels"),
            Map.entry("aspect.tv", "4:3 screen"),
            Map.entry("sync", "Synchronisation"),
            Map.entry("sync.hint", "With the screen: smooth scrolling (game a little slower at 144 Hz). Strict 50 Hz: exact speed."),
            Map.entry("sync.auto", "With the screen"),
            Map.entry("sync.strict", "Strict 50 Hz"),
            Map.entry("gamepads", "Gamepads"),
            Map.entry("gamepads.hint", "D-pad or left stick: directions; A: fire."),
            Map.entry("touch.pad", "Touch pad"),
            Map.entry("touch.pad.hint", "Automatic: hidden while a gamepad or keyboard is used, back on touch."),
            Map.entry("touch.pad.auto", "Automatic"),
            Map.entry("touch.pad.always", "Always"),
            Map.entry("touch.pad.never", "Never"),
            Map.entry("touch.size", "Pad size"),
            Map.entry("touch.size.hint", "Size of the stick and buttons."),
            Map.entry("size.small", "Small"),
            Map.entry("size.medium", "Medium"),
            Map.entry("size.large", "Large"),
            Map.entry("touch.opacity", "Pad opacity"),
            Map.entry("touch.opacity.hint", "Lighter shows more of the game under the buttons."),
            Map.entry("haptics", "Vibration"),
            Map.entry("haptics.hint", "A short vibration when a button is pressed."));

    /** Un texte de l'écran « Options », dans la langue du système. */
    public static String text(String key, Object... args) {
        Map<String, String> m = "fr".equals(Locale.getDefault().getLanguage()) ? FR : EN;
        String s = m.getOrDefault(key, "");
        return args.length == 0 ? s : String.format(Locale.ROOT, s, args);
    }
}
