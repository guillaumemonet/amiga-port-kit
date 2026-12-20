package fr.eloane.kit.audio;

import java.io.IOException;

/**
 * Lecteur de modules ProTracker 2.x (4 voies), qui joue sur une {@link Paula} du kit.
 *
 * <p>La routine suit le lecteur PT2.3 d'origine (intMusic / playVoice / checkEffects /
 * checkMoreEffects), défauts connus compris : décalage d'échantillon cumulé (9xx), trémolo en dent
 * de scie qui lit la position du vibrato, glissés fins rejoués pendant un retard de motif,
 * changement d'instrument en fin de boucle, recherche de période de l'arpège. Tempo CIA (Fxx de 32
 * à 255) et vitesse (Fxx sous 32) ; F00 n'arrête pas le morceau, qui boucle. E0x allume ou éteint
 * le filtre « LED » de la puce. {@link #vblank} : lecteur sans tempo CIA (PT 1.x « VBlank »), où
 * tout Fxx est une vitesse et le pas reste de 1/50 s.
 *
 * <p>Les voies sont partagées avec les bruitages du jeu, comme sur l'Amiga : {@link #effect} prête
 * une voie le temps d'un son, la musique la reprend ensuite à sa note suivante.
 *
 * <p>Fils : les méthodes viennent du fil du jeu ; le lecteur avance sur le fil audio, pendant le rendu
 * de la puce, à l'échantillon près.
 */
public final class ProTracker implements Paula.Ticker {

    private static final int[] VIBRATO_TABLE = {
        0, 24, 49, 74, 97, 120, 141, 161, 180, 197, 212, 224, 235, 244, 250, 253,
        255, 253, 250, 244, 235, 224, 212, 197, 180, 161, 141, 120, 97, 74, 49, 24
    };

    /** PT period table: 16 finetunes x 37 (36 periods + 0), plus padding for arpeggio overflow. */
    private static final int[] PERIODS;

