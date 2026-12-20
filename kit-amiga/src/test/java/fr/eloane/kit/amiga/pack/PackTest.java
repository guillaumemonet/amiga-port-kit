package fr.eloane.kit.amiga.pack;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.time.Duration;
import java.util.List;
import java.util.Random;
import java.util.function.Function;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * Tests sans donnée de jeu (ils tournent partout) : aller-retour avec les compresseurs de
 * {@link PackFixtures}, détection, et robustesse (une entrée abîmée lève une
 * {@link DepackException}, jamais une autre exception ni une boucle sans fin). La comparaison aux
 * anciens décodeurs des portages, sur les vrais fichiers, est dans {@link CorpusTest}.
 */
class PackTest {

    private static final List<byte[]> SAMPLES = PackFixtures.samples();

    private static void roundTrip(String name, Function<byte[], byte[]> pack, Function<byte[], byte[]> unpack) {
        for (byte[] data : SAMPLES) {
            byte[] packed = pack.apply(data);
            assertArrayEquals(data, unpack.apply(packed), name + " " + data.length + " octets");
        }
    }

    @Test
    void allerRetour() {
        for (Lzh.Method m : Lzh.Method.values()) {
            roundTrip("LZH " + m, d -> PackFixtures.lzh(d, m), p -> Lzh.decode(p, 0, p.length, sizeOf(p, m), m));
        }
        roundTrip("=SB=", PackFixtures::sb, SbPack::unpack);
        roundTrip("ByteKiller", PackFixtures::byteKiller, ByteKiller::unpack);
        roundTrip("ByteKiller (taille en fin)", PackFixtures::byteKillerTrailer, ByteKiller::unpackTrailer);
        roundTrip("PowerPacker", PackFixtures::powerPacker, PowerPacker::unpack);
        roundTrip("Crunch-Mania CrM!", PackFixtures::crunchManiaFast, CrunchMania::unpack);
        roundTrip("TPWM", PackFixtures::tpwm, Tpwm::unpack);
    }

    /** La taille dépackée n'est pas dans un flux LZH nu : on la retrouve par l'échantillon d'origine. */
    private static int sizeOf(byte[] packed, Lzh.Method m) {
        for (byte[] d : SAMPLES) {
            if (java.util.Arrays.equals(PackFixtures.lzh(d, m), packed)) {
                return d.length;
            }
        }
        throw new AssertionError();
    }

    @Test
    void depackDetecteEtDepacke() {
        byte[] data = SAMPLES.get(3);
        assertSame(Depack.Format.SB, Depack.detect(PackFixtures.sb(data)));
        assertSame(Depack.Format.POWERPACKER, Depack.detect(PackFixtures.powerPacker(data)));
        assertSame(Depack.Format.CRUNCHMANIA, Depack.detect(PackFixtures.crunchManiaFast(data)));
        assertSame(Depack.Format.TPWM, Depack.detect(PackFixtures.tpwm(data)));
        assertArrayEquals(data, Depack.unpack(PackFixtures.powerPacker(data)));
        // ByteKiller n'a pas de signature : Depack ne le reconnaît pas, on l'appelle directement
        assertNull(Depack.detect(PackFixtures.byteKiller(data)));
        assertFalse(Depack.isPacked(data));
        assertSame(data, Depack.unpack(data));
        assertTrue(ByteKiller.isHeader(PackFixtures.byteKiller(data)));
    }

    @Test
    void tailleDeclareeAbsurdeRefusee() {
        byte[] sb = PackFixtures.sb(SAMPLES.get(0));
        sb[4] = 0x7F;                                       // 2 Go annoncés
        assertThrows(DepackException.class, () -> SbPack.unpack(sb));
    }

