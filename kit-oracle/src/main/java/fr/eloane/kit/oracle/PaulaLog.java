package fr.eloane.kit.oracle;

import java.util.ArrayList;
import java.util.List;

/**
 * Les écritures des registres audio de Paula ($0A0-$0DE) et de DMACON/ADKCON touchant le son,
 * avec l'image et la ligne du faisceau : de quoi comparer, appel par appel, le pilote audio d'un
 * portage avec celui d'origine.
 */
public final class PaulaLog {

    /** Une écriture : image, ligne, registre, valeur. */
    public record Write(long frame, int line, int register, int value) {
    }

    private final List<Write> writes = new ArrayList<>();
    private boolean enabled;

    public void enable(boolean on) {
        enabled = on;
    }

    public void record(long frame, int line, int register, int value) {
        if (enabled) {
            writes.add(new Write(frame, line, register, value));
        }
    }

    /** Les écritures relevées depuis le dernier appel, puis le journal est vidé. */
    public List<Write> drain() {
        List<Write> out = new ArrayList<>(writes);
        writes.clear();
        return out;
    }
}
