package fr.eloane.kit.render2d;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class Sparks2DTest {

    @Test
    void lesEtincellesTombentSeteignentEtDisparaissent() {
        Sparks2D sparks = new Sparks2D();
        sparks.emit(100, 100, 10, -50, 1, 4, 0xFF8040);
        sparks.emit(0, 0, 0, 0, 0.1f, 2, 0xFFFFFF);
        sparks.step(0.05f, 200);
        assertEquals(2, sparks.size());
        sparks.step(0.1f, 200);
        assertEquals(1, sparks.size(), "la seconde a fini sa vie");
        GlowSprites glows = new GlowSprites();
        sparks.addTo(glows);
        assertEquals(1, glows.size());
        assertTrue(glows.x(0) > 100, "elle avance");
        assertTrue(glows.radius(0) < 4, "elle rapetisse en vieillissant");
        for (int i = 0; i < 40; i++) {
            sparks.step(0.05f, 200);
        }
        assertEquals(0, sparks.size());
    }

    @Test
    void auPlusMaxParticules() {
        Sparks2D sparks = new Sparks2D();
        for (int i = 0; i < Sparks2D.MAX + 100; i++) {
            sparks.emit(i, 0, 0, 0, 1, 1, 0x808080);
        }
        assertEquals(Sparks2D.MAX, sparks.size());
    }
}
