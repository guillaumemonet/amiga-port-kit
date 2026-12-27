package fr.eloane.kit.render2d;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class SpriteBatchTest {

    private final float[] matrix = Camera2D.pixels(new float[16], 320, 200);

    @Test
    void milleSpritesDUneMemeTexturePartentEnUnAppel() {
        FakeGl fake = new FakeGl(true);
        SpriteBatch batch = new SpriteBatch();
        Region r = Region.of(Texture.rgba(16, 16));
        batch.begin(fake.gl, matrix);
        for (int i = 0; i < 1000; i++) {
            batch.draw(r, i % 320, i % 200);
        }
        batch.end();
        assertEquals(1, batch.drawCalls());
        assertEquals(1000, batch.sprites());
        assertEquals(1, fake.count("glDrawElements"));
    }

    @Test
    void chaqueChangementDeTextureEnvoieLeLot() {
        FakeGl fake = new FakeGl(false);
        SpriteBatch batch = new SpriteBatch();
        Region a = Region.of(Texture.rgba(8, 8));
        Region b = Region.of(Texture.rgba(8, 8));
        batch.begin(fake.gl, matrix);
        batch.draw(a, 0, 0);
        batch.draw(a, 1, 0);
        batch.draw(b, 2, 0);
        batch.draw(a, 3, 0);
        batch.end();
        assertEquals(3, batch.drawCalls());
    }

    @Test
    void unLotPleinPartAvantLaSuite() {
        FakeGl fake = new FakeGl(true);
        SpriteBatch batch = new SpriteBatch(100);
        Region r = Region.of(Texture.rgba(4, 4));
        batch.begin(fake.gl, matrix);
        for (int i = 0; i < 250; i++) {
            batch.draw(r, 0, 0);
        }
        batch.end();
        assertEquals(3, batch.drawCalls());
    }

    @Test
    void leMelangeAdditifEnvoieLeLot() {
        FakeGl fake = new FakeGl(true);
        SpriteBatch batch = new SpriteBatch();
        Region r = Region.of(Texture.rgba(4, 4));
        batch.begin(fake.gl, matrix);
        batch.draw(r, 0, 0);
        batch.blend(SpriteBatch.Blend.ADDITIVE);
        batch.draw(r, 0, 0);
        batch.end();
        assertEquals(2, batch.drawCalls());
    }

    @Test
    void enProfil3LeLotAUnVao() {
        FakeGl fake = new FakeGl(true);
        SpriteBatch batch = new SpriteBatch();
        batch.begin(fake.gl, matrix);
        batch.end();
        assertEquals(1, fake.count("glGenVertexArray"));
        FakeGl old = new FakeGl(false);
        batch = new SpriteBatch();
        batch.begin(old.gl, matrix);
        batch.end();
        assertEquals(0, old.count("glGenVertexArray"));
    }

    @Test
    void apresUnePerteDuContexteToutSeRecree() {
        FakeGl fake = new FakeGl(true);
        GlResources resources = new GlResources();
        SpriteBatch batch = resources.add(new SpriteBatch());
        Texture t = resources.add(Texture.rgba(4, 4));
        batch.begin(fake.gl, matrix);
        batch.draw(Region.of(t), 0, 0);
        batch.end();
        batch.begin(fake.gl, matrix);
        batch.draw(Region.of(t), 0, 0);
        batch.end();
        assertEquals(1, fake.count("glCreateProgram"));
        assertEquals(1, fake.count("glTexImage2D"));
        resources.forget();
        batch.begin(fake.gl, matrix);
        batch.draw(Region.of(t), 0, 0);
        batch.end();
        assertEquals(2, fake.count("glCreateProgram"));
        assertEquals(2, fake.count("glTexImage2D"));
    }

    @Test
    void onNeDessineQuEntreBeginEtEnd() {
        SpriteBatch batch = new SpriteBatch();
        assertThrows(IllegalStateException.class, () -> batch.draw(Region.of(Texture.rgba(1, 1)), 0, 0));
    }
}
