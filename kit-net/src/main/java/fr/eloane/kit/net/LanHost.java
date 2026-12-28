package fr.eloane.kit.net;

import java.net.InetSocketAddress;

/**
 * Un maître trouvé sur le réseau local.
 *
 * @param name       nom donné par le joueur, peut être vide
 * @param address    adresse et port où le joindre
 * @param compatible false : il joue avec une autre version du jeu, la liaison serait refusée
 */
public record LanHost(String name, InetSocketAddress address, boolean compatible) {
}
