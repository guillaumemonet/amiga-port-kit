package fr.eloane.kit.audio;

import java.io.IOException;

/**
 * Lecteur de morceaux RJP1 ({@link Rjp1Song}), écrit d'après une description du
 * format et du comportement du lecteur d'origine, établie en étudiant ce lecteur (désassemblage
 * compris), sans reprise de son code : un pas par image (50 Hz), séquences de motifs par voie,
 * enveloppes de volume en trois phases plus relâchement, vibrato et trémolo par table, glissando
 * 16.16, volumes de fondu par voie, et bruitages : un motif du morceau joué sur une voie par un
 * second jeu de registres, pendant que la musique de cette voie avance en silence.
 *
 * <p>Comme sur l'Amiga, une note démarre une image après son pas : la voie est coupée, puis
 * relancée à l'image suivante sur la première lecture de l'échantillon, et sa boucle n'est donnée
 * qu'à l'image d'après. Le lecteur d'origine éteint le filtre audio ({@link #ledFilter}).
 *
 * <pre>{@code
 * Rjp1 music = Rjp1.of(sng, ins, paula);
 * music.play(0, true);        // sous-morceau 0, avec le fondu d'entrée
 * music.sound(2, 17);         // motif 17 en bruitage sur la voie 2
 * }</pre>
 */
public final class Rjp1 extends Replayer {

    /** Les 36 périodes, indexées par note / 2 : trois octaves, chacune du si au do. */
    static final int[] PERIODS = {
        453, 480, 508, 538, 570, 604, 640, 678, 720, 762, 808, 856,
        226, 240, 254, 269, 285, 302, 320, 339, 360, 381, 404, 428,
        113, 120, 127, 135, 143, 151, 160, 170, 180, 190, 202, 214,
    };

    private static final int ATTACK = 0, DECAY = 1, RELEASE = 2, DONE = 3;

    /** Un jeu de registres d'une voie : la musique (A) ou un bruitage (B). */
    private static final class Voice {
        Rjp1Song.Instrument instrument;
        int instrumentNumber = -1;
        int channelVolume;
        int basePeriod, period;
        int vibratoIndex, tremoloIndex;
        int envPhase = DONE, envTarget, envDelta, envCounter, envLength, envVolume;
        int glideFrames, glideStep, glideSum;
        int sequence = -1;     // position dans les séquences (musique seulement)
        int pattern = -1;      // position dans les motifs, -1 : inactif
        int speed, frames, steps, duration;
        boolean dmaPending, loopPending;
        int firstStart, firstLength;
    }

    private final Rjp1Song song;
    private final Voice[] music = new Voice[4];
    private final Voice[] sounds = new Voice[4];
    private final int[] fade = new int[4];
    private int master;
    private int cadence = 1;
    private boolean halfFrame;
    private boolean musicOn = true, soundsOn = true;
    private boolean fadeIn, fadeOutFast, fadeOutSlow;
    private int frame;
    private int subsong;
    private boolean fullStart;

    public Rjp1(Rjp1Song song, Paula paula) {
        super(paula);
        this.song = song;
        for (int c = 0; c < 4; c++) {
            music[c] = new Voice();
            sounds[c] = new Voice();
        }
    }

    /** Lit la partition et ses échantillons ({@link Rjp1Song#read}). */
    public static Rjp1 of(byte[] sng, byte[] ins, Paula paula) throws IOException {
        return new Rjp1(Rjp1Song.read(sng, ins), paula);
    }

    /** Le morceau joué. */
    public Rjp1Song song() {
        return song;
    }

    /**
     * Joue le sous-morceau {@code n} depuis le début : tout est remis à zéro, puis les voies dont la
     * séquence est non nulle partent. {@code fadeIn} : volumes de fondu à 0 et fondu d'entrée (un cran
     * toutes les 4 images) ; sinon plein volume.
     */
    public void play(int n, boolean fadeIn) {
        synchronized (paula) {
            subsong = n & 0x3F;
            fullStart = !fadeIn;
        }
        start();
        filter(false);
    }

    /**
     * Lance le sous-morceau {@code n} sans rien remettre à zéro : seules les voies dont la séquence est
     * non nulle changent (les ambiances qui se succèdent).
     */
    public void subsong(int n) {
        synchronized (paula) {
            startSubsong(n & 0x3F);
        }
    }

