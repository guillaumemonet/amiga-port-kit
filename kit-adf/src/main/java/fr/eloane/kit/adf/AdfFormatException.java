package fr.eloane.kit.adf;

import java.io.IOException;

/** Image de disquette illisible ou structure AmigaDOS incohérente. */
public class AdfFormatException extends IOException {

    private static final long serialVersionUID = 1L;

    public AdfFormatException(String message) {
        super(message);
    }
}