    static {
        int[][] t = {
            {856, 808, 762, 720, 678, 640, 604, 570, 538, 508, 480, 453, 428, 404, 381, 360, 339, 320, 302, 285, 269, 254, 240, 226, 214, 202, 190, 180, 170, 160, 151, 143, 135, 127, 120, 113},
            {850, 802, 757, 715, 674, 637, 601, 567, 535, 505, 477, 450, 425, 401, 379, 357, 337, 318, 300, 284, 268, 253, 239, 225, 213, 201, 189, 179, 169, 159, 150, 142, 134, 126, 119, 113},
            {844, 796, 752, 709, 670, 632, 597, 563, 532, 502, 474, 447, 422, 398, 376, 355, 335, 316, 298, 282, 266, 251, 237, 224, 211, 199, 188, 177, 167, 158, 149, 141, 133, 125, 118, 112},
            {838, 791, 746, 704, 665, 628, 592, 559, 528, 498, 470, 444, 419, 395, 373, 352, 332, 314, 296, 280, 264, 249, 235, 222, 209, 198, 187, 176, 166, 157, 148, 140, 132, 125, 118, 111},
            {832, 785, 741, 699, 660, 623, 588, 555, 524, 495, 467, 441, 416, 392, 370, 350, 330, 312, 294, 278, 262, 247, 233, 220, 208, 196, 185, 175, 165, 156, 147, 139, 131, 124, 117, 110},
            {826, 779, 736, 694, 655, 619, 584, 551, 520, 491, 463, 437, 413, 390, 368, 347, 328, 309, 292, 276, 260, 245, 232, 219, 206, 195, 184, 174, 164, 155, 146, 138, 130, 123, 116, 109},
            {820, 774, 730, 689, 651, 614, 580, 547, 516, 487, 460, 434, 410, 387, 365, 345, 325, 307, 290, 274, 258, 244, 230, 217, 205, 193, 183, 172, 163, 154, 145, 137, 129, 122, 115, 109},
            {814, 768, 725, 684, 646, 610, 575, 543, 513, 484, 457, 431, 407, 384, 363, 342, 323, 305, 288, 272, 256, 242, 228, 216, 204, 192, 181, 171, 161, 152, 144, 136, 128, 121, 114, 108},
            {907, 856, 808, 762, 720, 678, 640, 604, 570, 538, 508, 480, 453, 428, 404, 381, 360, 339, 320, 302, 285, 269, 254, 240, 226, 214, 202, 190, 180, 170, 160, 151, 143, 135, 127, 120},
            {900, 850, 802, 757, 715, 675, 636, 601, 567, 535, 505, 477, 450, 425, 401, 379, 357, 337, 318, 300, 284, 268, 253, 238, 225, 212, 200, 189, 179, 169, 159, 150, 142, 134, 126, 119},
            {894, 844, 796, 752, 709, 670, 632, 597, 563, 532, 502, 474, 447, 422, 398, 376, 355, 335, 316, 298, 282, 266, 251, 237, 223, 211, 199, 188, 177, 167, 158, 149, 141, 133, 125, 118},
            {887, 838, 791, 746, 704, 665, 628, 592, 559, 528, 498, 470, 444, 419, 395, 373, 352, 332, 314, 296, 280, 264, 249, 235, 222, 209, 198, 187, 176, 166, 157, 148, 140, 132, 125, 118},
            {881, 832, 785, 741, 699, 660, 623, 588, 555, 524, 494, 467, 441, 416, 392, 370, 350, 330, 312, 294, 278, 262, 247, 233, 220, 208, 196, 185, 175, 165, 156, 147, 139, 131, 123, 117},
            {875, 826, 779, 736, 694, 655, 619, 584, 551, 520, 491, 463, 437, 413, 390, 368, 347, 328, 309, 292, 276, 260, 245, 232, 219, 206, 195, 184, 174, 164, 155, 146, 138, 130, 123, 116},
            {868, 820, 774, 730, 689, 651, 614, 580, 547, 516, 487, 460, 434, 410, 387, 365, 345, 325, 307, 290, 274, 258, 244, 230, 217, 205, 193, 183, 172, 163, 154, 145, 137, 129, 122, 115},
            {862, 814, 768, 725, 684, 646, 610, 575, 543, 513, 484, 457, 431, 407, 384, 363, 342, 323, 305, 288, 272, 256, 242, 228, 216, 203, 192, 181, 171, 161, 152, 144, 136, 128, 121, 114}
        };
        PERIODS = new int[16 * 37 + 16];
        for (int f = 0; f < 16; f++) {
            if (t[f].length != 36) {
                throw new AssertionError("period table row " + f);
            }
            System.arraycopy(t[f], 0, PERIODS, f * 37, 36);
        }
    }

    // ------------------------------------------------------------------ état

    private final Module mod;
    private final byte[] smp;
    private final Paula paula;
    private final Chan[] ch = new Chan[4];
    /** voies prêtées au jeu : la musique n'y écrit plus */
    private final boolean[] lent = new boolean[4];
    /** voies prêtées jusqu'à la fin du son du jeu */
    private final boolean[] lentUntilSilent = new boolean[4];

    // position dans le morceau (noms de PT)
    private int speed, bpm, counter;
    private int songPos, row;
    private int pBreakPos;
    private boolean pBreakFlag, posJumpAssert;
    private int pattDelTime, pattDelTime2;

    // détection de boucle du morceau
    private final boolean[] visited = new boolean[128 * 64];
    private int loopCount;

    private boolean started;
    private boolean ledFilter = true;
    private boolean vblank;
    private float volume = 1f;
    private double fadeTotal, fadeLeft; // en secondes ; fadeTotal 0 : pas de fondu

    public ProTracker(Module module, Paula paula) {
        this.mod = module;
        this.smp = module.sampleData();
        this.paula = paula;
        reset();
    }

    /** Un module lu depuis ses octets, joué sur cette puce. */
    public static ProTracker of(byte[] modData, Paula paula) throws IOException {
        return new ProTracker(Module.read(modData), paula);
    }

    public Module module() {
        return mod;
    }

    /** E0x du module : allume ou éteint le filtre de la puce (vrai par défaut). */
    public ProTracker ledFilter(boolean follow) {
        synchronized (paula) {
            ledFilter = follow;
            return this;
        }
    }

