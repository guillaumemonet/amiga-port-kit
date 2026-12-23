# Dépackers Amiga (`kit-amiga`)

Page de référence pour qui doit lire des données compactées d'un jeu Amiga dans un portage, humain
ou IA. Tous les décodeurs sont en Java pur, sans dépendance, dans
`kit-amiga/src/main/java/fr/eloane/kit/amiga/pack/` ; chaque classe documente son format en tête
(Javadoc). Ils remplacent les copies qui existaient dans les portages : chacun a été vérifié octet
pour octet contre l'ancien décodeur du portage, sur de vraies disquettes (voir « Non-régression »).

```kotlin
implementation("fr.eloane.kit:kit-amiga:0.11.0")
testImplementation(testFixtures("fr.eloane.kit:kit-amiga:0.11.0"))   // PackFixtures : compresseurs de test
```

## Règles d'emploi

1. **Signature connue → `Depack`.** `Depack.detect(d)` rend le format (ou `null`),
   `Depack.unpack(d)` dépacke, et rend `d` tel quel s'il n'y a pas de signature.
2. **Pas de signature → appel direct.** ByteKiller, les blocs PowerPacker à longueur en tête, les
   flux Crunch-Mania ou StoneCracker sous un autre en-tête et les flux LZH nus n'ont pas de
   marqueur fiable : le jeu sait où ils sont, le portage aussi. On appelle la classe du format
   (tableau ci-dessous), jamais `Depack`.
3. **Toute erreur est une `DepackException`** (non vérifiée) : fichier tronqué, flux abîmé, CRC
   faux, clé fausse, taille annoncée absurde (> 64 Mo). Jamais d'`ArrayIndexOutOfBoundsException`
   ni de boucle sans fin ; c'est testé (`PackTest.robustesse`). Pour sonder des données inconnues
   (recherche dans une image de disque), attraper `DepackException` et passer au suivant.
4. **Les données ne sont jamais modifiées** ; le résultat est un nouveau tableau, de la taille
   annoncée par l'en-tête.

## Formats

| Format | Signature | Appel |
|---|---|---|
| Rob Northen (RNC) méthode 1 | `RNC\1` | `Rnc.unpack(d)`, `Rnc.unpack(d, off)` |
| RNC méthode 1 avec clé | `RNC\1` | `Rnc.unpack(d, off, key)` |
| RNC méthode 2 | `RNC\2` | `Rnc.unpack(d)` |
| PowerPacker | `PP20` | `PowerPacker.unpack(d)` |
| PowerPacker, longueur en tête | aucune | `PowerPacker.isBlock(d, off)`, `PowerPacker.unpackBlock(d, off)` |
| Imploder | `IMP!`, `ATN!`, `EDAM`, `M.H.` | `Imploder.unpack(d)`, `Imploder.packedSize(d, off)` |
| Crunch-Mania | `CrM!` (rapide), `CrM2` (LZH) | `CrunchMania.unpack(d)` |
| Crunch-Mania, autre signature | autre | `CrunchMania.decode(d, 14, d.length, taille, true)`, taille = long en +6 |
| =SB= | `=SB=` | `SbPack.unpack(d)` |
| LZH (`-lh4-` à `-lh7-`) | aucune (flux nu) | `Lzh.decode(src, off, end, taille, Lzh.Method.LH6)` |
| ByteKiller, en-tête | aucune | `ByteKiller.isHeader(d)`, `ByteKiller.unpack(d)` |
| ByteKiller, taille en fin | aucune | `ByteKiller.isTrailer(d, ratioMax)`, `ByteKiller.unpackTrailer(d)` |
| StoneCracker 4 | `S404` | `StoneCracker.unpack(d, off)` |
| StoneCracker, exécutable | hunks + `S404` | `StoneCracker.unpackExeStream(exe)` (fichier de hunks), `unpackExe(exe)` (images) |
| StoneCracker, en-tête maison | aucune | `StoneCracker.decode(src, start, mots, taille, true)` |
| TPWM | `TPWM` | `Tpwm.unpack(d)` |
| Exécutable à hunks | `$000003F3` | `HunkFile.read(exe)`, `.image(bases)` (relogé) |

## Familles à connaître avant d'écrire un nouveau décodeur

Avant d'écrire un « décompresseur maison » pour un nouveau jeu, comparer d'abord aux familles
ci-dessous : la plupart des formats « inconnus » sont l'un d'eux sous un autre en-tête.

- **=SB= est exactement LHA `-lh6-`** (fenêtre 32 Ko, 16 classes de distance), précédé de
  12 octets (`=SB=`, taille dépackée, taille packée). Un seul décodeur `Lzh` sert donc `SbPack` et
  `LhaArchive` (kit-adf), qui lit aussi `-lh4-`, `-lh6-` et `-lh7-`.
- **ByteKiller** existe avec en-tête et somme de contrôle, ou sans : le flux, puis la taille
  dépackée en dernier mot long.
- **Crunch-Mania** se rencontre avec son en-tête normal (14 octets) sous une autre signature.
- **StoneCracker 4** se rencontre avec un en-tête maison et une fin exacte.
- **PowerPacker** se rencontre en blocs dont le premier mot long est la longueur au lieu de `PP20`.
- **RNC** peut être chiffré (option `-K` de ProPack) : la clé de 16 bits fait un XOR sur l'octet bas
  des littéraux et tourne d'un bit à droite après chaque série.

Les lecteurs de bits ne sont **pas** mis en commun : chaque format a son ordre (LSB ou MSB, sens
de lecture, mot de 16 ou 32 bits, bit marqueur), et un lecteur générique coûterait en vitesse et
en clarté. La mise en commun se fait au niveau du format.