    /** Joue le motif {@code pattern} en bruitage sur la voie {@code c} (sans effet si les bruitages sont coupés). */
    public void sound(int c, int pattern) {
        synchronized (paula) {
            if (!soundsOn || pattern <= 0 || pattern >= song.patterns.length) {
                return;
            }
            Voice v = sounds[c];
            v.pattern = song.patterns[pattern];
            v.speed = 6;
            v.frames = 1;
            v.steps = 1;
        }
    }

    /** Un bruitage est en cours sur la voie {@code c}. */
    public boolean sounding(int c) {
        synchronized (paula) {
            return sounds[c].pattern >= 0;
        }
    }

    /** La musique joue encore sur la voie {@code c} (sa séquence n'est pas finie). */
    public boolean active(int c) {
        synchronized (paula) {
            return music[c].pattern >= 0;
        }
    }

    /** Volume de fondu de la voie, 0 à 64 : le volume maître de sa musique et de ses bruitages. */
    public void fadeVolume(int c, int v) {
        synchronized (paula) {
            fade[c] = Math.max(0, Math.min(64, v));
        }
    }

    /** Volume de fondu de la voie. */
    public int fadeVolume(int c) {
        synchronized (paula) {
            return fade[c];
        }
    }

    /** Les quatre volumes de fondu à 64 et plus de fondu en cours. */
    public void fullVolume() {
        synchronized (paula) {
            java.util.Arrays.fill(fade, 64);
            fadeIn = fadeOutFast = fadeOutSlow = false;
        }
    }

    /** Fondu d'entrée : chaque volume de fondu monte d'un cran toutes les 4 images jusqu'à 64. */
    public void fadeIn() {
        synchronized (paula) {
            fadeIn = true;
            fadeOutFast = fadeOutSlow = false;
        }
    }

    /** Fondu de sortie : chaque volume de fondu descend d'un cran par image ({@code fast}) ou toutes les 64 images. */
    public void fadeOut(boolean fast) {
        synchronized (paula) {
            fadeIn = false;
            fadeOutFast = fast;
            fadeOutSlow = !fast;
        }
    }

    /** Autorise ou coupe la musique et les bruitages ; les deux sont permis au départ. */
    public void enable(boolean musicOn, boolean soundsOn) {
        synchronized (paula) {
            this.musicOn = musicOn;
            this.soundsOn = soundsOn;
        }
    }

    /** Pas du séquenceur par image : 1 (défaut), 2 ou 3, ou 0 pour une image sur deux. */
    public void cadence(int c) {
        synchronized (paula) {
            cadence = c & 3;
        }
    }

    // ------------------------------------------------------------------ Replayer

    @Override
    void reset() {
        for (int c = 0; c < 4; c++) {
            music[c] = new Voice();
            sounds[c] = new Voice();
        }
        master = 64;
        halfFrame = false;
        frame = 0;
        fadeIn = fadeOutFast = fadeOutSlow = false;
        startSubsong(subsong);
        if (fullStart) {
            java.util.Arrays.fill(fade, 64);
        } else {
            java.util.Arrays.fill(fade, 0);
            fadeIn = true;
        }
    }

    @Override
    double tickLength() {
        return 1 / 50.0;
    }

    @Override
    void step() {
        frame++;
        updateFades();
        int runs = cadence;
        if (cadence == 0) {
            halfFrame = !halfFrame;
            runs = halfFrame ? 1 : 0;
        }
        boolean anyMusic = false;
        for (int c = 0; c < 4; c++) {
            master = fade[c];
            Voice a = music[c];
            Voice b = sounds[c];
            if (b.pattern >= 0 && soundsOn) {
                hardware(c, b);
                for (int i = 0; i < runs; i++) {
                    sequencer(c, a, false);
                }
                if (runs > 0) {
                    sequencer(c, b, true);
                }
                volume(c, levelOf(b));
                period(c, periodOf(b));
            } else if (musicOn && a.pattern >= 0) {
                hardware(c, a);
                for (int i = 0; i < runs; i++) {
                    sequencer(c, a, true);
                }
                volume(c, levelOf(a));
                period(c, periodOf(a));
            }
            anyMusic |= a.pattern >= 0 || b.pattern >= 0;
        }
        if (!anyMusic) {
            // toutes les séquences sont finies : les voies gardent leur boucle, comme sur l'Amiga,
            // mais plus rien n'avance
            loopCount = Math.max(loopCount, 1);
        }
    }

    // ------------------------------------------------------------------ séquences

