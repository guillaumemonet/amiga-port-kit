package fr.eloane.kit.render2d;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class LayersAndAtlasTest {

    @Test
    void lesImagesDUnAtlasNeSeChevauchentPas() {
        TextureAtlas.Builder builder = new TextureAtlas.Builder(64);
        int[] sizes = {16, 8, 24, 5, 16, 30, 3, 12};
        for (int s : sizes) {
            builder.add(s, s, new int[s * s]);
        }
        TextureAtlas atlas = builder.build();
        assertEquals(sizes.length, atlas.size());
        for (int i = 0; i < atlas.size(); i++) {
            Region a = atlas.region(i);
            assertEquals(sizes[i], a.width());
            assertTrue(a.x() + a.width() <= atlas.texture().width() && a.y() + a.height() <= atlas.texture().height());
            for (int j = i + 1; j < atlas.size(); j++) {
                Region b = atlas.region(j);
                boolean apart = a.x() + a.width() <= b.x() || b.x() + b.width() <= a.x()
                        || a.y() + a.height() <= b.y() || b.y() + b.height() <= a.y();
                assertTrue(apart, i + " et " + j);
            }
        }
    }

    @Test
    void uneSeuleImageOccupeToutLAtlas() {
        TextureAtlas.Builder builder = new TextureAtlas.Builder(32);
        builder.add(2, 1, new int[] {0xFF112233, 0xFF445566});
        TextureAtlas atlas = builder.build();
        Region r = atlas.region(0);
        assertEquals(0, r.u0());
        assertEquals(1f, r.u1());
    }

    @Test
    void lesCalquesSeDessinentDuFondVersLAvant() {
        FakeGl fake = new FakeGl(true);
        SpriteBatch batch = new SpriteBatch();
        SpriteLayers layers = new SpriteLayers(3).scroll(0, 0.5f);
        Region a = Region.of(Texture.rgba(4, 4));
        Region b = Region.of(Texture.rgba(4, 4));
        layers.add(2, a, 0, 0);
        layers.add(0, b, 0, 0);
        layers.add(2, a, 1, 0);
        float[] m = new float[16];
        Camera2D camera = new Camera2D(320, 200);
        batch.begin(fake.gl, camera.matrix(m));
        layers.draw(batch, camera, m);
        batch.end();
        assertEquals(2, batch.drawCalls(), "b au fond, puis les deux a ensemble");
        assertEquals(0, layers.size(2));
    }

    @Test
    void laCameraFaitDuMondeDesCoordonneesOpenGl() {
        Camera2D camera = new Camera2D(320, 200).moveTo(100, 50);
        float[] m = camera.matrix(new float[16]);
        assertArrayEquals(new float[] {-1, 1}, apply(m, 100, 50), 1e-6f);
        assertArrayEquals(new float[] {1, -1}, apply(m, 420, 250), 1e-6f);
        camera.zoom(2);
        m = camera.matrix(m);
        assertArrayEquals(new float[] {1, -1}, apply(m, 260, 150), 1e-6f);
        float[] background = camera.matrix(new float[16], 0.5f);
        assertArrayEquals(new float[] {-1, 1}, apply(background, 50, 25), 1e-6f);
    }

    @Test
    void laCameraArrondiAuPixelDuJeu() {
        Camera2D camera = new Camera2D(320, 200).moveTo(10.4f, 0);
        assertArrayEquals(new float[] {-1, 1}, apply(camera.matrix(new float[16]), 10, 0), 1e-6f);
        camera.snap(false);
        assertFalse(Math.abs(apply(camera.matrix(new float[16]), 10, 0)[0] + 1) < 1e-6f);
    }

    @Test
    void laConversionDeReferenceSuitLesCouleursDeChaqueLigne() {
        byte[] indices = {1, 0, 1, 0};
        int[] colors = {0x000000, 0xFF0000, 0x000000, 0x00FF00};
        int[] rgb = new int[4];
        PaletteImage.toRgb(indices, colors, 2, 2, 2, rgb);
        assertArrayEquals(new int[] {0xFF0000, 0, 0x00FF00, 0}, rgb);
    }

    private static float[] apply(float[] m, float x, float y) {
        return new float[] {m[0] * x + m[4] * y + m[12], m[1] * x + m[5] * y + m[13]};
    }
}
