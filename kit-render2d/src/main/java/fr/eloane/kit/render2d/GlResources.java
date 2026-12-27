package fr.eloane.kit.render2d;

import fr.eloane.kit.display.Gl;
import java.util.ArrayList;
import java.util.List;

/**
 * Les ressources GPU d'un jeu, pour les oublier ensemble quand le contexte est neuf
 * ({@code GlGame.glInit}) et les libérer ensemble à la fin.
 */
public final class GlResources {

    private final List<GlResource> resources = new ArrayList<>();

    /** Ajoute une ressource et la renvoie. */
    public <T extends GlResource> T add(T resource) {
        resources.add(resource);
        return resource;
    }

    /** Le contexte est neuf : toutes les ressources se recréeront au premier usage. */
    public void forget() {
        resources.forEach(GlResource::forget);
    }

    /** Libère tout ce qui est sur le GPU. */
    public void dispose(Gl gl) {
        for (GlResource r : resources) {
            r.dispose(gl);
        }
    }
}