    private void startSubsong(int n) {
        if (n >= song.subsongs.length) {
            return;
        }
        for (int c = 0; c < 4; c++) {
            int s = song.subsongs[n][c];
            if (s == 0 || s >= song.sequences.length) {
                continue;
            }
            Voice v = music[c];
            v.sequence = song.sequences[s];
            v.pattern = nextPattern(c, v);
            v.speed = 6;
            v.frames = 1;
            v.steps = 1;
        }
    }

    /** Le motif suivant de la séquence de la voie, -1 à la fin de la séquence. */
    private int nextPattern(int c, Voice v) {
        byte[] seq = song.sequenceData;
        for (int guard = 0; guard < 256 && v.sequence >= 0 && v.sequence < seq.length; guard++) {
            int p = seq[v.sequence] & 0xFF;
            if (p != 0) {
                v.sequence++;
                return p < song.patterns.length ? song.patterns[p] : -1;
            }
            int at = v.sequence + 1;
            int b = at < seq.length ? seq[at] & 0xFF : 0;
            if (b == 0) {
                break;
            }
            if (b < 0x80) {
                v.sequence = at - b;
                if (c == lowestActive()) {
                    loopCount++;
                }
            } else {
                int s = at + 1 < seq.length ? seq[at + 1] & 0xFF : 0;
                if (s == 0 || s >= song.sequences.length) {
                    break;
                }
                v.sequence = song.sequences[s];
            }
        }
        v.sequence = -1;
        return -1;
    }

    private int lowestActive() {
        for (int c = 0; c < 4; c++) {
            if (music[c].pattern >= 0) {
                return c;
            }
        }
        return -1;
    }

    /** Un passage du séquenceur ; {@code play} : les notes partent (sinon le temps passe seulement). */
    private void sequencer(int c, Voice v, boolean play) {
        if (v.pattern < 0) {
            return;
        }
        if (--v.frames != 0) {
            return;
        }
        if (--v.steps != 0) {
            v.frames = v.speed;
            return;
        }
        byte[] d = song.patternData;
        boolean sound = v == sounds[c];
        while (true) {
            int op = v.pattern < d.length ? d[v.pattern++] & 0xFF : 0x80;
            if (op < 0x80) {
                if (play) {
                    startNote(c, v, PERIODS[Math.min(op >> 1, PERIODS.length - 1)]);
                }
                v.steps = steps(v);
                break;
            }
            switch (op) {
                case 0x80 -> {
                    if (sound) {
                        v.pattern = -1;
                        return;
                    }
                    v.pattern = nextPattern(c, v);
                    v.duration = 1;
                    if (v.pattern < 0) {
                        return;
                    }
                }
                case 0x81 -> {
                    release(v);
                    v.steps = steps(v);
                }
                case 0x82 -> v.speed = arg(d, v);
                case 0x83 -> v.duration = arg(d, v);
                case 0x84 -> instrument(v, arg(d, v));
                case 0x85 -> v.channelVolume = arg(d, v);
                case 0x86 -> {
                    v.glideFrames = arg(d, v);
                    int s = 0;
                    for (int i = 0; i < 4; i++) {
                        s = s << 8 | arg(d, v);
                    }
                    v.glideStep = s;
                    v.glideSum = 0;
                }
                case 0x87 -> v.steps = steps(v);
                default -> { // commande inconnue : fin du motif
                    v.pattern = sound ? -1 : nextPattern(c, v);
                    return;
                }
            }
            if (op == 0x81 || op == 0x87) {
                break;
            }
        }
        v.frames = v.speed;
    }

    private static int steps(Voice v) {
        return v.duration == 0 ? 256 : v.duration;
    }

    private static int arg(byte[] d, Voice v) {
        return v.pattern < d.length ? d[v.pattern++] & 0xFF : 0;
    }

    private void instrument(Voice v, int n) {
        if (n == 0 || n == v.instrumentNumber || n >= song.instruments.length) {
            return;
        }
        v.instrumentNumber = n;
        v.instrument = song.instruments[n];
        v.channelVolume = v.instrument.volume();
        v.vibratoIndex = 0;
        v.tremoloIndex = 0;
    }

    // ------------------------------------------------------------------ notes