    /**
     * Lecteur « VBlank » (PT 1.x appelé à chaque image, sans tempo CIA) : tout Fxx non nul est une
     * vitesse, le tempo reste à 125 (un pas tous les 1/50 s). Faux par défaut.
     */
    public ProTracker vblank(boolean on) {
        synchronized (paula) {
            vblank = on;
            if (on) {
                bpm = 125;
            }
            return this;
        }
    }

    /** Joue le morceau depuis le début (le reprend s'il jouait déjà). */
    public void start() {
        synchronized (paula) {
            paula.remove(this);
            reset();
            fadeTotal = 0;
            started = true;
            for (int c = 0; c < 4; c++) {
                if (!lent[c]) {
                    paula.channel(c).stop();
                    paula.channel(c).gain(volume);
                }
            }
            paula.add(this);
        }
    }

    /** Arrête la musique et coupe ses voies (pas celles prêtées au jeu). */
    public void stop() {
        synchronized (paula) {
            paula.remove(this);
            halt();
        }
    }

    private void halt() {
        started = false;
        fadeTotal = 0;
        for (int c = 0; c < 4; c++) {
            if (!lent[c]) {
                paula.channel(c).stop();
            }
            lent[c] = false;
            lentUntilSilent[c] = false;
        }
    }

    /** La musique joue (et n'a pas fini son fondu). */
    public boolean playing() {
        synchronized (paula) {
            return started;
        }
    }

    /** Volume de la musique, 0 à 1 (lissé). */
    public void volume(float v) {
        synchronized (paula) {
            volume = Float.isNaN(v) ? 0f : Math.max(0f, Math.min(1f, v));
        }
    }

    /** Fondu jusqu'au silence en {@code millis} ms, puis arrêt. */
    public void fadeOut(int millis) {
        synchronized (paula) {
            if (!started) {
                return;
            }
            if (millis <= 0) {
                stop();
                return;
            }
            fadeTotal = millis / 1000.0;
            fadeLeft = fadeTotal;
        }
    }

    /** Nombre de fois où le morceau est revenu sur une ligne déjà jouée (fin d'un passage). */
    public int loops() {
        synchronized (paula) {
            return loopCount;
        }
    }

    /** Prête la voie au jeu : la musique n'y écrit plus jusqu'à {@link #giveBack}. */
    public void lend(int c) {
        synchronized (paula) {
            lent[c] = true;
            lentUntilSilent[c] = false;
        }
    }

    /** Rend la voie à la musique, qui y reprend à sa note suivante. */
    public void giveBack(int c) {
        synchronized (paula) {
            if (lent[c]) {
                lent[c] = false;
                lentUntilSilent[c] = false;
                paula.channel(c).gain(gain());
            }
        }
    }

    /** La voie est prêtée au jeu. */
    public boolean lent(int c) {
        synchronized (paula) {
            return lent[c];
        }
    }

    /**
     * Un bruitage du jeu sur la voie {@code c}, une fois : la voie est prêtée par la musique le temps
     * du son, puis rendue d'elle-même. Sans musique en cours, le son est joué tout de même.
     */
    public void effect(int c, byte[] data, int offset, int length, int period, int volume) {
        synchronized (paula) {
            if (started) {
                lent[c] = true;
                lentUntilSilent[c] = true;
            }
            paula.channel(c).gain(1f).play(data, offset, length, period, volume);
        }
    }

    // ------------------------------------------------------------------ pas (fil audio)

    @Override
    public double tick() {
        for (int c = 0; c < 4; c++) {
            if (lentUntilSilent[c] && !paula.channel(c).playing()) {
                lent[c] = false;
                lentUntilSilent[c] = false;
            }
        }
        double length = 2.5 / bpm;
        step();
        if (fadeTotal > 0) {
            fadeLeft -= length;
            if (fadeLeft <= 0) {
                halt();
                return 0;
            }
        }
        float g = gain();
        for (int c = 0; c < 4; c++) {
            if (!lent[c]) {
                paula.channel(c).gain(g);
            }
        }
        return 2.5 / bpm;
    }

