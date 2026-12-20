package fr.eloane.kit.audio;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Lecteur de modules MED / OctaMED (MMD0, MMD1, MMD2 et MMD3), 4 voies, sur une {@link Paula} du kit.
 *
 * <p>Écrit d'après le format MMD public et le comportement relevé sur le lecteur d'origine des
 * MMD0/MMD1, sans reprise de son code : ordre de l'arpège, profondeurs du vibrato et du trémolo,
 * maintien et extinction des instruments (hold/decay), notes au-delà de si-3 repliées sur la
 * dernière octave, minuterie CIA PAL (tempo de 1 à 10 : table SoundTracker ; au-delà
 * 470 000 / tempo, soit 49,8 pas par seconde au tempo 33). Le mode BPM et le mode 8 voies d'OctaMED
 * suivent la conversion d'OpenMPT (licence BSD à 3 clauses, voir {@code THIRD-PARTY.md}).
 *
 * <p>Ce que jouent les jeux : échantillons 8 bits (les instruments synthétiques, hybrides,
 * multi-octaves et 16 bits restent muets), quatre premières pistes de chaque bloc. Indicateurs du
 * morceau : volume en hexadécimal ou en décimal, glissés à la SoundTracker (pas au premier pas de la
 * ligne) ou à chaque pas, filtre allumé au départ.
 *
 * <p>Commandes : 00 arpège, 01/02 glissé, 03 portamento, 04 vibrato (deux fois plus profond qu'en
 * PT), 05/06 portamento ou vibrato et volume, 07 trémolo, 08 maintien et extinction, 09 vitesse,
 * 0A/0D glissé de volume, 0B saut de position, 0C volume (8x : volume par défaut de l'instrument),
 * 0F tempo et ses fonctions (00 bloc suivant, F1 deux fois, F2 en retard, F3 trois fois, F8/F9
 * filtre, FD hauteur seule, FE arrêt, FF note coupée), 11/12 glissés fins, 13 hauteur baissée trois
 * pas, 14 vibrato PT, 15 accord fin, 16 boucle, 18 coupure, 19 décalage d'échantillon, 1A/1B glissés
 * fins de volume, 1D bloc suivant à la ligne, 1E ligne répétée, 1F retard et répétition. Les
 * commandes MIDI et de synthèse sont ignorées.
 */
public final class OctaMed extends Replayer {

    /** Cadence du mode 8 voies (tempo 1 à 10), en BPM « classiques ». */
    private static final int[] EIGHT_CHANNEL_BPM = {179, 164, 152, 141, 131, 123, 116, 110, 104, 99};

    /** Minuterie CIA des tempos 1 à 10 (vitesses SoundTracker), mêmes durées que le lecteur d'origine. */
    private static final int[] ST_TIMER = {2417, 4833, 7250, 9666, 12083, 14500, 16916, 19332, 21436, 24163};
    private static final double CIA_PAL = 709379.0;

    private static final int FLAG_FILTERON = 0x01, FLAG_VOLHEX = 0x10, FLAG_STSLIDE = 0x20,
            FLAG_8CHANNEL = 0x40, FLAG2_BPM = 0x20;

    private static final class Instr {
        int start, length;          // octets dans le module ; premier bloc joué
        int loopStart, loopLength;  // octets ; boucle si loopLength > 2
        int volume, transpose, finetune, hold, decay;
    }

    private final byte[] d;
    private final String title;
    private final int cellSize, blockHeader;
    private final int[] order;
    private final int[] blockOff, blockTracks, blockLines;
    private final Instr[] instr = new Instr[64];
    private final int[] trackVolume = new int[4];
    private final int masterVolume, playTranspose, flags, flags2, defaultTempo, defaultSpeed;

    // ------------------------------------------------------------------ lecture du module

    /** Les octets commencent par MMD0 à MMD3. */
    public static boolean is(byte[] d) {
        return d != null && d.length >= 52 && d[0] == 'M' && d[1] == 'M' && d[2] == 'D'
                && d[3] >= '0' && d[3] <= '3';
    }

    /** Un module lu depuis ses octets (gardés tels quels : les échantillons y sont lus). */
    public static OctaMed of(byte[] module, Paula paula) throws IOException {
        return new OctaMed(module, paula);
    }

    public OctaMed(byte[] module, Paula paula) throws IOException {
        super(paula);
        if (!is(module)) {
            throw new IOException("pas un module MED (MMD0 à MMD3)");
        }
        d = module;
        try {
            int version = d[3] - '0';
            cellSize = version == 0 ? 3 : 4;
            blockHeader = version == 0 ? 2 : 8;
            int song = ptr(8), blockArr = ptr(16), smplArr = ptr(24), exp = u32(32);
            int numBlocks = u16(song + 504), songLen = u16(song + 506);
            blockOff = new int[numBlocks];
            blockTracks = new int[numBlocks];
            blockLines = new int[numBlocks];
            for (int b = 0; b < numBlocks; b++) {
                int o = ptr(blockArr + 4 * b);
                blockOff[b] = o;
                blockTracks[b] = version == 0 ? u8(o) : u16(o);
                blockLines[b] = (version == 0 ? u8(o + 1) : u16(o + 2)) + 1;
            }
            List<Integer> seq = new ArrayList<>();
            if (version < 2) {
                for (int i = 0; i < Math.min(songLen, 256); i++) {
                    seq.add(u8(song + 508 + i));
                }
                for (int t = 0; t < 4; t++) {
                    trackVolume[t] = Math.min(64, u8(song + 770 + t));
                }
            } else {
                int pseqs = ptr(song + 508), sections = ptr(song + 512), vols = u32(song + 516);
                int numTracks = u16(song + 520), numPseqs = u16(song + 522);
                for (int s = 0; s < songLen; s++) {
                    int k = u16(sections + 2 * s);
                    if (k >= numPseqs) {
                        continue;
                    }
                    int ps = ptr(pseqs + 4 * k);
                    for (int i = 0, n = u16(ps + 40); i < n; i++) {
                        int e = u16(ps + 42 + 2 * i);
                        if (e < 0x8000) { // au-delà : commandes de séquence (sauts, arrêt)
                            seq.add(e);
                        }
                    }
                }
                for (int t = 0; t < 4; t++) {
                    trackVolume[t] = vols != 0 && t < numTracks ? Math.min(64, u8(vols + t)) : 64;
                }
            }
            order = seq.stream().filter(b -> b < numBlocks).mapToInt(Integer::intValue).toArray();
            if (order.length == 0) {
                throw new IOException("module MED sans séquence");
            }
            for (int t = 0; t < 4; t++) {
                if (trackVolume[t] == 0) {
                    trackVolume[t] = 64;
                }
            }
            defaultTempo = u16(song + 764);
            playTranspose = d[song + 766];
            flags = u8(song + 767);
            flags2 = u8(song + 768);
            defaultSpeed = u8(song + 769) == 0 ? 6 : u8(song + 769);
            masterVolume = u8(song + 786) == 0 ? 64 : Math.min(64, u8(song + 786));
            int numSamples = u8(song + 787) == 0 ? 63 : Math.min(63, u8(song + 787));
            int ext = 0, extSize = 0, extCount = 0;
            if (exp != 0 && exp + 12 <= d.length) {
                ext = u32(exp + 4);
                extCount = u16(exp + 8);
                extSize = u16(exp + 10);
            }
            String name = "";
            if (exp != 0 && exp + 48 <= d.length) {
                int at = u32(exp + 44), len = u32(exp + 48);
                if (at > 0 && len > 0 && at + len <= d.length) {
                    name = new String(d, at, len, StandardCharsets.ISO_8859_1).trim();
                }
            }
            title = name.replace("\0", "");
            for (int i = 0; i < numSamples; i++) {
                int p = u32(smplArr + 4 * i);
                if (p == 0 || p + 6 > d.length) {
                    continue;
                }
                int len = u32(p), type = (short) u16(p + 4);
                if (type != 0 || len <= 0) {
                    continue; // synthétique, hybride, multi-octave, 16 bits : muet
                }
                Instr in = new Instr();
                in.start = p + 6;
                in.length = Math.min(len, d.length - in.start) & ~1;
                int m = song + 8 * i;
                int rep = u16(m) * 2, replen = u16(m + 2) * 2;
                in.volume = Math.min(64, u8(m + 6));
                in.transpose = d[m + 7];
                if (replen > 2 && rep < in.length) {
                    in.loopStart = in.start + rep;
                    in.loopLength = Math.min(replen, in.length - rep);
                    in.length = rep + in.loopLength; // le son s'arrête à la fin de sa boucle
                }
                if (ext != 0 && i < extCount && extSize >= 2) {
                    in.hold = u8(ext + i * extSize);
                    in.decay = u8(ext + i * extSize + 1);
                }
                if (ext != 0 && i < extCount && extSize >= 4) {
                    in.finetune = d[ext + i * extSize + 3];
                }
                instr[i + 1] = in;
            }
        } catch (IndexOutOfBoundsException e) {
            throw new IOException("module MED tronqué", e);
        }
        rewind();
    }

    private int u8(int o) {
        return d[o] & 0xFF;
    }

    private int u16(int o) {
        return ((d[o] & 0xFF) << 8) | (d[o + 1] & 0xFF);
    }

    private int u32(int o) {
        return (u16(o) << 16) | u16(o + 2);
    }

    /** Un pointeur obligatoire du module. */
    private int ptr(int o) {
        int p = u32(o);
        if (p <= 0 || p >= d.length) {
            throw new IndexOutOfBoundsException("pointeur " + p);
        }
        return p;
    }

    /** Le nom du morceau (vide s'il n'en a pas). */
    public String title() {
        return title;
    }

    /** Nombre de positions de la séquence jouée. */
    public int length() {
        return order.length;
    }

    // ------------------------------------------------------------------ état de lecture

    private static final class Chan {
        int ins;                     // dernier instrument, 0 : aucun
        int note = -1;               // note jouée, 0 à 35
        int period, wanted, portaSpeed, finetune, volume;
        int cmd, arg;
        int vibPos, vibCmd, tremPos, tremCmd;
        int pendingNote, pendingIns, pendingOffset; // note retardée
        int loopRow, loopCount;
        int hold = -1, decay, decaying; // maintien en pas (-1 : sans), puis extinction par pas
    }

    private final Chan[] ch = new Chan[4];
    /** volume par défaut des instruments (0C 8x le change en cours de morceau) */
    private final int[] defaultVolume = new int[64];
    private int pos, row, counter, speed, tempo;
    private int repeatRow;
    private boolean repeating, looped;
    private int jumpPos = -1, breakRow = -1, loopTo = -1;

    @Override
    void reset() {
        rewind();
        filter((flags & FLAG_FILTERON) != 0);
    }

    private void rewind() {
        for (int c = 0; c < 4; c++) {
            ch[c] = new Chan();
        }
        for (int i = 1; i < 64; i++) {
            defaultVolume[i] = instr[i] == null ? 0 : instr[i].volume;
        }
        pos = 0;
        row = 0;
        counter = 0;
        speed = defaultSpeed;
        tempo = defaultTempo;
        repeatRow = 0;
        jumpPos = -1;
        breakRow = -1;
        loopTo = -1;
        repeating = false;
        looped = false;
    }

    @Override
    double tickLength() {
        int t = Math.max(1, tempo);
        double bpm;
        if ((flags & FLAG_8CHANNEL) != 0) {
            bpm = EIGHT_CHANNEL_BPM[Math.min(10, t) - 1];
        } else if ((flags2 & FLAG2_BPM) != 0) {
            bpm = t * ((flags2 & 0x1F) + 1) / 4.0;
        } else if (t <= 10) {
            return ST_TIMER[t - 1] / CIA_PAL;  // vitesse SoundTracker
        } else {
            return 470000.0 / t / CIA_PAL;     // minuterie CIA PAL du lecteur d'origine
        }
        return 2.5 / Math.max(1, bpm);
    }

    @Override
    void step() {
        if (counter == 0 && !repeating) {
            if (looped) { // compté quand la ligne déjà jouée est relue, comme ProTracker
                loopCount++;
                looped = false;
            }
            readRow();
        }
        for (int c = 0; c < 4; c++) {
            effects(c);
        }
        if (++counter >= speed) {
            counter = 0;
            advance();
        }
    }

    private void advance() {
        repeating = repeatRow > 0;
        if (repeating) { // 1E : la ligne dure encore, sans rejouer ses notes
            repeatRow--;
            return;
        }
        if (loopTo >= 0) {
            row = loopTo;
            loopTo = -1;
            return;
        }
        if (jumpPos >= 0 || breakRow >= 0) {
            int next = jumpPos >= 0 ? jumpPos : pos + 1;
            if (jumpPos >= 0 && jumpPos <= pos) {
                looped = true;
            }
            if (next >= order.length) {
                next = 0;
                looped = true;
            }
            int lines = blockLines[order[next]];
            row = breakRow >= 0 && breakRow < lines ? breakRow : 0;
            pos = next;
            jumpPos = -1;
            breakRow = -1;
            return;
        }
        if (++row >= blockLines[order[pos]]) {
            row = 0;
            if (++pos >= order.length) {
                pos = 0;
                looped = true;
            }
        }
    }

    // ------------------------------------------------------------------ lignes

    private void readRow() {
        int b = order[pos];
        int tracks = Math.min(4, blockTracks[b]);
        int base = blockOff[b] + blockHeader + row * blockTracks[b] * cellSize;
        for (int c = 0; c < 4; c++) {
            Chan n = ch[c];
            int note = 0, ins = 0, cmd = 0, arg = 0;
            if (c < tracks) {
                int o = base + c * cellSize;
                if (o + cellSize <= d.length) {
                    if (cellSize == 3) {
                        int b0 = u8(o), b1 = u8(o + 1);
                        note = b0 & 0x3F;
                        ins = ((b0 & 0x80) >> 2) | ((b0 & 0x40) >> 2) | (b1 >> 4);
                        cmd = b1 & 0x0F;
                        arg = u8(o + 2);
                    } else {
                        note = u8(o) >= 0x80 ? 0 : u8(o);
                        ins = u8(o + 1) & 0x3F;
                        cmd = u8(o + 2) & 0x1F;
                        arg = u8(o + 3);
                    }
                }
            }
            n.cmd = cmd;
            n.arg = arg;
            rowCell(c, n, note, ins);
        }
    }

    private void rowCell(int c, Chan n, int note, int ins) {
        int cmd = n.cmd, arg = n.arg;
        if (ins > 0) {
            n.ins = ins;
            Instr in = instr[ins];
            if (in != null) {
                n.volume = defaultVolume[ins];
                n.finetune = in.finetune;
            }
            if (note == 0 && n.hold >= 0) {
                n.hold += speed; // instrument seul : le son tenu continue une ligne de plus
            }
        }
        if (note > 0) {
            int idx = noteIndex(n, note);
            if (cmd == 0x03 || cmd == 0x05) {
                n.wanted = ProTracker.ptPeriod(n.finetune, idx);
                n.note = idx;
                if (n.hold >= 0) {
                    n.hold += speed;
                }
            } else if (cmd == 0x1F && (arg >> 4) > 0) {
                n.pendingNote = note;
                n.pendingIns = n.ins;
                n.pendingOffset = 0;
            } else if (cmd == 0x0F && arg == 0xF2) {
                n.pendingNote = note;
                n.pendingIns = n.ins;
                n.pendingOffset = 0;
            } else if (cmd == 0x0F && arg == 0xFD) {
                n.note = idx;
                n.period = ProTracker.ptPeriod(n.finetune, idx);
                period(c, n.period);
            } else {
                play(c, n, note, cmd == 0x19 ? arg << 8 : 0);
            }
        }
        switch (cmd) {
            case 0x03 -> {
                if (arg != 0) {
                    n.portaSpeed = arg;
                }
            }
            case 0x04, 0x14 -> {
                if ((arg & 0xF0) != 0) {
                    n.vibCmd = (n.vibCmd & 0x0F) | (arg & 0xF0);
                }
                if ((arg & 0x0F) != 0) {
                    n.vibCmd = (n.vibCmd & 0xF0) | (arg & 0x0F);
                }
            }
            case 0x07 -> {
                if ((arg & 0xF0) != 0) {
                    n.tremCmd = (n.tremCmd & 0x0F) | (arg & 0xF0);
                }
                if ((arg & 0x0F) != 0) {
                    n.tremCmd = (n.tremCmd & 0xF0) | (arg & 0x0F);
                }
            }
            case 0x08 -> {
                if (n.ins > 0 && instr[n.ins] != null) {
                    n.hold = (arg >> 4) == 0 ? -1 : arg >> 4;
                    n.decay = arg & 0x0F;
                }
            }
            case 0x09 -> {
                if (arg >= 1 && arg <= 0x20) {
                    speed = arg;
                }
            }
            case 0x0B -> jumpPos = Math.min(arg, order.length);
            case 0x0C -> {
                if (arg >= 0x80) { // volume par défaut de l'instrument, et de la note
                    if (n.ins > 0) {
                        defaultVolume[n.ins] = arg & 0x7F;
                    }
                    n.volume = Math.min(64, arg & 0x7F);
                } else if ((flags & FLAG_VOLHEX) != 0) {
                    n.volume = Math.min(64, arg);
                } else {
                    n.volume = Math.min(64, (arg >> 4) * 10 + (arg & 0x0F));
                }
            }
            case 0x0F -> tempoOrFunction(c, n, arg);
            case 0x11 -> slide(n, -arg);
            case 0x12 -> slide(n, arg);
            case 0x15 -> n.finetune = ((arg & 0x0F) ^ 8) - 8;
            case 0x16 -> {
                if (arg == 0) {
                    n.loopRow = row;
                } else if (n.loopCount == 0) {
                    n.loopCount = arg;
                    loopTo = n.loopRow;
                } else if (--n.loopCount > 0) {
                    loopTo = n.loopRow;
                }
            }
            case 0x18 -> {
                if (arg == 0) {
                    n.volume = 0;
                }
            }
            case 0x1A -> n.volume = Math.min(64, n.volume + arg);
            case 0x1B -> n.volume = Math.max(0, n.volume - arg);
            case 0x1D -> breakRow = arg;
            case 0x1E -> {
                if (!repeating) {
                    repeatRow = arg;
                }
            }
            default -> {
            }
        }
    }

    private void tempoOrFunction(int c, Chan n, int arg) {
        switch (arg) {
            case 0x00 -> breakRow = 0;
            case 0xF8 -> filter(false);
            case 0xF9 -> filter(true);
            case 0xFE -> end();
            case 0xFF -> {
                silence(c);
                n.note = -1;
            }
            default -> {
                if (arg <= 0xF0) {
                    tempo = arg;
                }
            }
        }
    }

    // ------------------------------------------------------------------ pas

    private void effects(int c) {
        Chan n = ch[c];
        int cmd = n.cmd, arg = n.arg, t = counter;
        boolean slides = t > 0 || (flags & FLAG_STSLIDE) == 0;
        int vol = -1, per = -1; // volume et période de sortie du pas, sinon ceux de la note
        if (n.hold >= 0 && --n.hold < 0) { // fin du maintien : extinction, ou coupure sans elle
            n.decaying = n.decay;
            if (n.decay == 0) {
                silence(c);
            }
        }
        if (n.decaying != 0) {
            n.volume = Math.max(0, n.volume - n.decaying);
            if (n.volume == 0) {
                n.decaying = 0;
            }
        }
        switch (cmd) {
            case 0x00 -> {
                if (arg != 0 && n.note >= 0) {
                    int add = switch (t % 3) { // ordre du lecteur MED : bas, haut, note
                        case 0 -> arg & 0x0F;
                        case 1 -> arg >> 4;
                        default -> 0;
                    };
                    per = ProTracker.ptPeriod(n.finetune, fold(n.note + add));
                }
            }
            case 0x01 -> {
                if (slides) {
                    slide(n, -arg);
                }
            }
            case 0x02 -> {
                if (slides) {
                    slide(n, arg);
                }
            }
            case 0x03 -> {
                if (slides) {
                    porta(n);
                }
            }
            case 0x04 -> per = vibrato(n, 6);
            case 0x14 -> per = vibrato(n, 7);
            case 0x05 -> {
                if (slides) {
                    porta(n);
                    volumeSlide(n, arg);
                }
            }
            case 0x06 -> {
                if (slides) {
                    volumeSlide(n, arg);
                    per = vibrato(n, 6);
                }
            }
            case 0x07 -> vol = tremolo(n);
            case 0x0A, 0x0D -> {
                if (slides) {
                    volumeSlide(n, arg);
                }
            }
            case 0x0F -> {
                if (arg == 0xF1 && t == 3 || arg == 0xF3 && (t & 6) != 0) {
                    retrigger(c, n);
                } else if (arg == 0xF2 && t == 3 && n.pendingNote > 0) {
                    playPending(c, n);
                }
            }
            case 0x13 -> {
                if (t < 3) {
                    per = Math.max(Paula.MIN_PERIOD, n.period - arg);
                }
            }
            case 0x18 -> {
                if (t == arg) {
                    n.volume = 0;
                }
            }
            case 0x1F -> {
                int delay = arg >> 4, again = arg & 0x0F;
                if (delay > 0 && t == delay && n.pendingNote > 0) {
                    playPending(c, n);
                } else if (again > 0 && t > 0 && t >= delay && t % again == 0) {
                    retrigger(c, n);
                }
            }
            default -> {
            }
        }
        volume(c, out(c, vol >= 0 ? vol : n.volume));
        if (n.note >= 0 && n.period > 0) { // le lecteur réécrit la période à chaque pas
            period(c, per > 0 ? per : n.period);
        }
    }

    /** Au-delà de si-3, la table du lecteur répète sa dernière octave. */
    private static int fold(int i) {
        return i > 35 ? 24 + (i - 24) % 12 : i;
    }

    private void playPending(int c, Chan n) {
        int note = n.pendingNote;
        n.pendingNote = 0;
        n.ins = n.pendingIns;
        play(c, n, note, n.pendingOffset);
    }

    private void retrigger(int c, Chan n) {
        Instr in = n.ins > 0 ? instr[n.ins] : null;
        if (in == null || n.note < 0) {
            return;
        }
        trigger(c, d, in.start, in.length);
        loop(c, d, in.loopLength > 2 ? in.loopStart : 0, in.loopLength > 2 ? in.loopLength : 0);
        startHold(n, in);
    }

    private static void startHold(Chan n, Instr in) {
        n.hold = in.hold == 0 ? -1 : in.hold;
        n.decay = in.decay;
        n.decaying = 0;
    }

    /** Note du module (1 : do-1) vers 0 à 35, ramenée dans les trois octaves de la puce. */
    private int noteIndex(Chan n, int note) {
        Instr in = n.ins > 0 ? instr[n.ins] : null;
        int i = note - 1 + playTranspose + (in == null ? 0 : in.transpose);
        while (i < 0) {
            i += 12;
        }
        if (i > 62) {
            i -= 12;
        }
        return fold(i);
    }

    private void play(int c, Chan n, int note, int offset) {
        Instr in = n.ins > 0 ? instr[n.ins] : null;
        if (in == null) {
            silence(c);
            n.note = -1;
            return;
        }
        int idx = noteIndex(n, note);
        n.note = idx;
        n.period = ProTracker.ptPeriod(n.finetune, idx);
        n.vibPos = 0;
        n.tremPos = 0;
        int start = Math.min(offset, in.length);
        trigger(c, d, in.start + start, in.length - start);
        loop(c, d, in.loopLength > 2 ? in.loopStart : 0, in.loopLength > 2 ? in.loopLength : 0);
        period(c, n.period);
        startHold(n, in);
    }

    private static void slide(Chan n, int by) {
        if (n.period == 0) {
            return;
        }
        n.period = Math.max(Paula.MIN_PERIOD, Math.min(3424, n.period + by));
    }

    private static void porta(Chan n) {
        if (n.wanted == 0 || n.period == 0) {
            return;
        }
        if (n.period < n.wanted) {
            n.period = Math.min(n.wanted, n.period + n.portaSpeed);
        } else if (n.period > n.wanted) {
            n.period = Math.max(n.wanted, n.period - n.portaSpeed);
        }
    }

    /** Période du pas sous vibrato ; {@code shift} 6 : 04 (deux fois plus profond), 7 : 14 (PT). */
    private static int vibrato(Chan n, int shift) {
        int pos = n.vibPos;
        int delta = ProTracker.VIBRATO_TABLE[pos & 31] * (n.vibCmd & 0x0F) >> shift;
        n.vibPos = (pos + (n.vibCmd >> 4)) & 63;
        return Math.max(Paula.MIN_PERIOD, (pos & 32) == 0 ? n.period + delta : n.period - delta);
    }

    /** Volume du pas sous trémolo : la sinusoïde du lecteur MED (±127) × profondeur / 128. */
    private static int tremolo(Chan n) {
        int pos = n.tremPos;
        int delta = ProTracker.VIBRATO_TABLE[pos & 31] * (n.tremCmd & 0x0F) >> 8;
        int v = (pos & 32) == 0 ? n.volume + delta : n.volume - delta;
        n.tremPos = (pos + (n.tremCmd >> 4)) & 63;
        return Math.max(0, Math.min(64, v));
    }

    private static void volumeSlide(Chan n, int arg) {
        int up = arg >> 4, down = arg & 0x0F;
        n.volume = up != 0 ? Math.min(64, n.volume + up) : Math.max(0, n.volume - down);
    }

    /** Volume de la voie : note × piste × morceau. */
    private int out(int c, int v) {
        return (v * trackVolume[c] * masterVolume + 2048) >> 12;
    }
}