    private void startNote(int c, Voice v, int period) {
        v.basePeriod = period;
        v.period = period;
        v.glideSum = 0;
        Rjp1Song.Instrument in = v.instrument;
        if (in == null) {
            return;
        }
        Rjp1Song.Envelope e = envelope(in);
        v.envTarget = e.peak();
        v.envDelta = e.peak() - e.startVolume();
        v.envCounter = e.attack();
        v.envLength = e.attack();
        v.envPhase = ATTACK;
        silence(c);
        byte[] s = song.samples;
        v.firstStart = in.sample() + in.start();
        v.firstLength = in.length();
        if (v.firstStart + 1 < s.length && !lentNow(c)) {
            s[v.firstStart] = 0;
            s[v.firstStart + 1] = 0;
        }
        v.dmaPending = true;
        v.loopPending = false;
    }

    /** Les registres différés d'une image : relance de la voie, puis sa boucle à l'image suivante. */
    private void hardware(int c, Voice v) {
        if (v.loopPending) {
            v.loopPending = false;
            Rjp1Song.Instrument in = v.instrument;
            if (in != null) {
                loop(c, song.samples, in.sample() + in.loopStart(), in.loopLength());
            }
        }
        if (v.dmaPending) {
            v.dmaPending = false;
            trigger(c, song.samples, v.firstStart, v.firstLength);
            // le circuit relit le même bloc tant que la boucle n'est pas donnée
            loop(c, song.samples, v.firstStart, v.firstLength);
            v.loopPending = true;
        }
    }

    private Rjp1Song.Envelope envelope(Rjp1Song.Instrument in) {
        int n = in.envelope();
        return n < song.envelopes.length ? song.envelopes[n] : new Rjp1Song.Envelope(64, 64, 0, 64, 0, 0);
    }

    private void release(Voice v) {
        if (v.instrument == null) {
            return;
        }
        int r = envelope(v.instrument).release();
        v.envTarget = 0;
        v.envDelta = -v.envVolume;
        v.envCounter = r;
        v.envLength = r;
        v.envPhase = RELEASE;
    }

    /** Volume de la voie pour cette image, 0 à 64. */
    private int levelOf(Voice v) {
        if (v.envPhase != DONE) {
            int off = v.envDelta == 0 || v.envCounter == 0 || v.envLength == 0 ? 0 : v.envDelta * v.envCounter / v.envLength;
            v.envVolume = (byte) (v.envTarget - off);
            if (--v.envCounter < 0) {
                if (v.envPhase == ATTACK && v.instrument != null) {
                    Rjp1Song.Envelope e = envelope(v.instrument);
                    v.envTarget = e.sustain();
                    v.envDelta = e.sustain() - e.peak();
                    v.envCounter = e.decay();
                    v.envLength = e.decay();
                    v.envPhase = DECAY;
                } else {
                    v.envPhase = DONE;
                }
            }
        }
        int level = v.envVolume;
        Rjp1Song.Instrument in = v.instrument;
        if (in != null && in.tremolo() >= 0) {
            level += (song.samples[in.tremolo() + v.tremoloIndex] * level) >> 7;
            v.tremoloIndex = advance(v.tremoloIndex, in.tremoloLength(), in.tremoloLoop(), in.tremolo());
        }
        level = (level * v.channelVolume) >> 6;
        level = (level * master) >> 6;
        return Math.max(0, Math.min(64, level));
    }

    /** Période de la voie pour cette image. */
    private int periodOf(Voice v) {
        Rjp1Song.Instrument in = v.instrument;
        if (in != null && in.vibrato() >= 0) {
            int q = (song.samples[in.vibrato() + v.vibratoIndex] * v.basePeriod) >> 7;
            int d = -q;
            if (d < 0) {
                d >>= 1;
            }
            v.period = v.basePeriod + d;
            v.vibratoIndex = advance(v.vibratoIndex, in.vibratoLength(), in.vibratoLoop(), in.vibrato());
        }
        if (v.glideFrames != 0) {
            v.glideSum += v.glideStep;
            v.glideFrames--;
        }
        return ((v.glideSum >> 16) + v.period) & 0xFFFF;
    }

    private int advance(int index, int length, int loop, int table) {
        index++;
        if (index >= length) {
            index = loop;
        }
        return table + index < song.samples.length ? index : 0;
    }

    private void updateFades() {
        for (int c = 0; c < 4; c++) {
            if (fadeIn && frame % 4 == 0 && fade[c] < 64) {
                fade[c]++;
            }
            if (fadeOutFast && fade[c] > 0) {
                fade[c]--;
            }
            if (fadeOutSlow && frame % 64 == 0 && fade[c] > 0) {
                fade[c]--;
            }
        }
    }
}
