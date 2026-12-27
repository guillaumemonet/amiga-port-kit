package fr.eloane.kit.render2d;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class Water2DTest {

    @Test
    void auPlusHuitEtenduesEtToutSeRecreeApresUnePerteDuContexte() {
        FakeGl fake = new FakeGl(true);
        Water2D water = new Water2D(320, 200);
        for (int i = 0; i < 12; i++) {
            water.surface(0, 10 * i, 319, 199);
        }
        assertEquals(Water2D.MAX_SURFACES, water.surfaces());
        water.beginScene(fake.gl);
        water.draw(fake.gl);
        water.draw(fake.gl);
        assertEquals(1, fake.count("glCreateProgram"));
        assertEquals(2, fake.count("glDrawArrays"));
        water.forget();
        water.beginScene(fake.gl);
        water.draw(fake.gl);
        assertEquals(2, fake.count("glCreateProgram"));
        water.clearSurfaces();
        assertEquals(0, water.surfaces());
    }

    @Test
    void lesLueursPartentEnUnAppelEtRienSansLueur() {
        FakeGl fake = new FakeGl(false);
        GlowSprites glows = new GlowSprites();
        float[] m = Camera2D.pixels(new float[16], 320, 200);
        glows.draw(fake.gl, m);
        assertEquals(0, fake.count("glDrawElements"));
        for (int i = 0; i < 500; i++) {
            glows.add(i, i, 4, 0x808080);
        }
        glows.draw(fake.gl, m);
        assertEquals(1, fake.count("glDrawElements"));
    }
}
