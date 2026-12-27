package fr.eloane.kit.render2d;

/**
 * De petites particules lumineuses (étincelles, gouttes, braises) : chacune part d'un point avec
 * une vitesse, tombe sous la pesanteur, s'éteint en douceur, puis disparaît. Elles sont calculées
 * sur le processeur, sans allocation, et dessinées en lueurs ({@link #addTo}). Le jeu les fait
 * naître ({@link #emit}) et les fait avancer à son rythme ({@link #step}) : elles ne changent rien
 * au jeu.
 */
public final class Sparks2D {

    /** Les particules en vie, au plus ; les suivantes sont ignorées. */
    public static final int MAX = 1024;

    private final float[] x = new float[MAX];
    private final float[] y = new float[MAX];
    private final float[] vx = new float[MAX];
    private final float[] vy = new float[MAX];
    private final float[] age = new float[MAX];
    private final float[] life = new float[MAX];
    private final float[] radius = new float[MAX];
    private final int[] rgb = new int[MAX];
    private int count;

    /** Enlève toutes les particules. */
    public void clear() {
        count = 0;
    }

    /**
     * Une particule, en pixels de l'image (y vers le bas).
     *
     * @param vx     vitesse, en pixels par seconde
     * @param vy     vitesse, en pixels par seconde (négative : vers le haut)
     * @param life   durée de vie, en secondes
     * @param radius rayon de sa lueur
     * @param color  couleur au départ ({@code 0xRRGGBB}), qui s'éteint avec l'âge
     */
    public void emit(float x, float y, float vx, float vy, float life, float radius, int color) {
        if (count == MAX || life <= 0) {
            return;
        }
        int i = count++;
        this.x[i] = x;
        this.y[i] = y;
        this.vx[i] = vx;
        this.vy[i] = vy;
        this.age[i] = 0;
        this.life[i] = life;
        this.radius[i] = radius;
        this.rgb[i] = color & 0xFFFFFF;
    }

    /**
     * Fait avancer les particules de {@code seconds}, sous une pesanteur de {@code gravity} pixels
     * par seconde², et enlève celles qui ont fini leur vie.
     */
    public void step(float seconds, float gravity) {
        int i = 0;
        while (i < count) {
            age[i] += seconds;
            if (age[i] >= life[i]) {
                int last = --count;
                x[i] = x[last];
                y[i] = y[last];
                vx[i] = vx[last];
                vy[i] = vy[last];
                age[i] = age[last];
                life[i] = life[last];
                radius[i] = radius[last];
                rgb[i] = rgb[last];
                continue;
            }
            vy[i] += gravity * seconds;
            x[i] += vx[i] * seconds;
            y[i] += vy[i] * seconds;
            i++;
        }
    }

    public int size() {
        return count;
    }

    /** Ajoute une lueur par particule, de plus en plus faible et petite avec l'âge. */
    public void addTo(GlowSprites glows) {
        for (int i = 0; i < count; i++) {
            float left = 1 - age[i] / life[i];
            int c = rgb[i];
            int r = (int) ((c >> 16 & 0xFF) * left);
            int g = (int) ((c >> 8 & 0xFF) * left);
            int b = (int) ((c & 0xFF) * left);
            glows.add(x[i], y[i], radius[i] * (0.5f + 0.5f * left), r << 16 | g << 8 | b);
        }
    }
}
