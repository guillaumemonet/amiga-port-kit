package fr.eloane.kit.display.android;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import fr.eloane.kit.display.Button;
import fr.eloane.kit.display.DisplaySettings;
import fr.eloane.kit.display.Geometry;
import fr.eloane.kit.display.Mouse;
import fr.eloane.kit.display.OptionList;
import fr.eloane.kit.display.PadMixer;
import fr.eloane.kit.display.TouchKey;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Le pad tactile. Habillé ({@link DisplaySettings.Skin} : Amiga 1200, Workbench 1.3, CD32, Copper
 * néon), il dessine une console autour de l'image : le corps, le cadre de l'écran, la croix (ou le
 * stick) à gauche, les boutons {@link TouchKey.Place#ACTION} à droite, les petits boutons sous
 * l'écran. Transparent ({@code GLASS}), les boutons sont posés sur l'image en plein écran.
 *
 * <p>Un bouton « Options » est toujours là (en haut à droite, ou en haut à gauche en transparent) ;
 * habillé, un interrupteur en haut à gauche passe de la croix au stick.
 *
 * <p>Taille, opacité (en transparent), vibration et visibilité viennent des réglages. En mode
 * automatique, les commandes disparaissent quand une manette ou un clavier sert ({@link #physicalInput})
 * et reviennent au premier toucher ; le corps de la console et le bouton « Options » restent.
 */
@SuppressLint("ViewConstructor")
public final class VirtualPad extends View {

    /** Un bouton placé : un bouton du jeu, ou une action du pad (options, croix/stick). */
    private record Key(TouchKey key, Runnable action, int index, float x, float y, float rx, float ry, boolean round) {
        boolean hit(float px, float py) {
            float margin = round ? 1.2f : 1.15f;
            float below = round ? ry * margin : ry * 2.6f;     // le texte sous un petit bouton compte
            return Math.abs(px - x) <= rx * margin && py >= y - ry * margin && py <= y + below;
        }

        int bit() {
            return key == null ? 0 : key.button().bit();
        }
    }

    private final PadMixer pad;
    private final Geometry geometry;
    private final DisplaySettings settings;
    private final List<TouchKey> layout;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final List<Key> keys = new ArrayList<>();
    private final Map<Integer, Key> held = new HashMap<>();
    private final RectF picture = new RectF();
    /** Les touchers sur l'image du jeu, comme une souris : position en pixels de l'image, bouton gauche. */
    private final Mouse mouse = new Mouse();
    private int picturePointer = -1;
    private float pictureX;
    private float pictureY;
    private final RectF screen = new RectF();
    private final RectF rect = new RectF();
    private final Path path = new Path();
    private Runnable onOptions = () -> { };

    private PadSkin skin;
    private boolean dressed;
    private float bezel;
    private float padX;
    private float padY;
    private float radius;
    private float leftLimit;
    private float stickX;
    private float stickY;
    private float thumbX;
    private float thumbY;
    private int stickPointer = -1;
    private boolean hidden;
    private Key toggle;

    public VirtualPad(Context context, PadMixer pad, Geometry geometry, DisplaySettings settings, List<TouchKey> layout) {
        super(context);
        this.pad = pad;
        this.geometry = geometry;
        this.settings = settings;
        this.layout = List.copyOf(layout);
        line.setStyle(Paint.Style.STROKE);
        label.setTextAlign(Paint.Align.CENTER);
        label.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        hidden = settings.touchPad() == DisplaySettings.TouchPad.NEVER;
    }

    /** Ce que fait le bouton « Options ». */
    public void onOptions(Runnable r) {
        onOptions = r == null ? () -> { } : r;
    }

    /**
     * Où poser l'image dans une vue de cette taille : {x, y, largeur, hauteur}, depuis le coin haut
     * gauche. Habillé, l'écran de la console prend toute la hauteur, et de chaque côté une bande
     * d'une demi-hauteur reste aux commandes : la même place pour tous les jeux, une image plus
     * large y est réduite.
     */
    static int[] pictureArea(int w, int h, DisplaySettings s) {
        if (s.skin() == DisplaySettings.Skin.GLASS || w < h) {
            return new int[] {0, 0, w, h};
        }
        int side = Math.round(h * 0.5f);
        int aw = Math.max(1, w - 2 * side);
        return new int[] {(w - aw) / 2, 0, aw, h};
    }

    /** Une manette ou un clavier vient de servir : en mode automatique, les commandes se cachent. */
    public void physicalInput() {
        if (settings.touchPad() == DisplaySettings.TouchPad.AUTO && !hidden) {
            hidden = true;
            releaseAll();
        }
    }

    /** Relâche tout (pause, perte du focus). */
    public void releaseAll() {
        stickPointer = -1;
        held.clear();
        apply();
    }

    /** Les réglages ont changé (écran « Options ») : tout est replacé. */
    public void refresh() {
        hidden = settings.touchPad() == DisplaySettings.TouchPad.NEVER;
        releaseAll();
        place(getWidth(), getHeight());
        invalidate();
    }

    private float sizeFactor() {
        return switch (settings.touchSize()) {
            case SMALL -> 0.8f;
            case MEDIUM -> 1f;
            case LARGE -> 1.2f;
        };
    }

    private float alpha() {
        if (dressed) {
            return 1f;
        }
        return switch (settings.touchOpacity()) {
            case LIGHT -> 0.5f;
            case MEDIUM -> 1f;
            case STRONG -> 1.6f;
        };
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        place(w, h);
    }

    // ------------------------------------------------------------------ placement

    private void place(int w, int h) {
        keys.clear();
        toggle = null;
        if (w <= 0 || h <= 0) {
            return;
        }
        skin = PadSkin.of(settings.skin());
        dressed = settings.skin() != DisplaySettings.Skin.GLASS && w >= h;
        int[] area = pictureArea(w, h, settings);
        int[] r = geometry.place(geometry.width(), geometry.height(), area[2], area[3], settings);
        picture.set(area[0] + r[0], area[1] + r[1], area[0] + r[0] + r[2], area[1] + r[1] + r[3]);
        screen.set(area[0], area[1], area[0] + area[2], area[1] + area[3]);
        line.setStrokeWidth(Math.max(1.5f, h / 300f));
        if (dressed) {
            placeDressed(w, h);
        } else {
            placeGlass(w, h);
        }
    }

    private List<TouchKey> actions() {
        List<TouchKey> actions = new ArrayList<>();
        for (TouchKey t : layout) {
            if (t.place() == TouchKey.Place.ACTION) {
                actions.add(t);
            }
        }
        return actions;
    }

    private void placeDressed(int w, int h) {
        float k = sizeFactor();
        bezel = h * 0.03f;
        float left = screen.left - bezel;
        float rightStart = screen.right + bezel;
        float right = w - rightStart;

        radius = h * 0.15f * k;
        padX = Math.max(left / 2, radius * 1.55f);
        padY = h * 0.47f;
        leftLimit = Math.max(left, padX + radius * 1.4f);

        // interrupteur croix / stick, en haut à gauche ; « Options », en haut à droite
        float tiny = h * 0.034f;
        toggle = new Key(null, this::switchStick, 0, left * 0.10f + tiny * 0.7f, h * 0.085f, tiny * 0.7f, tiny * 0.34f, false);
        keys.add(toggle);
        float ow = h * 0.075f;
        keys.add(new Key(null, () -> onOptions.run(), 0, w - right * 0.10f - ow, h * 0.085f, ow, tiny * 0.5f, false));

        // boutons d'action, à droite
        List<TouchKey> actions = actions();
        float big = h * 0.092f * k;
        float cx = w - Math.max(right / 2, big * 2.55f);
        float cy = h * 0.46f;
        float u = big * 1.3f;
        float[][] at = switch (actions.size()) {
            case 0 -> new float[0][];
            case 1 -> new float[][] {{0, 0, 1.15f}};
            case 2 -> new float[][] {{0.8f, -0.55f, 1}, {-0.8f, 0.55f, 1}};
            case 3 -> new float[][] {{0.85f, -0.8f, 1}, {-0.8f, 0.35f, 1.02f}, {1.05f, 0.95f, 0.66f}};
            default -> new float[][] {{1.1f, 0, 0.8f}, {0, 1.1f, 0.8f}, {0, -1.1f, 0.8f}, {-1.1f, 0, 0.8f}};
        };
        for (int i = 0; i < Math.min(actions.size(), at.length); i++) {
            float br = big * at[i][2];
            float x = Math.min(cx + at[i][0] * u, w - br * 1.15f);
            keys.add(new Key(actions.get(i), null, i, x, cy + at[i][1] * u, br, br, true));
        }

        // petits boutons, en bas des côtés : ceux de gauche sous la croix, ceux de droite sous les boutons
        float pw = h * 0.046f * k;
        float ph = h * 0.017f * k;
        float step = pw * 2.9f;
        float py = h * 0.86f;
        List<TouchKey> lefts = new ArrayList<>();
        List<TouchKey> rights = new ArrayList<>();
        for (TouchKey t : layout) {
            if (t.place() == TouchKey.Place.TOP_LEFT) {
                lefts.add(t);
            } else if (t.place() == TouchKey.Place.TOP_RIGHT) {
                rights.add(t);
            }
        }
        row(lefts, Math.max(left / 2, step * (lefts.size() - 1) / 2f + pw * 1.6f), py, pw, ph, step);
        row(rights, Math.min(cx, w - step * (rights.size() - 1) / 2f - pw * 1.6f), py, pw, ph, step);
    }

    /** Une rangée de petits boutons centrée sur x. */
    private void row(List<TouchKey> row, float x, float y, float pw, float ph, float step) {
        float x0 = x - step * (row.size() - 1) / 2f;
        for (int i = 0; i < row.size(); i++) {
            keys.add(new Key(row.get(i), null, i, x0 + i * step, y, pw, ph, false));
        }
    }

    private void placeGlass(int w, int h) {
        float k = sizeFactor();
        float side = Math.max((w - picture.width()) / 2f, h * 0.36f);
        radius = Math.min(side * 0.42f, h * 0.24f) * k;
        padX = side / 2;
        padY = h * 0.64f;
        leftLimit = w * 0.45f;

        float big = Math.min(side * 0.30f, h * 0.17f) * k;
        float cx = w - side / 2;
        float cy = h * 0.66f;
        List<TouchKey> actions = actions();
        float u = big * 1.25f;
        float[][] at = switch (actions.size()) {
            case 0 -> new float[0][];
            case 1 -> new float[][] {{0, 0, 1}};
            case 2 -> new float[][] {{0.45f, 0.45f, 1}, {-0.85f, -0.75f, 0.8f}};
            case 3 -> new float[][] {{0.45f, 0.55f, 1}, {-0.95f, 0.05f, 0.75f}, {0.25f, -0.95f, 0.75f}};
            default -> new float[][] {{0, 0.95f, 0.78f}, {-0.95f, 0, 0.78f}, {0.95f, 0, 0.78f}, {0, -0.95f, 0.78f}};
        };
        for (int i = 0; i < Math.min(actions.size(), at.length); i++) {
            float r = big * at[i][2];
            float x = Math.min(cx + at[i][0] * u, w - r * 1.1f);
            keys.add(new Key(actions.get(i), null, i, x, cy + at[i][1] * u, r, r, true));
        }

        float tiny = Math.min(side * 0.17f, h * 0.075f) * k;
        float rx = tiny * 1.2f;
        float ry = tiny * 0.7f;
        float top = h * 0.11f;
        float step = rx * 2 + tiny * 0.5f;
        float margin = Math.max(side * 0.10f, rx * 0.3f);
        keys.add(new Key(null, () -> onOptions.run(), 0, margin + rx, top, rx, ry, false));
        int left = 1;
        int right = 0;
        for (TouchKey t : layout) {
            if (t.place() == TouchKey.Place.TOP_LEFT) {
                keys.add(new Key(t, null, 0, margin + rx + left++ * step, top, rx, ry, false));
            } else if (t.place() == TouchKey.Place.TOP_RIGHT) {
                keys.add(new Key(t, null, 0, w - margin - rx - right++ * step, top, rx, ry, false));
            }
        }
    }

    private void switchStick() {
        settings.stick(settings.stick() == DisplaySettings.Stick.DPAD ? DisplaySettings.Stick.STICK : DisplaySettings.Stick.DPAD);
        settings.save();
        stickPointer = -1;
    }

    // ------------------------------------------------------------------ toucher

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        boolean never = settings.touchPad() == DisplaySettings.TouchPad.NEVER;
        int index = e.getActionIndex();
        int id = e.getPointerId(index);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                float x = e.getX(index);
                float y = e.getY(index);
                Key key = find(x, y, never || hidden);
                if (key != null && key.action() != null) {
                    held.put(id, key);
                    haptic();
                    post(key.action());
                } else if (picturePointer < 0 && picture.contains(x, y) && (never || dressed || x >= leftLimit)
                        && (key == null || never)) {
                    // un toucher sur l'image : la souris du jeu (menus, écrans à pointer)
                    picturePointer = id;
                    pictureX = x;
                    pictureY = y;
                    pointAt(x, y);
                    mouse.button(Mouse.LEFT, true);
                } else if (never) {
                    return false;
                } else {
                    if (hidden) {
                        hidden = false;
                        key = find(x, y, false);
                    }
                    if (key != null) {
                        held.put(id, key);
                        haptic();
                    } else if (stickPointer < 0 && x < leftLimit) {
                        stickPointer = id;
                        boolean near = Math.hypot(x - padX, y - padY) < radius * 1.2;
                        boolean fixed = dressed && settings.stick() == DisplaySettings.Stick.DPAD;
                        stickX = fixed || near ? padX : x;
                        stickY = fixed || near ? padY : y;
                        thumbX = x;
                        thumbY = y;
                    }
                }
            }
            case MotionEvent.ACTION_MOVE -> {
                for (int p = 0; p < e.getPointerCount(); p++) {
                    if (e.getPointerId(p) == picturePointer) {
                        float x = e.getX(p);
                        float y = e.getY(p);
                        mouse.moved(x - pictureX, y - pictureY);
                        pictureX = x;
                        pictureY = y;
                        pointAt(x, y);
                        continue;
                    }
                    if (e.getPointerId(p) != stickPointer) {
                        continue;
                    }
                    thumbX = e.getX(p);
                    thumbY = e.getY(p);
                    if (dressed && settings.stick() == DisplaySettings.Stick.DPAD) {
                        continue;                         // croix fixe : seule la direction compte
                    }
                    // au-delà du bord, le stick suit le pouce : revenir en arrière est immédiat
                    double distance = Math.hypot(thumbX - stickX, thumbY - stickY);
                    if (distance > radius) {
                        stickX += (float) ((thumbX - stickX) * (distance - radius) / distance);
                        stickY += (float) ((thumbY - stickY) * (distance - radius) / distance);
                    }
                }
            }
            case MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                if (id == picturePointer) {
                    picturePointer = -1;
                    mouse.button(Mouse.LEFT, false);
                }
                if (id == stickPointer) {
                    stickPointer = -1;
                }
                held.remove(id);
            }
            case MotionEvent.ACTION_CANCEL -> {
                if (picturePointer >= 0) {
                    picturePointer = -1;
                    mouse.button(Mouse.LEFT, false);
                }
                stickPointer = -1;
                held.clear();
            }
            default -> {
            }
        }
        apply();
        return true;
    }

    /**
     * Les touchers sur l'image du jeu, lus comme la souris sur PC : {@link Mouse#x()} et
     * {@link Mouse#y()} en pixels de l'image ({@link Geometry}), le doigt posé tient
     * {@link Mouse#LEFT}, ses glissés s'ajoutent au déplacement relatif.
     */
    public Mouse mouse() {
        return mouse;
    }

    private void pointAt(float x, float y) {
        if (picture.width() <= 0 || picture.height() <= 0) {
            return;
        }
        double fx = (x - picture.left) * geometry.width() / picture.width();
        double fy = (y - picture.top) * geometry.height() / picture.height();
        mouse.position(Math.max(0, Math.min(geometry.width() - 1, fx)), Math.max(0, Math.min(geometry.height() - 1, fy)));
    }

    private void haptic() {
        if (settings.haptics()) {
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        }
    }

    /** Le bouton sous ce point ; {@code onlyPad} : seulement « Options » et l'interrupteur. */
    private Key find(float x, float y, boolean onlyPad) {
        for (Key k : keys) {
            if ((!onlyPad || k.action() != null) && k.hit(x, y)) {
                return k;
            }
        }
        return null;
    }

    private int directions() {
        if (stickPointer < 0) {
            return 0;
        }
        return Button.directions(thumbX - stickX, thumbY - stickY, radius * 0.22f);
    }

    private void apply() {
        int bits = 0;
        for (Key k : held.values()) {
            bits |= k.bit();
        }
        pad.set(PadMixer.TOUCH, bits | directions());
        invalidate();
    }

    // ------------------------------------------------------------------ dessin

    @Override
    protected void onDraw(Canvas canvas) {
        if (skin == null) {
            return;
        }
        if (dressed) {
            drawBody(canvas);
        }
        boolean controls = !hidden && settings.touchPad() != DisplaySettings.TouchPad.NEVER;
        for (Key k : keys) {
            if (k.action() != null) {
                drawPadKey(canvas, k);
            } else if (controls) {
                if (k.round()) {
                    drawRound(canvas, k);
                } else {
                    drawPill(canvas, k, k.key().label());
                }
            }
        }
        if (controls) {
            if (dressed && settings.stick() == DisplaySettings.Stick.DPAD) {
                drawCross(canvas);
            } else {
                drawStick(canvas);
            }
        }
    }

    private boolean pressed(Key k) {
        return held.containsValue(k);
    }

    private void drawBody(Canvas c) {
        int w = getWidth();
        int h = getHeight();
        c.save();
        c.clipOutRect(picture);
        fill.setShader(new LinearGradient(0, 0, 0, h, skin.bodyTop(), skin.bodyBottom(), Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, fill);
        fill.setShader(null);
        // bandeau du haut
        fill.setColor(PadSkin.darker(skin.bodyTop(), 0.06f));
        c.drawRect(0, 0, w, h * 0.022f, fill);
        // cadre de l'écran : ses bords gauche et droit (l'image prend toute la hauteur)
        rect.set(screen.left - bezel, -bezel * 2, screen.right + bezel, h + bezel * 2);
        float round = bezel * 0.9f;
        fill.setColor(0x33000000);
        rect.inset(-bezel * 0.25f, 0);
        c.drawRoundRect(rect, round, round, fill);
        rect.inset(bezel * 0.25f, 0);
        fill.setColor(skin.bezel());
        c.drawRoundRect(rect, round, round, fill);
        line.setColor(skin.bezelRim());
        if (skin.neon()) {
            glow(c, rect, round, skin.bezelRim());
        } else {
            c.drawRoundRect(rect, round, round, line);
        }
        // l'écran autour d'une image plus petite que lui : noir
        fill.setColor(0xFF000000);
        c.drawRect(screen, fill);
        c.restore();
    }

    /** Contour lumineux (thème néon) : plusieurs traits de plus en plus larges et pâles. */
    private void glow(Canvas c, RectF r, float round, int color) {
        float width = line.getStrokeWidth();
        for (int i = 3; i >= 1; i--) {
            line.setStrokeWidth(width * (1 + i * 2.2f));
            line.setColor((0x26 / i) << 24 | (color & 0xFFFFFF));
            c.drawRoundRect(r, round, round, line);
        }
        line.setStrokeWidth(width);
        line.setColor(color);
        c.drawRoundRect(r, round, round, line);
    }

    private void glowCircle(Canvas c, float x, float y, float r, int color) {
        float width = line.getStrokeWidth();
        for (int i = 3; i >= 1; i--) {
            line.setStrokeWidth(width * (1 + i * 2.2f));
            line.setColor((0x26 / i) << 24 | (color & 0xFFFFFF));
            c.drawCircle(x, y, r, line);
        }
        line.setStrokeWidth(width * 1.4f);
        line.setColor(color);
        c.drawCircle(x, y, r, line);
        line.setStrokeWidth(width);
    }

    private void glowPath(Canvas c, Path p, int color) {
        float width = line.getStrokeWidth();
        for (int i = 3; i >= 1; i--) {
            line.setStrokeWidth(width * (1 + i * 2.2f));
            line.setColor((0x26 / i) << 24 | (color & 0xFFFFFF));
            c.drawPath(p, line);
        }
        line.setStrokeWidth(width * 1.4f);
        line.setColor(color);
        c.drawPath(p, line);
        line.setStrokeWidth(width);
    }

    /** Une couleur avec l'opacité du réglage (thème transparent). */
    private int faded(int color) {
        float a = alpha();
        int al = Math.min(255, Math.round((color >>> 24) * a));
        return al << 24 | (color & 0xFFFFFF);
    }

    private void drawRound(Canvas c, Key k) {
        float x = k.x();
        float y = k.y();
        float r = k.rx();
        boolean down = pressed(k);
        int color = skin.button(k.index());
        String text = k.key().label();
        if (!dressed) {
            fill.setColor(faded(down ? 0x88FFFFFF : color));
            line.setColor(faded(0x66FFFFFF));
            c.drawCircle(x, y, r, fill);
            c.drawCircle(x, y, r, line);
            label.setColor(faded(0xCCFFFFFF));
            label.setTextSize(Math.min(r * 0.8f, r * 2.4f / Math.max(2, text.length())));
            c.drawText(text, x, y + label.getTextSize() * 0.35f, label);
            return;
        }
        if (skin.neon()) {
            fill.setColor(down ? (0x66 << 24 | (color & 0xFFFFFF)) : 0xCC0D0A22);
            c.drawCircle(x, y, r, fill);
            glowCircle(c, x, y, r, color);
            line.setColor(0x88 << 24 | (color & 0xFFFFFF));
            c.drawCircle(x, y, r * 0.8f, line);
        } else {
            fill.setColor(0x38000000);
            c.drawCircle(x, y + r * 0.10f, r * 1.02f, fill);
            fill.setColor(PadSkin.darker(color, 0.28f));
            c.drawCircle(x, y, r, fill);
            float lift = down ? 0 : r * 0.04f;
            int face = down ? PadSkin.darker(color, 0.14f) : color;
            fill.setShader(new RadialGradient(x - r * 0.3f, y - r * 0.38f - lift, r * 1.15f,
                    new int[] {PadSkin.lighter(face, 0.38f), face, PadSkin.darker(face, 0.12f)},
                    new float[] {0, 0.55f, 1}, Shader.TileMode.CLAMP));
            c.drawCircle(x, y - lift, r * 0.84f, fill);
            fill.setShader(null);
        }
        if (skin.labelInside()) {
            label.setColor(skin.buttonText(k.index()));
            label.setTextSize(Math.min(r * 0.42f, r * 1.9f / Math.max(3, text.length()) * 1.6f));
            c.drawText(text, x, y + label.getTextSize() * 0.36f, label);
        } else {
            label.setColor(skin.label());
            label.setTextSize(getHeight() * 0.03f);
            c.drawText(text, x, y + r + label.getTextSize() * 1.25f, label);
        }
    }

    private void drawPill(Canvas c, Key k, String text) {
        boolean down = pressed(k);
        rect.set(k.x() - k.rx(), k.y() - k.ry(), k.x() + k.rx(), k.y() + k.ry());
        if (!dressed) {
            float r = k.ry() * 0.35f;
            fill.setColor(faded(down ? 0x88FFFFFF : 0x22FFFFFF));
            line.setColor(faded(0x66FFFFFF));
            c.drawRoundRect(rect, r, r, fill);
            c.drawRoundRect(rect, r, r, line);
            label.setColor(faded(0xCCFFFFFF));
            label.setTextSize(Math.min(k.ry() * 0.8f, k.rx() * 2.4f / Math.max(2, text.length())));
            c.drawText(text, k.x(), k.y() + label.getTextSize() * 0.35f, label);
            return;
        }
        float r = k.ry();
        if (skin.neon()) {
            fill.setColor(down ? (0x66 << 24 | (skin.pill() & 0xFFFFFF)) : 0xCC0D0A22);
            c.drawRoundRect(rect, r, r, fill);
            glow(c, rect, r, skin.pill());
        } else {
            fill.setColor(0x30000000);
            rect.offset(0, r * 0.25f);
            c.drawRoundRect(rect, r, r, fill);
            rect.offset(0, -r * 0.25f);
            int face = down ? PadSkin.darker(skin.pill(), 0.2f) : skin.pill();
            fill.setShader(new LinearGradient(0, rect.top, 0, rect.bottom, PadSkin.lighter(face, 0.3f),
                    PadSkin.darker(face, 0.12f), Shader.TileMode.CLAMP));
            c.drawRoundRect(rect, r, r, fill);
            fill.setShader(null);
            line.setColor(PadSkin.darker(skin.pill(), 0.3f));
            c.drawRoundRect(rect, r, r, line);
        }
        label.setColor(skin.label());
        label.setTextSize(getHeight() * 0.026f);
        c.drawText(text.toUpperCase(Locale.ROOT), k.x(), k.y() + k.ry() + label.getTextSize() * 1.3f, label);
    }

    /** « Options » et l'interrupteur croix / stick. */
    private void drawPadKey(Canvas c, Key k) {
        if (k != toggle) {
            String text = OptionList.text("options").toUpperCase(Locale.ROOT);
            if (!dressed) {
                drawPill(c, k, text);
                return;
            }
            boolean down = pressed(k);
            rect.set(k.x() - k.rx(), k.y() - k.ry(), k.x() + k.rx(), k.y() + k.ry());
            float r = k.ry();
            fill.setColor(down ? PadSkin.darker(skin.bodyTop(), 0.15f) : PadSkin.darker(skin.bodyTop(), 0.05f));
            c.drawRoundRect(rect, r, r, fill);
            if (skin.neon()) {
                glow(c, rect, r, skin.label());
            } else {
                line.setColor(skin.groove());
                c.drawRoundRect(rect, r, r, line);
            }
            // petit triangle, puis le mot
            float s = k.ry() * 0.45f;
            float tx = k.x() - k.rx() + k.ry() * 1.1f;
            path.reset();
            path.moveTo(tx - s * 0.6f, k.y() - s);
            path.lineTo(tx + s * 0.8f, k.y());
            path.lineTo(tx - s * 0.6f, k.y() + s);
            path.close();
            fill.setColor(skin.label());
            c.drawPath(path, fill);
            label.setColor(skin.label());
            label.setTextSize(k.ry() * 0.95f);
            c.drawText(text, k.x() + k.ry() * 0.45f, k.y() + label.getTextSize() * 0.36f, label);
            return;
        }
        boolean stick = settings.stick() == DisplaySettings.Stick.STICK;
        rect.set(k.x() - k.rx(), k.y() - k.ry(), k.x() + k.rx(), k.y() + k.ry());
        float r = k.ry();
        fill.setColor(stick ? PadSkin.mix(skin.groove(), skin.button(0), 0.6f) : PadSkin.darker(skin.bodyTop(), 0.12f));
        c.drawRoundRect(rect, r, r, fill);
        line.setColor(skin.groove());
        c.drawRoundRect(rect, r, r, line);
        fill.setColor(skin.neon() ? skin.label() : 0xFFF6F6F2);
        c.drawCircle(stick ? rect.right - r : rect.left + r, k.y(), r * 0.82f, fill);
        label.setColor(skin.label());
        label.setTextSize(getHeight() * 0.026f);
        label.setTextAlign(Paint.Align.LEFT);
        String name = OptionList.text("touch.stick.dpad") + " / " + OptionList.text("touch.stick.stick");
        c.drawText(name.toUpperCase(Locale.ROOT), rect.right + r * 1.2f, k.y() + label.getTextSize() * 0.36f, label);
        label.setTextAlign(Paint.Align.CENTER);
    }

    /** La croix fixe, dans sa cuvette ; les branches appuyées s'enfoncent. */
    private void drawCross(Canvas c) {
        float x = padX;
        float y = padY;
        float r = radius;
        float a = r * 0.36f;
        int bits = directions();
        // cuvette et petites flèches autour
        fill.setColor(skin.well());
        c.drawCircle(x, y, r * 1.22f, fill);
        if (skin.neon()) {
            glowCircle(c, x, y, r * 1.22f, skin.groove());
        } else {
            line.setColor(skin.groove());
            c.drawCircle(x, y, r * 1.22f, line);
        }
        fill.setColor(skin.neon() ? skin.cross() : skin.groove());
        for (int d = 0; d < 4; d++) {
            arrow(c, x, y, r * 1.42f, r * 0.09f, d);
        }
        // la croix
        path.reset();
        float round = a * 0.35f;
        path.addRoundRect(x - r, y - a, x + r, y + a, round, round, Path.Direction.CW);
        Path vertical = new Path();
        vertical.addRoundRect(x - a, y - r, x + a, y + r, round, round, Path.Direction.CW);
        path.op(vertical, Path.Op.UNION);
        if (skin.neon()) {
            fill.setColor(0xCC0D0A22);
            c.drawPath(path, fill);
            glowPath(c, path, skin.cross());
        } else {
            fill.setColor(0x55000000);
            path.offset(0, r * 0.07f);
            c.drawPath(path, fill);
            path.offset(0, -r * 0.07f);
            fill.setShader(new LinearGradient(0, y - r, 0, y + r, PadSkin.lighter(skin.cross(), 0.18f),
                    PadSkin.darker(skin.cross(), 0.12f), Shader.TileMode.CLAMP));
            c.drawPath(path, fill);
            fill.setShader(null);
            line.setColor(skin.crossEdge());
            c.drawPath(path, line);
        }
        // branches appuyées
        Button[] dirs = {Button.UP, Button.RIGHT, Button.DOWN, Button.LEFT};
        for (int d = 0; d < 4; d++) {
            if ((bits & dirs[d].bit()) == 0) {
                continue;
            }
            switch (d) {
                case 0 -> rect.set(x - a, y - r, x + a, y - a * 0.3f);
                case 1 -> rect.set(x + a * 0.3f, y - a, x + r, y + a);
                case 2 -> rect.set(x - a, y + a * 0.3f, x + a, y + r);
                default -> rect.set(x - r, y - a, x - a * 0.3f, y + a);
            }
            fill.setColor(skin.neon() ? (0x70 << 24 | (skin.cross() & 0xFFFFFF)) : 0x45000000);
            c.drawRoundRect(rect, round, round, fill);
        }
        // flèches sur les branches, creux au centre
        fill.setColor(skin.neon() ? skin.crossEdge() : PadSkin.darker(skin.cross(), 0.3f));
        for (int d = 0; d < 4; d++) {
            arrow(c, x, y, r * 0.7f, a * 0.42f, d);
        }
        fill.setColor(skin.neon() ? 0x55000000 : PadSkin.darker(skin.cross(), 0.14f));
        c.drawCircle(x, y, a * 0.45f, fill);
    }

    /** Triangle tourné vers l'extérieur (0 haut, 1 droite, 2 bas, 3 gauche), à la distance donnée. */
    private void arrow(Canvas c, float x, float y, float distance, float size, int d) {
        float[] dx = {0, 1, 0, -1};
        float[] dy = {-1, 0, 1, 0};
        float tx = x + dx[d] * distance;
        float ty = y + dy[d] * distance;
        float px = -dy[d];
        float py = dx[d];
        path.reset();
        path.moveTo(tx + dx[d] * size, ty + dy[d] * size);
        path.lineTo(tx - dx[d] * size * 0.6f + px * size, ty - dy[d] * size * 0.6f + py * size);
        path.lineTo(tx - dx[d] * size * 0.6f - px * size, ty - dy[d] * size * 0.6f - py * size);
        path.close();
        c.drawPath(path, fill);
    }

    private void drawStick(Canvas c) {
        boolean on = stickPointer >= 0;
        float x = on ? stickX : padX;
        float y = on ? stickY : padY;
        float tx = on ? thumbX : x;
        float ty = on ? thumbY : y;
        if (!dressed) {
            fill.setColor(faded(0x18FFFFFF));
            line.setColor(faded(0x55FFFFFF));
            c.drawCircle(x, y, radius, fill);
            c.drawCircle(x, y, radius, line);
            fill.setColor(faded(on ? 0x88FFFFFF : 0x33FFFFFF));
            c.drawCircle(tx, ty, radius * 0.4f, fill);
            return;
        }
        fill.setColor(skin.well());
        c.drawCircle(x, y, radius * 1.1f, fill);
        if (skin.neon()) {
            glowCircle(c, x, y, radius * 1.1f, skin.groove());
        } else {
            line.setColor(skin.groove());
            c.drawCircle(x, y, radius * 1.1f, line);
        }
        float kr = radius * 0.46f;
        if (skin.neon()) {
            fill.setColor(on ? (0x66 << 24 | (skin.cross() & 0xFFFFFF)) : 0xCC0D0A22);
            c.drawCircle(tx, ty, kr, fill);
            glowCircle(c, tx, ty, kr, skin.cross());
        } else {
            fill.setColor(0x45000000);
            c.drawCircle(tx, ty + kr * 0.12f, kr, fill);
            fill.setShader(new RadialGradient(tx - kr * 0.3f, ty - kr * 0.35f, kr * 1.2f,
                    new int[] {PadSkin.lighter(skin.cross(), 0.3f), skin.cross(), PadSkin.darker(skin.cross(), 0.2f)},
                    new float[] {0, 0.6f, 1}, Shader.TileMode.CLAMP));
            c.drawCircle(tx, ty, kr, fill);
            fill.setShader(null);
            line.setColor(skin.crossEdge());
            c.drawCircle(tx, ty, kr, line);
        }
    }
}
