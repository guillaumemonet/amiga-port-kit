package fr.eloane.kit.adf;

import java.io.ByteArrayOutputStream;

/** Archives LHA synthétiques pour les tests (méthode {@code -lh0-}, sans compression). */
public final class LhaFixtures {

    private LhaFixtures() {
    }

    /** Une entrée stockée ; {@code crc} : CRC-16/ARC du contenu (0xBB3D pour "123456789"). */
    public static byte[] stored(String name, byte[] content, int crc) {
        byte[] n = name.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        byte[] h = new byte[24 + n.length];
        h[0] = (byte) (22 + n.length);
        System.arraycopy("-lh0-".getBytes(), 0, h, 2, 5);
        for (int i = 0; i < 4; i++) {
            h[7 + i] = (byte) (content.length >> 8 * i);
            h[11 + i] = (byte) (content.length >> 8 * i);
        }
        h[21] = (byte) n.length;
        System.arraycopy(n, 0, h, 22, n.length);
        h[22 + n.length] = (byte) crc;
        h[23 + n.length] = (byte) (crc >> 8);
        for (int i = 2; i < h.length; i++) {
            h[1] += h[i];
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(h, 0, h.length);
        out.write(content, 0, content.length);
        out.write(0);
        return out.toByteArray();
    }


    /** CRC-16/ARC, celui des archives LHA. */
    public static int crc16(byte[] data) {
        int crc = 0;
        for (byte b : data) {
            crc ^= b & 0xFF;
            for (int k = 0; k < 8; k++) {
                crc = (crc & 1) != 0 ? crc >>> 1 ^ 0xA001 : crc >>> 1;
            }
        }
        return crc;
    }

    /** Plusieurs entrées stockées à la suite, avec leur CRC calculé. */
    public static byte[] archive(String[] names, byte[][] contents) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int i = 0; i < names.length; i++) {
            byte[] one = stored(names[i], contents[i], crc16(contents[i]));
            out.write(one, 0, one.length - 1);   // sans l'octet de fin
        }
        out.write(0);
        return out.toByteArray();
    }
}