    private float gain() {
        return fadeTotal > 0 ? (float) (volume * Math.max(0, fadeLeft) / fadeTotal) : volume;
    }

    private void period(int c, int p) {
        if (!lent[c]) {
            paula.channel(c).period(p);
        }
    }

    private void volume(int c, int v) {
        if (!lent[c]) {
            paula.channel(c).volume(v);
        }
    }

    private void trigger(int c, int start, int lengthWords) {
        if (!lent[c]) {
            paula.channel(c).trigger(smp, start, lengthWords * 2);
        }
    }

    private void loop(int c, int start, int lengthWords) {
        if (!lent[c]) {
            paula.channel(c).loop(smp, start, lengthWords * 2);
        }
    }

    // ------------------------------------------------------------------ lecteur (sémantique PT2.3)

    private static final class Chan {
        int prevRaw;        // previous row cell (PT 'tst.l (a6)')
        int note;           // period from pattern (12 bit)
        int cmd;            // effect<<8 | param (12 bit)
        int start, length;  // sample start (abs byte offset) and length (words)
        int loopStart, repLen;
        int period, finetune, volume;
        int wantedPeriod, tonePortDirec, tonePortSpeed;
        int vibratoCmd, vibratoPos; // vibratoPos as signed byte
        int tremoloCmd, tremoloPos;
        int waveControl, glissFunk;
        int sampleOffset;
        int pattPos, loopCount;
    }

    private void reset() {
        for (int i = 0; i < 4; i++) {
            ch[i] = new Chan();
        }
        speed = 6;
        bpm = 125;
        counter = speed; // first tick reads row 0
        songPos = 0;
        row = 0;
        pBreakPos = 0;
        pBreakFlag = false;
        posJumpAssert = false;
        pattDelTime = 0;
        pattDelTime2 = 0;
        java.util.Arrays.fill(visited, false);
        loopCount = 0;
    }

    private void step() {
        counter++;
        if (counter >= speed) {
            counter = 0;
            if (pattDelTime2 == 0) {
                getNewNote();
            } else {
                for (int c = 0; c < 4; c++) {
                    checkEffects(c);
                }
            }
            row++;
            if (pattDelTime != 0) {
                pattDelTime2 = pattDelTime;
                pattDelTime = 0;
            }
            if (pattDelTime2 != 0) {
                pattDelTime2--;
                if (pattDelTime2 != 0) {
                    row--;
                }
            }
            if (pBreakFlag) {
                pBreakFlag = false;
                row = pBreakPos;
                pBreakPos = 0;
            }
            if (row >= 64 || posJumpAssert) {
                nextPosition();
            }
        } else {
            for (int c = 0; c < 4; c++) {
                checkEffects(c);
            }
            if (posJumpAssert) {
                nextPosition();
            }
        }
    }

    private void nextPosition() {
        row = pBreakPos;
        pBreakPos = 0;
        posJumpAssert = false;
        songPos = (songPos + 1) & 0x7F;
        if (songPos >= mod.songLength) {
            songPos = 0;
        }
    }

    private void getNewNote() {
        int key = songPos * 64 + row;
        if (visited[key]) {
            loopCount++;
            java.util.Arrays.fill(visited, false);
        }
        visited[key] = true;
        int pat = mod.order[songPos];
        for (int c = 0; c < 4; c++) {
            playVoice(c, mod.cell(pat, row, c));
        }
        // SetDMA: latch loop registers for all channels
        for (int c = 0; c < 4; c++) {
            loop(c, ch[c].loopStart, ch[c].repLen);
        }
    }

