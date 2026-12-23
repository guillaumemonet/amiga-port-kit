# Oracle de vérification (`kit-oracle`)

Un Amiga virtuel en Java pur, pour vérifier un portage : il fait tourner le code d'origine du jeu et
rend ses images, que l'on compare à celles du portage natif, pixel par pixel. Il sert au
développement et aux tests ; **il n'est jamais livré dans un jeu**, et le kit ne contient aucune
donnée de jeu ni Kickstart.

```kotlin
// dans un jeu de sources à part (par exemple src/oracle), jamais dans implementation
"oracleImplementation"("fr.eloane.kit:kit-oracle:0.14.0")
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
- `Machine.a1200(chipset)` donne une A1200 et son 68EC020 (`Cpu68000.Model.MC68020`) ; le
  constructeur à cinq arguments choisit le processeur avec n'importe quelle mémoire.
- `m.cpu().setMisalignedData(true)` accepte les données mal alignées sur un 68000 (le 68020 les
  accepte toujours).
- `PaulaLog` (par `AgaChipset.paula()`) relève les écritures des registres audio, pour comparer les
  pilotes de son.

## Classes

| Classe | Rôle |
|---|---|
| `Machine` | mémoire, processeur, CIA, crochets, entrées |
| `Cpu68000` | jeu d'instructions complet du 68000, ou du 68020 de l'A1200 ; exceptions et interruptions |
| `Cia8520` | temporisateurs, ports et clavier |
| `Chipset` | contrat entre la machine et les puces |
| `AgaChipset` | Alice, Lisa et Paula en AGA PAL : copper, blitter, plans, sprites |
| `Frame` | une image composée, en ARGB basse résolution |
| `PaulaLog` | journal des écritures audio |

## Limites

- Durées approchées : pas de minutage au cycle près, ni de contention du bus chip.
- 68020 sans CAS2, CALLM/RTM, MOVES, ni coprocesseur (FPU, MMU) : ils mènent aux exceptions
  d'instruction illégale ou de ligne F, comme sur un 68EC020 sans FPU. Les durées du 68020 sont
  comptées comme celles du 68000.
- Pas d'entrelacement réel, de collisions, de disque ni de port série ; blitter instantané.
- Aucun son produit : seules les écritures des registres sont relevées.

## Le 68020

En modèle `MC68020`, `Cpu68000` ajoute au 68000 :

- les modes d'adressage du 68020 : index multiplié par 1, 2, 4 ou 8, format complet avec
  déplacements de base et externe, base et index supprimables, indirection mémoire pré- et
  post-indexée ;
- MULS.L/MULU.L (32 et 64 bits), DIVS.L/DIVU.L/DIVSL.L/DIVUL.L, EXTB.L, les huit instructions de
  champs de bits, Bcc.L et BSR.L, LINK.L, CHK.L, CHK2/CMP2, CAS, PACK/UNPK, RTD, TRAPcc, MOVEC
  (SFC, DFC, CACR, USP, VBR, CAAR, MSP, ISP), MOVE depuis CCR, et TST et CMPI étendus ;
- le VBR, les cadres de pile à mot de format (0, 2 et A) et leur retour par RTE (erreur de format
  sinon), MOVE depuis SR privilégié, et les données mal alignées.

**Validation.** `Cpu68020VectorsTest` rejoue 2 700 instructions tirées au hasard dans chaque
famille, exécutées par Unicorn (QEMU, modèle M68020) depuis le même état : registres, SR, PC et
chaque octet écrit doivent concorder. Le générateur est `kit-oracle/tools/m68020_vectors.py`
(développement seulement). QEMU calcule les indicateurs à la demande et le SR qu'Unicorn rend peut
être périmé : le générateur fait relire le CCR par une instruction `MOVE CCR` posée au PC atteint.
Pour les indicateurs que Motorola dit indéfinis (dépassement de DIVS.L/DIVU.L, CHK, CHK2), ce sont
les valeurs mesurées sur 680x0 réel que QEMU reproduit qui sont retenues. Quatre défauts du QEMU
d'Unicorn 2.1 sont écartés du générateur : TRAPcc décodé en Scc, PACK et UNPK absents, CHK2.B (An)
qui met An à zéro, et (A7)+ en octet avancé d'un seul octet par CAS. TRAPcc, PACK, UNPK, MOVEC, VBR
et les cadres de pile ont leurs tests écrits d'après le manuel (`Cpu68020Test`).
