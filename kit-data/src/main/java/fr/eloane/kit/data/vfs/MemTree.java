package fr.eloane.kit.data.vfs;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Arborescence du volume : dossiers et fichiers, noms insensibles à la casse. */
final class MemTree {

    /** Un dossier ({@code data == null}) ou un fichier. */
    static final class Node {
        final String name;
        final Map<String, Node> children;
        volatile byte[] data;

        Node(String name, byte[] data) {
            this.name = name;
            this.data = data;
            this.children = data == null ? new LinkedHashMap<>() : null;
        }

        boolean isDirectory() {
            return children != null;
        }

        synchronized List<Node> list() {
            return new ArrayList<>(children.values());
        }
    }

    final Node root = new Node("", null);

    synchronized void put(List<String> names, byte[] data) {
        if (names.isEmpty()) {
            throw new IllegalArgumentException("chemin vide");
        }
        Node dir = root;
        for (int i = 0; i < names.size() - 1; i++) {
            String n = names.get(i);
            Node next = dir.children.get(MemoryVolume.key(n));
            if (next == null) {
                next = new Node(n, null);
                dir.children.put(MemoryVolume.key(n), next);
            } else if (!next.isDirectory()) {
                throw new IllegalArgumentException(n + " est un fichier, pas un dossier");
            }
            dir = next;
        }
        String leaf = names.get(names.size() - 1);
        Node old = dir.children.get(MemoryVolume.key(leaf));
        if (old != null && old.isDirectory()) {
            throw new IllegalArgumentException(leaf + " est un dossier, pas un fichier");
        }
        // la première orthographe reste celle des listes
        dir.children.put(MemoryVolume.key(leaf), new Node(old != null ? old.name : leaf, data.clone()));
    }

    /** Le nœud d'un chemin absolu normalisé, ou null. */
    synchronized Node find(List<String> names) {
        Node n = root;
        for (String s : names) {
            if (!n.isDirectory()) {
                return null;
            }
            n = n.children.get(MemoryVolume.key(s));
            if (n == null) {
                return null;
            }
        }
        return n;
    }

    synchronized int fileCount() {
        return count(root);
    }

    private static int count(Node n) {
        if (!n.isDirectory()) {
            return 1;
        }
        int c = 0;
        for (Node k : n.children.values()) {
            c += count(k);
        }
        return c;
    }
}
