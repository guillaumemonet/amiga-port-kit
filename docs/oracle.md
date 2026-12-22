# Oracle de vérification (`kit-oracle`)

Un Amiga virtuel en Java pur, pour vérifier un portage : il fait tourner le code d'origine du jeu et
rend ses images, que l'on compare à celles du portage natif, pixel par pixel. Il sert au
développement et aux tests ; **il n'est jamais livré dans un jeu**, et le kit ne contient aucune
donnée de jeu ni Kickstart.

```kotlin
// dans un jeu de sources à part (par exemple src/oracle), jamais dans implementation
"oracleImplementation"("fr.eloane.kit:kit-oracle:0.10.1")
```

## Emploi

Il n'y a ni système ni lecteur de disquette : le banc d'essai du portage dépose le code et les
données en mémoire, place le processeur sur le point d'entrée et remplace les appels au chargeur
par des crochets écrits en Java.

```java
Machine m = new Machine(new AgaChipset());      // 2 Mo de chip RAM, chipset AGA
m.load(0x1000, code);
m.hook(0x2000, machine -> {                     // routine de chargement du jeu
    machine.load(0x40000, data);
    return true;                                // fait : la machine exécute un rts
});
m.cpu().reset(0x80000, 0x1000);                 // pile superviseur, point d'entrée
m.runFrame();
Frame f = m.chipset().frame();
int argb = f.at(0x2c, 0x81);                    // ligne du faisceau, position horizontale lores
```

- Un crochet qui rend `false` laisse le processeur exécuter l'instruction : utile pour observer.
- `runUntil(pc, maxCycles)` avance jusqu'à une adresse, `runFrame()` jusqu'à la fin de l'image.
- `setFire`, `setJoystick` et `key` donnent les entrées du joueur.
- `m.cpu().setMisalignedData(true)` accepte les données mal alignées, comme le 68020 de l'A1200.
- `PaulaLog` (par `AgaChipset.paula()`) relève les écritures des registres audio, pour comparer les
  pilotes de son.

## Classes

| Classe | Rôle |
|---|---|
| `Machine` | mémoire, processeur, CIA, crochets, entrées |
| `Cpu68000` | jeu d'instructions complet du 68000, exceptions et interruptions |
| `Cia8520` | temporisateurs, ports et clavier |
| `Chipset` | contrat entre la machine et les puces |
| `AgaChipset` | Alice, Lisa et Paula en AGA PAL : copper, blitter, plans, sprites |
| `Frame` | une image composée, en ARGB basse résolution |
| `PaulaLog` | journal des écritures audio |

## Limites

- Durées approchées : pas de minutage au cycle près, ni de contention du bus chip.
- 68000 seulement (avec l'option d'accès mal alignés) : pas les instructions propres au 68020.
- Pas d'entrelacement réel, de collisions, de disque ni de port série ; blitter instantané.
- Aucun son produit : seules les écritures des registres sont relevées.
