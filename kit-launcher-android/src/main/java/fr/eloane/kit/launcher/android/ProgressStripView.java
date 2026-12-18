package fr.eloane.kit.launcher.android;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.View;

/** Barre de progression fine, du cyan au rouge du logo, collée au bas de l'écran. */
public final class ProgressStripView extends View {

    private final Paint rail = new Paint();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shine = new Paint();
    private float fraction;

    public ProgressStripView(Context context) {
        super(context);
        rail.setColor(context.getColor(R.color.kit_sunken));
        shine.setColor(0x46FFFFFF);
    }

    public void setFraction(float f) {
        float v = Math.max(0f, Math.min(1f, f));
        if (v != fraction) {
            fraction = v;
            invalidate();
        }
    }

    public float fraction() {
        return fraction;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        // Le dégradé couvre toute la largeur : la tête de la barre vire au rouge en approchant de la fin.
        fill.setShader(new LinearGradient(0, 0, Math.max(1, w), 0,
                getContext().getColor(R.color.kit_cyan), getContext().getColor(R.color.kit_red), Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth();
        int h = getHeight();
        c.drawRect(0, 0, w, h, rail);
        float end = w * fraction;
        if (end > 0) {
            c.drawRect(0, 0, end, h, fill);
            c.drawRect(0, 0, end, Math.max(1, h / 3f), shine);
        }
    }
}
