package fr.eloane.kit.net.android;

import android.content.Context;
import android.net.wifi.WifiManager;

/**
 * Laisse passer les recherches des autres joueurs : pour économiser la batterie, Android ignore le
 * multicast du Wi-Fi tant qu'aucune application ne le demande. À tenir pendant l'attente du maître,
 * et à fermer dès que la liaison est faite.
 *
 * <pre>{@code
 * try (MulticastHold hold = new MulticastHold(context)) {
 *     link = lan.host("Alice").await(Duration.ofMinutes(2));   // jamais sur le fil de l'interface
 * }
 * }</pre>
 */
public final class MulticastHold implements AutoCloseable {

    private final WifiManager.MulticastLock lock;

    public MulticastHold(Context context) {
        WifiManager wifi = (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        lock = wifi == null ? null : wifi.createMulticastLock("kit-net");   // null : appareil sans Wi-Fi
        if (lock != null) {
            lock.setReferenceCounted(false);
            lock.acquire();
        }
    }

    @Override
    public void close() {
        if (lock != null && lock.isHeld()) {
            lock.release();
        }
    }
}