    /**
     * Fichiers tronqués, octets changés au hasard, déchets après une signature : chaque décodeur doit
     * rendre des octets ou lever {@link DepackException}, en temps borné.
     */
    @Test
    void robustesse() {
        Random r = new Random(68000);
        byte[] data = SAMPLES.get(4);
        List<Object[]> formats = List.of(
                new Object[] {"=SB=", PackFixtures.sb(data), (Function<byte[], byte[]>) SbPack::unpack},
                new Object[] {"ByteKiller", PackFixtures.byteKiller(data), (Function<byte[], byte[]>) ByteKiller::unpack},
                new Object[] {"ByteKiller fin", PackFixtures.byteKillerTrailer(data),
                    (Function<byte[], byte[]>) ByteKiller::unpackTrailer},
                new Object[] {"PowerPacker", PackFixtures.powerPacker(data), (Function<byte[], byte[]>) PowerPacker::unpack},
                new Object[] {"CrM!", PackFixtures.crunchManiaFast(data), (Function<byte[], byte[]>) CrunchMania::unpack},
                new Object[] {"TPWM", PackFixtures.tpwm(data), (Function<byte[], byte[]>) Tpwm::unpack},
                new Object[] {"Depack", PackFixtures.powerPacker(data), (Function<byte[], byte[]>) Depack::unpack});
        Assertions.assertTimeoutPreemptively(Duration.ofSeconds(60), () -> {
            for (Object[] f : formats) {
                String name = (String) f[0];
                byte[] good = (byte[]) f[1];
                @SuppressWarnings("unchecked")
                Function<byte[], byte[]> unpack = (Function<byte[], byte[]>) f[2];
                for (int cut = 0; cut < good.length; cut += 1 + cut / 8) {
                    tolerant(name + " tronqué à " + cut, unpack, java.util.Arrays.copyOf(good, cut));
                }
                for (int i = 0; i < 400; i++) {
                    byte[] bad = good.clone();
                    for (int k = 1 + r.nextInt(4); k > 0; k--) {
                        bad[r.nextInt(bad.length)] ^= (byte) (1 + r.nextInt(255));
                    }
                    tolerant(name + " abîmé #" + i, unpack, bad);
                }
                for (int i = 0; i < 100; i++) {
                    byte[] junk = new byte[16 + r.nextInt(600)];
                    r.nextBytes(junk);
                    System.arraycopy(good, 0, junk, 0, Math.min(8, good.length));    // signature et taille gardées
                    tolerant(name + " déchets #" + i, unpack, junk);
                }
            }
        });
    }

    @Test
    void robustesseDesFormatsSansCompresseurDeTest() {
        Random r = new Random(1200);
        int[] magics = {Rnc.MAGIC1, Rnc.MAGIC2, 0x494D5021 /* IMP! */, CrunchMania.MAGIC_LZH, StoneCracker.MAGIC};
        Assertions.assertTimeoutPreemptively(Duration.ofSeconds(60), () -> {
            for (int magic : magics) {
                for (int i = 0; i < 2000; i++) {
                    byte[] junk = new byte[24 + r.nextInt(400)];
                    r.nextBytes(junk);
                    PackFixtures.be32(junk, 0, magic);
                    PackFixtures.be32(junk, 4, r.nextInt(5000));
                    PackFixtures.be32(junk, 8, r.nextInt(junk.length));
                    tolerant(Integer.toHexString(magic), Depack::unpack, junk);
                    tolerant("S404 " + i, d -> StoneCracker.unpack(d, 0), junk);
                    tolerant("Rnc clé " + i, d -> Rnc.unpack(d, 0, 0x1234), junk);
                }
            }
        });
    }

    private static void tolerant(String what, Function<byte[], byte[]> unpack, byte[] in) {
        try {
            unpack.apply(in);
        } catch (DepackException expected) {
            // refus propre
        } catch (RuntimeException e) {
            fail(what + " : " + e, e);
        }
    }

    @Test
    void crc16Arc() {
        assertEquals(0xBB3D, Rnc.crc16("123456789".getBytes(), 0, 9));
    }

    /** Flux {@code CrM!} écrit à la main, sans {@link PackFixtures} : deux littéraux, « B » puis « A ». */
    @Test
    void crunchManiaFastLiteralBitIsOne() {
        byte[] f = {'C', 'r', 'M', '!', 0, 0, 0, 0, 0, 2, 0, 0, 0, 6, 0x41, (byte) 0xA1, 0x40, 0, 0, 2};
        assertArrayEquals(new byte[] {'A', 'B'}, CrunchMania.unpack(f));
    }
}