    private void playVoice(int c, int raw) {
        Chan n = ch[c];
        if (n.prevRaw == 0) {
            period(c, n.period);
        }
        n.prevRaw = raw;
        n.note = (raw >>> 16) & 0x0FFF;
        n.cmd = raw & 0x0FFF;
        int sNum = ((raw >>> 24) & 0xF0) | ((raw >>> 12) & 0x0F);
        if (sNum >= 1 && sNum <= 31) {
            Module.Sample s = mod.samples[sNum];
            n.start = s.offset;
            n.finetune = s.finetune;
            n.volume = s.volume;
            n.repLen = s.repeatLength;
            if (s.repeatStart > 0) {
                n.loopStart = n.start + s.repeatStart * 2;
                n.length = s.repeatStart + s.repeatLength;
            } else {
                n.loopStart = n.start;
                n.length = s.length;
            }
            volume(c, n.volume);
        }
        if (n.note > 0) {
            int ec = n.cmd & 0xFF0;
            int e = n.cmd >> 8;
            if (ec == 0xE50) {
                n.finetune = n.cmd & 0x0F;
                setPeriod(c);
            } else if (e == 3 || e == 5) {
                setTonePorta(n);
                checkMoreEffects(c);
            } else if (e == 9) {
                checkMoreEffects(c);
                setPeriod(c);
            } else {
                setPeriod(c);
            }
        } else {
            checkMoreEffects(c);
        }
    }

    private void setPeriod(int c) {
        Chan n = ch[c];
        int i;
        for (i = 0; i < 37; i++) {
            if (n.note >= PERIODS[i]) {
                break;
            }
        }
        n.period = PERIODS[n.finetune * 37 + i];
        if ((n.cmd & 0xFF0) != 0xED0) {
            if ((n.waveControl & 0x04) == 0) {
                n.vibratoPos = 0;
            }
            if ((n.waveControl & 0x40) == 0) {
                n.tremoloPos = 0;
            }
            trigger(c, n.start, n.length);
            period(c, n.period);
        }
        checkMoreEffects(c);
    }

    private void checkMoreEffects(int c) {
        Chan n = ch[c];
        switch (n.cmd >> 8) {
            case 0x9 -> sampleOffset(n);
            case 0xB -> positionJump(n);
            case 0xD -> patternBreak(n);
            case 0xE -> eCommands(c);
            case 0xF -> setSpeed(n);
            case 0xC -> volumeChange(c);
            default -> period(c, n.period);
        }
    }

    private void checkEffects(int c) {
        Chan n = ch[c];
        int e = n.cmd >> 8;
        if ((n.cmd & 0xFFF) != 0) {
            switch (e) {
                case 0x0 -> arpeggio(c);
                case 0x1 -> portaUp(c, 0xFF);
                case 0x2 -> portaDown(c, 0xFF);
                case 0x3 -> tonePortamento(c, true);
                case 0x4 -> vibrato(c, true);
                case 0x5 -> {
                    tonePortamento(c, false);
                    volumeSlide(n);
                }
                case 0x6 -> {
                    vibrato(c, false);
                    volumeSlide(n);
                }
                case 0xE -> eCommands(c);
                case 0x7 -> {
                    period(c, n.period);
                    tremolo(c);
                }
                case 0xA -> {
                    period(c, n.period);
                    volumeSlide(n);
                }
                default -> period(c, n.period);
            }
        }
        if (e != 0x7) {
            volume(c, n.volume);
        }
    }

    // ---- effects

    private void arpeggio(int c) {
        Chan n = ch[c];
        int dat = counter % 3;
        int arpNote;
        if (dat == 0) {
            period(c, n.period);
            return;
        } else if (dat == 1) {
            arpNote = (n.cmd >> 4) & 0x0F;
        } else {
            arpNote = n.cmd & 0x0F;
        }
        int base = n.finetune * 37;
        for (int i = 0; i < 37; i++) {
            if (n.period >= PERIODS[base + i]) {
                period(c, PERIODS[Math.min(PERIODS.length - 1, base + i + arpNote)]);
                return;
            }
        }
    }

    private void portaUp(int c, int mask) {
        Chan n = ch[c];
        n.period -= (n.cmd & 0xFF) & mask;
        if (n.period < 113) {
            n.period = 113;
        }
        period(c, n.period);
    }

    private void portaDown(int c, int mask) {
        Chan n = ch[c];
        n.period += (n.cmd & 0xFF) & mask;
        if (n.period > 856) {
            n.period = 856;
        }
        period(c, n.period);
    }

