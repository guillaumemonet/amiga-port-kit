package fr.eloane.kit.adf;

import java.time.Instant;

/**
 * Un fichier, un répertoire ou un lien d'un volume AmigaDOS.
 *
 * @param path        chemin complet depuis la racine, séparé par {@code /}, sans le nom du volume
 * @param name        nom de l'entrée tel qu'il est écrit sur la disquette
 * @param kind        nature de l'entrée
 * @param size        taille en octets (0 pour un répertoire)
 * @param headerBlock numéro du bloc d'en-tête de l'entrée
 * @param protection  bits de protection AmigaDOS (RWED inversés, comme sur la disquette)
 * @param comment     commentaire de fichier, vide s'il n'y en a pas
 * @param modified    date de dernière modification
 */
public record AdfEntry(String path, String name, Kind kind, int size, int headerBlock,
                       int protection, String comment, Instant modified) {

    /** Nature d'une entrée. */
    public enum Kind {
        FILE, DIRECTORY, SOFT_LINK, HARD_LINK_FILE, HARD_LINK_DIRECTORY;

        static Kind of(int secondaryType) {
            return switch (secondaryType) {
                case Adf.ST_USERDIR -> DIRECTORY;
                case Adf.ST_SOFTLINK -> SOFT_LINK;
                case Adf.ST_LINKDIR -> HARD_LINK_DIRECTORY;
                case Adf.ST_FILE -> FILE;
                case Adf.ST_LINKFILE -> HARD_LINK_FILE;
                default -> null;
            };
        }
    }

    public boolean isFile() {
        return kind == Kind.FILE;
    }

    public boolean isDirectory() {
        return kind == Kind.DIRECTORY;
    }
}
