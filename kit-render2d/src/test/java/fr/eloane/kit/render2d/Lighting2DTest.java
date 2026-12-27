package fr.eloane.kit.render2d;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class Lighting2DTest {

    private static int quads(FakeGl fake, Lighting2D lighting) {
        int before = fake.count("glDrawArrays");
        lighting.beginScene(fake.gl);
        lighting.finish(fake.gl, 0, 640, 400);
        return fake.count("glDrawArrays") - before;
    }

    @Test
    void chaqueNiveauFaitSesPasses() {
        FakeGl fake = new FakeGl(true);
        Lighting2D lighting = new Lighting2D(320, 200);
        lighting.light(10, 10, 20, 0xFFFFFF);
        assertEquals(1, quads(fake, lighting.quality(Lighting2D.Quality.OFF)));
        assertEquals(0, fake.count("glDrawElements"), "sans éclairage, aucune lumière dessinée");
        assertEquals(1, quads(fake, lighting.quality(Lighting2D.Quality.BASIC)));
        assertEquals(1, quads(fake, lighting.quality(Lighting2D.Quality.ADVANCED)));
        assertEquals(5, quads(fake, lighting.quality(Lighting2D.Quality.COMPLETE)), "éclairage, clarté, deux flous, halo");
    }

    @Test
    void lesLumieresSontSansLimiteEtPartentEnUnAppel() {
        FakeGl fake = new FakeGl(false);
        Lighting2D lighting = new Lighting2D(320, 200).quality(Lighting2D.Quality.BASIC);
        for (int i = 0; i < 1000; i++) {
            lighting.light(i % 320, i % 200, 16, 0x808080);
        }
        assertEquals(1000, lighting.lights());
        quads(fake, lighting);
        assertEquals(1, fake.count("glDrawElements"));
        lighting.clearLights();
        assertEquals(0, lighting.lights());
    }

    @Test
    void apresUnePerteDuContexteToutSeRecree() {
        FakeGl fake = new FakeGl(true);
        Lighting2D lighting = new Lighting2D(320, 200).quality(Lighting2D.Quality.COMPLETE);
        quads(fake, lighting);
        quads(fake, lighting);
        int programs = fake.count("glCreateProgram");
        int framebuffers = fake.count("glGenFramebuffer");
        assertEquals(5, programs);
        assertEquals(5, framebuffers, "scène, lumière, image éclairée, deux pour le halo");
        lighting.forget();
        quads(fake, lighting);
        assertEquals(2 * programs, fake.count("glCreateProgram"));
        assertEquals(2 * framebuffers, fake.count("glGenFramebuffer"));
    }
}