    private void setTonePorta(Chan n) {
        int base = n.finetune * 37;
        int i = 0;
        while (true) {
            if (n.note >= PERIODS[base + i]) {
                break;
            }
            if (++i >= 37) {
                i = 35;
                break;
            }
        }
        if ((n.finetune & 8) != 0 && i > 0) {
            i--;
        }
        n.wantedPeriod = PERIODS[base + i];
        n.tonePortDirec = 0;
        if (n.period == n.wantedPeriod) {
            n.wantedPeriod = 0;
        } else if (n.period > n.wantedPeriod) {
            n.tonePortDirec = 1;
        }
    }

    private void tonePortamento(int c, boolean useParam) {
        Chan n = ch[c];
        if (useParam && (n.cmd & 0xFF) != 0) {
            n.tonePortSpeed = n.cmd & 0xFF;
            n.cmd &= 0xF00;
        }
        if (n.wantedPeriod <= 0) {
            return;
        }
        if (n.tonePortDirec > 0) {
            n.period -= n.tonePortSpeed;
            if (n.period <= n.wantedPeriod) {
                n.period = n.wantedPeriod;
                n.wantedPeriod = 0;
            }
        } else {
            n.period += n.tonePortSpeed;
            if (n.period >= n.wantedPeriod) {
                n.period = n.wantedPeriod;
                n.wantedPeriod = 0;
            }
        }
        if ((n.glissFunk & 0x0F) == 0) {
            period(c, n.period);
        } else {
            int base = n.finetune * 37;
            int i;
            for (i = 0; i < 36; i++) {
                if (n.period >= PERIODS[base + i]) {
                    break;
                }
            }
            period(c, PERIODS[base + i]);
        }
    }

    private void vibrato(int c, boolean useParam) {
        Chan n = ch[c];
        int p = n.cmd & 0xFF;
        if (useParam && p != 0) {
            if ((p & 0x0F) != 0) {
                n.vibratoCmd = (n.vibratoCmd & 0xF0) | (p & 0x0F);
            }
            if ((p & 0xF0) != 0) {
                n.vibratoCmd = (p & 0xF0) | (n.vibratoCmd & 0x0F);
            }
        }
        int pos = (n.vibratoPos >> 2) & 0x1F;
        int data = switch (n.waveControl & 3) {
            case 0 -> VIBRATO_TABLE[pos];
            case 1 -> (byte) n.vibratoPos < 0 ? 255 - (pos << 3) : pos << 3;
            default -> 255;
        };
        data = (data * (n.vibratoCmd & 0x0F)) >> 7;
        int per = (byte) n.vibratoPos >= 0 ? n.period + data : n.period - data;
        period(c, per);
        n.vibratoPos = (n.vibratoPos + ((n.vibratoCmd >> 2) & 0x3C)) & 0xFF;
    }

    private void tremolo(int c) {
        Chan n = ch[c];
        int p = n.cmd & 0xFF;
        if (p != 0) {
            if ((p & 0x0F) != 0) {
                n.tremoloCmd = (n.tremoloCmd & 0xF0) | (p & 0x0F);
            }
            if ((p & 0xF0) != 0) {
                n.tremoloCmd = (p & 0xF0) | (n.tremoloCmd & 0x0F);
            }
        }
        int pos = (n.tremoloPos >> 2) & 0x1F;
        int data = switch ((n.waveControl >> 4) & 3) {
            case 0 -> VIBRATO_TABLE[pos];
            // PT bug: ramp-down tremolo tests the vibrato position
            case 1 -> (byte) n.vibratoPos < 0 ? 255 - (pos << 3) : pos << 3;
            default -> 255;
        };
        data = (data * (n.tremoloCmd & 0x0F)) >> 6;
        int vol;
        if ((byte) n.tremoloPos >= 0) {
            vol = Math.min(64, n.volume + data);
        } else {
            vol = Math.max(0, n.volume - data);
        }
        volume(c, vol);
        n.tremoloPos = (n.tremoloPos + ((n.tremoloCmd >> 2) & 0x3C)) & 0xFF;
    }

