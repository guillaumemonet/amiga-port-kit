package fr.eloane.kit.display.android;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import fr.eloane.kit.display.Button;
import fr.eloane.kit.display.DisplaySettings;
import fr.eloane.kit.display.Geometry;
import fr.eloane.kit.display.PadMixer;
import fr.eloane.kit.display.TouchKey;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Le pad tactile, dessiné par-dessus le jeu, dans les bandes noires autant que possible : un stick
 * à gauche (il se pose sous le pouce, et le suit quand il va trop loin), les boutons
 * {@link TouchKey.Place#ACTION} à droite, les petits boutons en haut.
 *
 * <p>Taille, opacité, vibration et visibilité viennent des réglages ({@link DisplaySettings}). En
 * mode automatique, le pad disparaît quand une manette ou un clavier sert ({@link #physicalInput})
 * et revient au premier toucher.
 */
@SuppressLint("ViewConstructor")
public final class VirtualPad extends View {

    /** Un bouton placé. */
    private record Key(TouchKey key, float x, float y, float rx, float ry, boolean round) {
        boolean hit(float px, float py) {
            float margin = round ? 1.2f : 1f;
            return Math.abs(px - x) <= rx * margin && Math.abs(py - y) <= ry * margin;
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

    private float homeX;
    private float homeY;
    private float radius;
    private float stickX;
    private float stickY;
    private float thumbX;
    private float thumbY;
    private int stickPointer = -1;
    private boolean hidden;

    public VirtualPad(Context context, PadMixer pad, Geometry geometry, DisplaySettings settings, List<TouchKey> layout) {
        super(context);
        this.pad = pad;
        this.geometry = geometry;
        this.settings = settings;
        this.layout = List.copyOf(layout);
        line.setStyle(Paint.Style.STROKE);
        label.setTextAlign(Paint.Align.CENTER);
        hidden = settings.touchPad() == DisplaySettings.TouchPad.NEVER;
    }

    /** Une manette ou un clavier vient de servir : en mode automatique, le pad se cache. */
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

    private float sizeFactor() {
        return switch (settings.touchSize()) {
            case SMALL -> 0.8f;
            case MEDIUM -> 1f;
            case LARGE -> 1.2f;
        };
    }

    private float alpha() {
        return switch (settings.touchOpacity()) {
            case LIGHT -> 0.5f;
            case MEDIUM -> 1f;
            case STRONG -> 1.6f;
        };
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        int pictureWidth = geometry.place(geometry.width(), geometry.height(), w, h, settings)[2];
        float k = sizeFactor();
        float side = Math.max((w - pictureWidth) / 2f, h * 0.36f);
        radius = Math.min(side * 0.42f, h * 0.24f) * k;
        homeX = side / 2;
        homeY = h * 0.64f;
        line.setStrokeWidth(h / 270f);

        keys.clear();
        float big = Math.min(side * 0.30f, h * 0.17f) * k;
        float cx = w - side / 2;
        float cy = h * 0.66f;
        List<TouchKey> actions = new ArrayList<>();
        for (TouchKey t : layout) {
            if (t.place() == TouchKey.Place.ACTION) {
                actions.add(t);
            }
        }
        float u = big * 1.25f;
        // positions autour du centre, en unités u, et rayon relatif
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
            keys.add(new Key(actions.get(i), x, cy + at[i][1] * u, r, r, true));
        }

        float tiny = Math.min(side * 0.17f, h * 0.075f) * k;
        float rx = tiny * 1.2f;
        float ry = tiny * 0.7f;
        float top = h * 0.11f;
        float step = rx * 2 + tiny * 0.5f;
        float margin = Math.max(side * 0.10f, rx * 0.3f);
        int left = 0;
        int right = 0;
        for (TouchKey t : layout) {
            if (t.place() == TouchKey.Place.TOP_LEFT) {
                keys.add(new Key(t, margin + rx + left++ * step, top, rx, ry, false));
            } else if (t.place() == TouchKey.Place.TOP_RIGHT) {
                keys.add(new Key(t, w - margin - rx - right++ * step, top, rx, ry, false));
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (settings.touchPad() == DisplaySettings.TouchPad.NEVER) {
            return false;
        }
        if (hidden) {
            hidden = false;
            invalidate();
        }
        int index = e.getActionIndex();
        int id = e.getPointerId(index);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                float x = e.getX(index);
                float y = e.getY(index);
                Key key = find(x, y);
                if (key != null) {
                    held.put(id, key);
                    if (settings.haptics()) {
                        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    }
                } else if (stickPointer < 0 && x < getWidth() * 0.45f) {
                    stickPointer = id;
                    boolean near = Math.hypot(x - homeX, y - homeY) < radius * 1.2;
                    stickX = near ? homeX : x;
                    stickY = near ? homeY : y;
                    thumbX = x;
                    thumbY = y;
                }
            }
            case MotionEvent.ACTION_MOVE -> {
                for (int p = 0; p < e.getPointerCount(); p++) {
                    if (e.getPointerId(p) != stickPointer) {
                        continue;
                    }
                    thumbX = e.getX(p);
                    thumbY = e.getY(p);
                    // au-delà du bord, le stick suit le pouce : revenir en arrière est immédiat
                    double distance = Math.hypot(thumbX - stickX, thumbY - stickY);
                    if (distance > radius) {
                        stickX += (float) ((thumbX - stickX) * (distance - radius) / distance);
                        stickY += (float) ((thumbY - stickY) * (distance - radius) / distance);
                    }
                }
            }
            case MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                if (id == stickPointer) {
                    stickPointer = -1;
                }
                held.remove(id);
            }
            case MotionEvent.ACTION_CANCEL -> {
                stickPointer = -1;
                held.clear();
            }
            default -> {
            }
        }
        apply();
        return true;
    }

    private Key find(float x, float y) {
        for (Key k : keys) {
            if (k.hit(x, y)) {
                return k;
            }
        }
        return null;
    }

    private void apply() {
        int bits = 0;
        for (Key k : held.values()) {
            bits |= k.key().button().bit();
        }
        if (stickPointer >= 0) {
            bits |= Button.directions(thumbX - stickX, thumbY - stickY, radius * 0.22f);
        }
        pad.set(PadMixer.TOUCH, bits);
        invalidate();
    }

    private static int alpha(int base, float factor) {
        return Math.min(255, Math.round(base * factor)) << 24 | 0xffffff;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (hidden) {
            return;
        }
        float a = alpha();
        for (Key k : keys) {
            fill.setColor(alpha(held.containsValue(k) ? 0x88 : 0x22, a));
            line.setColor(alpha(0x66, a));
            label.setColor(alpha(0xcc, Math.min(a, 1.2f)));
            if (k.round()) {
                canvas.drawCircle(k.x(), k.y(), k.rx(), fill);
                canvas.drawCircle(k.x(), k.y(), k.rx(), line);
            } else {
                float r = k.ry() * 0.35f;
                canvas.drawRoundRect(k.x() - k.rx(), k.y() - k.ry(), k.x() + k.rx(), k.y() + k.ry(), r, r, fill);
                canvas.drawRoundRect(k.x() - k.rx(), k.y() - k.ry(), k.x() + k.rx(), k.y() + k.ry(), r, r, line);
            }
            String text = k.key().label();
            label.setTextSize(Math.min(k.ry() * 0.8f, k.rx() * 2.4f / Math.max(2, text.length())));
            canvas.drawText(text, k.x(), k.y() + label.getTextSize() * 0.35f, label);
        }
        boolean on = stickPointer >= 0;
        float x = on ? stickX : homeX;
        float y = on ? stickY : homeY;
        fill.setColor(alpha(0x18, a));
        line.setColor(alpha(0x55, a));
        canvas.drawCircle(x, y, radius, fill);
        canvas.drawCircle(x, y, radius, line);
        fill.setColor(alpha(on ? 0x88 : 0x33, a));
        canvas.drawCircle(on ? thumbX : x, on ? thumbY : y, radius * 0.4f, fill);
    }
}
