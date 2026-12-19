package fr.eloane.kit.launcher.android;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import fr.eloane.kit.display.DisplaySettings;
import fr.eloane.kit.display.OptionList;

/**
 * L'écran « Options » : rendu, image, pad tactile, manettes. Chaque changement est enregistré tout
 * de suite. Il sert au lanceur, et par-dessus le jeu (bouton « Options » du pad tactile).
 *
 * <p>Gauche et droite (manette, clavier) changent la valeur de la ligne choisie ; toucher la ligne
 * ou ‹ › aussi.
 */
@SuppressLint("ViewConstructor")
public final class OptionsView extends FrameLayout {

    private final DisplaySettings settings;
    private final LinearLayout list;
    private Runnable changed = () -> { };

    /**
     * @param primary     texte du bouton principal (Jouer, Retour, Reprendre)
     * @param onPrimary   ce qu'il fait
     * @param secondary   texte du second bouton (Quitter), ou null
     * @param onSecondary ce qu'il fait
     */
    public OptionsView(Context context, DisplaySettings settings, String primary, Runnable onPrimary,
                       String secondary, Runnable onSecondary) {
        super(context);
        this.settings = settings;
        setBackgroundColor(context.getColor(R.color.kit_background));
        ScrollView scroll = new ScrollView(context);
        LinearLayout col = new LinearLayout(context);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(24), dp(12), dp(24), dp(24));
        scroll.addView(col);

        ImageView logo = new ImageView(context);
        logo.setImageResource(R.drawable.kit_studio_logo);
        logo.setAdjustViewBounds(true);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        col.addView(logo, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(70)));
        TextView title = text(21, R.color.kit_text, Typeface.BOLD);
        title.setText(OptionList.text("options"));
        title.setPadding(0, dp(8), 0, 0);
        col.addView(title);

        list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        col.addView(list);
        fill();

        col.addView(button(primary, true, v -> onPrimary.run()), buttonParams(20));
        if (secondary != null) {
            col.addView(button(secondary, false, v -> onSecondary.run()), buttonParams(10));
        }
        addView(scroll, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** Appelé après chaque changement enregistré (pour l'appliquer tout de suite). */
    public void onChanged(Runnable r) {
        changed = r == null ? () -> { } : r;
    }

    /** Met le choix sur la première ligne (manette, clavier). */
    public void focusFirst() {
        if (list.getChildCount() > 1) {
            list.getChildAt(1).requestFocus();
        }
    }

    /** Les lignes ; refaites après chaque changement (certaines dépendent des autres). */
    private void fill() {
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
                h.setText(section);
                h.setPadding(0, dp(18), 0, 0);
                list.addView(h);
            }
            LinearLayout row = new LinearLayout(getContext());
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

            LinearLayout texts = new LinearLayout(getContext());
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

            Runnable saved = () -> {
                settings.save();
                fill();
                changed.run();
            };
            less.setOnClickListener(v -> {
                o.previous();
                saved.run();
            });
            View.OnClickListener next = v -> {
                o.next();
                saved.run();
            };
            more.setOnClickListener(next);
            row.setOnClickListener(next);
            // manette ou clavier : gauche et droite changent la valeur
            row.setOnKeyListener((v, code, e) -> {
                if (e.getAction() != KeyEvent.ACTION_DOWN) {
                    return false;
                }
                if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
                    o.previous();
                } else if (code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    o.next();
                } else {
                    return false;
                }
                saved.run();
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

    private TextView text(float sp, int color, int style) {
        TextView t = new TextView(getContext());
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(getContext().getColor(color));
        t.setTypeface(Typeface.create(Typeface.SANS_SERIF, style));
        return t;
    }

    private Button button(String label, boolean primary, View.OnClickListener l) {
        Button b = new Button(getContext());
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        b.setTextColor(getContext().getColor(primary ? R.color.kit_background : R.color.kit_text));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(8));
        if (primary) {
            bg.setColor(getContext().getColor(R.color.kit_cyan));
        } else {
            bg.setColor(0x00000000);
            bg.setStroke(dp(1), getContext().getColor(R.color.kit_cyan));
        }
        b.setBackground(bg);
        b.setStateListAnimator(null);
        b.setOnClickListener(l);
        return b;
    }

    private LinearLayout.LayoutParams buttonParams(int topDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        p.topMargin = dp(topDp);
        return p;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