    private void volumeSlide(Chan n) {
        int p = n.cmd & 0xFF;
        if ((p & 0xF0) == 0) {
            n.volume = Math.max(0, n.volume - (p & 0x0F));
        } else {
            n.volume = Math.min(64, n.volume + (p >> 4));
        }
    }

    private void sampleOffset(Chan n) {
        if ((n.cmd & 0xFF) != 0) {
            n.sampleOffset = n.cmd & 0xFF;
        }
        int off = n.sampleOffset << 7; // words
        if (off < n.length) {
            n.length -= off;
            n.start += off << 1; // PT quirk: accumulates if repeated without a new sample number
        } else {
            n.length = 1;
        }
    }

    private void positionJump(Chan n) {
        songPos = ((n.cmd & 0xFF) - 1) & 0x7F;
        pBreakPos = 0;
        posJumpAssert = true;
    }

    private void patternBreak(Chan n) {
        int p = n.cmd & 0xFF;
        int r = (p >> 4) * 10 + (p & 0x0F);
        pBreakPos = r > 63 ? 0 : r;
        posJumpAssert = true;
    }

    private void volumeChange(int c) {
        Chan n = ch[c];
        n.volume = Math.min(64, n.cmd & 0xFF);
        volume(c, n.volume);
    }

    private void setSpeed(Chan n) {
        int p = n.cmd & 0xFF;
        if (p == 0) {
            return; // F00 would stop the song in PT; we keep looping
        }
        if (p < 32 || vblank) {
            counter = 0;
            speed = p;
        } else {
            bpm = p;
        }
    }

    private void eCommands(int c) {
        Chan n = ch[c];
        int p = n.cmd & 0x0F;
        switch ((n.cmd >> 4) & 0x0F) {
            case 0x0 -> {
                if (ledFilter) {
                    paula.filter((p & 1) == 0); // E00 : filtre allumé, E01 : éteint
                }
            }
            case 0x1 -> {
                if (counter == 0) {
                    portaUp(c, 0x0F);
                }
            }
            case 0x2 -> {
                if (counter == 0) {
                    portaDown(c, 0x0F);
                }
            }
            case 0x3 -> n.glissFunk = (n.glissFunk & 0xF0) | p;
            case 0x4 -> n.waveControl = (n.waveControl & 0xF0) | p;
            case 0x5 -> n.finetune = p;
            case 0x6 -> jumpLoop(n);
            case 0x7 -> n.waveControl = (n.waveControl & 0x0F) | (p << 4);
            case 0x8 -> {
                // E8x: Karplus-Strong / sync - ignored
            }
            case 0x9 -> {
                if (p == 0) {
                    break;
                }
                if (counter == 0 && n.note > 0) {
                    break;
                }
                if (counter % p == 0) {
                    doRetrig(c);
                }
            }
            case 0xA -> {
                if (counter == 0) {
                    n.volume = Math.min(64, n.volume + p);
                }
            }
            case 0xB -> {
                if (counter == 0) {
                    n.volume = Math.max(0, n.volume - p);
                }
            }
            case 0xC -> {
                if (counter == p) {
                    n.volume = 0;
                    volume(c, 0);
                }
            }
            case 0xD -> {
                if (counter == p && n.note > 0) {
                    doRetrig(c);
                }
            }
            case 0xE -> {
                if (counter == 0 && pattDelTime2 == 0) {
                    pattDelTime = p + 1;
                }
            }
            default -> {
                // EFx: invert loop / funk repeat - ignored
            }
        }
    }

    private void jumpLoop(Chan n) {
        if (counter != 0) {
            return;
        }
        int p = n.cmd & 0x0F;
        if (p == 0) {
            n.pattPos = row & 63;
        } else {
            if (n.loopCount == 0) {
                n.loopCount = p;
            } else if (--n.loopCount == 0) {
                return;
            }
            pBreakPos = n.pattPos;
            pBreakFlag = true;
        }
    }

    private void doRetrig(int c) {
        Chan n = ch[c];
        trigger(c, n.start, n.length);
        period(c, n.period);
        loop(c, n.loopStart, n.repLen);
    }
}
