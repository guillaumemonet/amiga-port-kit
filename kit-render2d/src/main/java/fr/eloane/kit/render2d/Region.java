package fr.eloane.kit.render2d;

/**
 * Un rectangle de pixels dans une texture : une image d'un atlas, ou une case d'une planche de
 * sprites. Les coordonnées de texture visent les bords des pixels.
 */
public record Region(Texture texture, int x, int y, int width, int height) {

    /** Toute la texture. */
    public static Region of(Texture texture) {
        return new Region(texture, 0, 0, texture.width(), texture.height());
    }

    public float u0() {
        return (float) x / texture.width();
    }

    public float v0() {
        return (float) y / texture.height();
    }

    public float u1() {
        return (float) (x + width) / texture.width();
    }

    public float v1() {
        return (float) (y + height) / texture.height();
    }
}
