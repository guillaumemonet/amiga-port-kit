package fr.eloane.kit.oracle;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.TreeSet;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Le modèle 68020 de {@link Cpu68000} contre des vecteurs produits par Unicorn (QEMU, M68020) :
 * une instruction par vecteur, depuis un état tiré au hasard, et l'état d'arrivée comparé
 * registre par registre, SR, PC et chaque octet écrit. Les vecteurs viennent de
 * {@code tools/m68020_vectors.py} ; les écarts connus avec QEMU, où c'est le manuel de Motorola qui
 * tranche, sont listés dans {@link #KNOWN}.
 */
class Cpu68020VectorsTest {

    private static final int CODE = 0x400;
    private static final int HANDLER = 0x300;
    private static final int WIN = 0x1000;
    private static final int WIN_END = 0x11000;

    /** Cas où QEMU s'écarte du 68020 réel (voir la Javadoc de chaque entrée dans le rapport). */
    private static final java.util.Set<String> KNOWN = java.util.Set.of();

    /** Un bus qui note les adresses écrites. */
    private static final class Recording implements Bus {
        final RamBus ram = new RamBus();
        final TreeSet<Integer> written = new TreeSet<>();

        @Override
        public int read8(int address) {
            return ram.read8(address);
        }

        @Override
        public int read16(int address) {
            return ram.read16(address);
        }

        @Override
        public int read32(int address) {
            return ram.read32(address);
        }

        @Override
        public void write8(int address, int value) {
            written.add(address & 0xFFFFFF);
            ram.write8(address, value);
        }

        @Override
        public void write16(int address, int value) {
            write8(address, value >> 8);
            write8(address + 1, value);
        }

        @Override
        public void write32(int address, int value) {
            write16(address, value >>> 16);
            write16(address + 2, value);
        }
    }

    private static int fill(int address) {
        return (int) ((((address & 0xFFFFFFFFL) * 2654435761L) & 0xFFFFFFFFL) >>> 13) & 0xFF;
    }

    @ParameterizedTest
    @ValueSource(strings = {"indexed", "mull", "divl", "extb", "bitfield", "branchl", "chk2", "cas", "misc"})
    void family(String name) throws IOException {
        List<String> failures = new ArrayList<>();
        int total = 0;
        try (InputStream in = getClass().getResourceAsStream("/m68020/" + name + ".txt")) {
            assertTrue(in != null, "vecteurs " + name + " absents");
            BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.US_ASCII));
            for (String line; (line = r.readLine()) != null; ) {
                if (line.isBlank()) {
                    continue;
                }
                total++;
                String diff = run(line);
                if (diff != null && !KNOWN.contains(line.split("\\|")[2])) {
                    failures.add(diff);
                }
            }
        }
        StringBuilder report = new StringBuilder();
        for (int i = 0; i < Math.min(12, failures.size()); i++) {
            report.append('\n').append(failures.get(i));
        }
        assertTrue(failures.isEmpty(), failures.size() + " écart(s) sur " + total + report);
    }

    private static String run(String line) {
        String[] f = line.split("\\|", -1);
        int[] init = hex(f[1]);
        int[] code = hex(f[2]);
        int[] fin = hex(f[3]);

        Recording bus = new Recording();
        for (int v = 0; v < 256; v++) {
            bus.ram.write32(v * 4, HANDLER);
        }
        bus.ram.write16(HANDLER, 0x4E71);
        for (int a = WIN; a < WIN_END; a++) {
            bus.ram.write8(a, fill(a));
        }
        for (int i = 0; i < code.length; i++) {
            bus.ram.write16(CODE + 2 * i, code[i]);
        }
        Cpu68000 cpu = new Cpu68000(bus, Cpu68000.Model.MC68020);
        cpu.setSr(init[16]);
        System.arraycopy(init, 0, cpu.d, 0, 8);
        System.arraycopy(init, 8, cpu.a, 0, 8);
        cpu.setPc(CODE);
        cpu.step();

        StringBuilder diff = new StringBuilder();
        for (int i = 0; i < 8; i++) {
            if (cpu.d[i] != fin[i]) {
                diff.append(String.format(" D%d=%08X (attendu %08X)", i, cpu.d[i], fin[i]));
            }
            if (cpu.a[i] != fin[8 + i]) {
                diff.append(String.format(" A%d=%08X (attendu %08X)", i, cpu.a[i], fin[8 + i]));
            }
        }
        if (cpu.sr() != fin[16]) {
            diff.append(String.format(" SR=%04X (attendu %04X)", cpu.sr(), fin[16]));
        }
        if (cpu.pc() != fin[17]) {
            diff.append(String.format(" PC=%06X (attendu %06X)", cpu.pc(), fin[17]));
        }
        TreeMap<Integer, Integer> expected = new TreeMap<>();
        if (!f[4].isBlank()) {
            for (String w : f[4].trim().split(" ")) {
                String[] kv = w.split(":");
                expected.put(Integer.parseInt(kv[0], 16), Integer.parseInt(kv[1], 16));
            }
        }
        // une écriture qui laisse l'octet intact (lecture-modification-écriture de CAS, champ de
        // bits réécrit en mots longs) n'est pas un écart : on compare la valeur finale de chaque
        // octet écrit d'un côté ou de l'autre
        TreeSet<Integer> touched = new TreeSet<>(bus.written);
        touched.addAll(expected.keySet());
        for (int address : touched) {
            int want = expected.containsKey(address) ? expected.get(address) : initial(address, code);
            int got = bus.ram.read8(address);
            if (got != want) {
                diff.append(String.format(" [%06X]=%02X (attendu %02X)", address, got, want));
            }
        }
        return diff.length() == 0 ? null : f[2] + " :" + diff + "  <- " + f[1];
    }

    /** L'octet de départ à cette adresse : code, table des vecteurs, fenêtre de données ou zéro. */
    private static int initial(int address, int[] code) {
        if (address >= CODE && address < CODE + 2 * code.length) {
            int w = code[(address - CODE) / 2];
            return ((address - CODE) & 1) == 0 ? w >> 8 : w & 0xFF;
        }
        if (address < 0x400) {
            int v = address == HANDLER ? 0x4E : address == HANDLER + 1 ? 0x71 : 0;
            return address < 0x300 ? (HANDLER >> (8 * (3 - (address & 3)))) & 0xFF : v;
        }
        if (address >= WIN && address < WIN_END) {
            return fill(address);
        }
        return 0;
    }

    private static String hexSet(java.util.Set<Integer> s) {
        StringBuilder b = new StringBuilder();
        for (int a : s) {
            b.append(String.format("%06X ", a));
        }
        return b.toString().trim();
    }

    private static int[] hex(String s) {
        String[] t = s.trim().split(" ");
        int[] out = new int[t.length];
        for (int i = 0; i < t.length; i++) {
            out[i] = (int) Long.parseLong(t[i], 16);
        }
        return out;
    }
}