## Pièges connus (corrigés dans le kit, à ne pas réintroduire)

- **RNC 1** : bits par mots de 16 bits little-endian, LSB d'abord, avec un `refill` après chaque
  série de littéraux (les 16 bits suivants sont relus). Seul le CRC des données dépackées est
  vérifié : c'est lui qui départage un faux positif.
- **RNC 2** : bits MSB par octets, avec un bit marqueur ; il faut produire exactement la taille.
- **PowerPacker** : flux lu à rebours par mots longs, LSB d'abord ; le dernier mot long donne la
  taille (24 bits) et les bits à sauter (8 bits).
- **Imploder** : les 12 premiers octets du flux sont rangés après lui (ordre particulier, voir
  Javadoc) ; une longueur d'octet 0 vaut 256 ; le flux doit être consommé en
  entier, ce qui écarte les faux positifs.
- **Crunch-Mania** : en `CrM!`, le bit 1 annonce un littéral et le bit 0 une copie (et non
  l'inverse) ; les distances sont non signées.
- **StoneCracker** : le flux est lu à rebours depuis les trois mots de fin ; les exécutables packés n'ont **pas** de `HUNK_END` entre leurs hunks,
  d'où la tolérance de `HunkFile` (un nouveau bloc de données ou la fin du fichier clôt le hunk).
- **ByteKiller** : flux à rebours par mots longs, bit marqueur dans le premier mot lu ;
  la somme de contrôle (XOR des mots) n'existe que dans la version à en-tête.
- **Sonder une image de disque** : sur une disquette DOS, chercher une signature dans les octets
  bruts donne des faux positifs que les anciens décodeurs « réussissaient » (sans contrôle). Lire
  les fichiers par le système de fichiers ; ne sonder les octets bruts que des disquettes sans
  système de fichiers (jeux en pistes), et faire confiance à la `DepackException`.

## Non-régression

Deux niveaux de tests, tous deux dans `kit-amiga` (et `kit-adf` pour LHA) :

1. **Sans donnée de jeu, toujours lancés** (`./gradlew :kit-amiga:test`) :
   - `PackTest` : aller-retour par les compresseurs de test de `PackFixtures` (LZH, =SB=,
     ByteKiller deux mises en forme, PowerPacker, Crunch-Mania `CrM!`, TPWM) sur des données
     variées (vide, aléatoire, texte, plus grand que la fenêtre) ; `Depack.detect` ; tailles
     absurdes ; robustesse (troncatures, octets changés, déchets après une signature, pour tous
     les formats y compris RNC, Imploder, `CrM2` et StoneCracker).
   - `HunkFileTest` : relocations `RELOC32` et `RELOC32SHORT`, BSS, CHIP, `HUNK_END` manquant.
   - Les compresseurs de `PackFixtures` sont naïfs (pas optimaux) mais produisent des flux
     valides : ils servent aussi aux tests des portages.
2. **Sur les vrais fichiers, à la demande** : un corpus local (`ports/depack-corpus`, jamais
   versionné : il contient des données dérivées des jeux) où chaque bloc packé trouvé sur les
   disquettes des portages est rangé avec le SHA-256 de ce qu'en tiraient les **anciens**
   décodeurs des portages (vote à la majorité ; CRC pour RNC). Seule exception : le bloc `CrM!`,
   que ces décodeurs ne savaient pas lire, a pour référence la sortie du kit.

   ```
   ./gradlew :kit-amiga:test :kit-adf:test -Dkit.depack.corpus=<ports>/depack-corpus
   ```

   Le rapport est écrit dans `kit-amiga/build/depack-corpus.txt`. Format de `manifest.tsv`
   (tabulations) : `format  fichier  paramètres  sha256  taille  jeu  origine  références  désaccords`.
   Une ligne dont le SHA vaut `ERREUR` est un bloc que le kit doit **refuser** (illisible pour le
   jeu lui-même, ou fausse signature).

   État au moment de l'écriture : 0 écart sur 3 187 cas.

   | Format | Cas |
   |---|---|
   | LHA | 1 201 (`LhaArchiveTest`) |
   | S4RAW | 372 |
   | BKT | 351 |
   | SB | 346 |
   | BK | 247 |
   | RNC1 | 171 (dont 25 avec clé) |
   | CRM2 | 124 |
   | PP20 | 74 |
   | CRM2ALT | 73 (dont 1 à refuser) |
   | IMP | 27 |
   | S404EXE / S404IMG | 22 / 20 |
   | TPWM | 22 |
   | PPBLOCK | 11 |
   | RNC2 | 2 |
   | CRM | 1 |

   Vitesse, à chaud, sur le corpus : de 0,7× (RNC, =SB=) à 1,25× (PowerPacker) l'ancien décodeur
   le plus rapide ; au pire quelques dizaines de millisecondes pour tout le corpus d'un format, ce
   qui reste négligeable au chargement.

## Ajouter un format

1. Une classe dans `fr.eloane.kit.amiga.pack` : Javadoc d'en-tête avec le format complet (en-tête,
   sens et ordre des bits, codes), et la provenance (description du format, ou
   projet sous licence libre, alors cité dans `THIRD-PARTY.md`) ; jamais de traduction du code d'un jeu.
2. `is…`/`MAGIC` si le format a une signature, et l'ajouter à `Depack.Format` et `Depack.detect`.
3. Toute erreur en `DepackException` ; la taille annoncée passe par `DepackException.size`.
4. Si possible, un compresseur de test dans `PackFixtures` et une ligne dans `PackTest`.
5. Des cas dans le corpus (le harnais qui l'a produit vit hors du dépôt : il charge les classes
   compilées des anciens décodeurs de chaque portage et range les blocs trouvés), puis une ligne
   dans `CorpusTest.decode`.
