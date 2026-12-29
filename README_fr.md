# amiga-port-kit

*[English version](README.md)*

Référence de l'API (javadoc de tous les modules) : [guillaumemonet.github.io/amiga-port-kit](https://guillaumemonet.github.io/amiga-port-kit/),
régénérée par `./gradlew javadocSite` (résultat dans `build/docs/javadoc-site`).

Bibliothèque commune des portages Amiga → Java d'[Eloane Studio](https://studio.eloane.fr/) : ce
que chaque portage refaisait de son côté, écrit une fois.

- **Lecture des disquettes** : images ADF (DD et HD), AmigaDOS OFS/FFS avec modes international
  et cache de répertoires, sous-répertoires, liens, accès brut aux secteurs et aux pistes pour les
  jeux à chargeur maison, archives `.adz` et `.zip`, images **IPF** (SPS) décodées en
  ADF (l'IPF reste accessible par `Adf.ipf()` et l'import le garde tel quel ;
  les disquettes entièrement au format maison sont acceptées aussi, leurs pistes MFM se lisant par
  `Adf.ipf()`), disquettes « Sensi disk » (sans AmigaDOS).
- **Archives LHA** (`-lh0-`, `-lh5-`, CRC vérifiés) pour les jeux publiés en installation sur
  disque dur, comme sur Aminet (format `"files"`).
- **Images de CD-ROM** (ISO 9660, noms Rock Ridge) : `.iso`, ou piste brute `.bin` d'un couple
  bin/cue (secteurs MODE1 ou MODE2 de 2352 octets), seule ou dans un `.zip`, pour les jeux Amiga
  CD et CD32 (format `"files"`).
- **Identification** des données d'un jeu d'après son `config_adf.json` (sha256, nom de volume,
  amorce, fichiers présents), import des fichiers de l'utilisateur.
- **Téléchargement direct**, à la demande du joueur, seulement quand les ayants droit l'autorisent
  (`license` `freeware` ou `permission`) ; sinon lien vers la page de téléchargement.
- **Démarrage** : logo du studio pendant 1 à 2 s le temps de trouver et lire les données, barre de
  progression cyan → rouge en bas, puis, si elles manquent, un écran qui propose de les importer,
  de les télécharger ou d'ouvrir la page de téléchargement, avec un lien vers le site du studio.
  Sur **desktop** (Swing, avant l'ouverture du moteur) et sur **Android**.
- **Affichage et commandes** : l'image du jeu calée sur l'écran (rythme 50 Hz), rendus (pixels
  nets, scanlines, CRT), plein écran, clavier, manettes et pad tactile Android, avec un écran
  **« Options »** dans le lanceur.
- **2D sur GPU** (optionnelle) : sprites, calques et images à palette dessinés avec OpenGL, et des
  effets modernes posés sur l'image d'origine (éclairage, eau, air chaud, étincelles), que le joueur
  active ou non.
- **Son** : la puce Paula de l'Amiga, musiques ProTracker, OctaMED et RJP1, calés sur le jeu.
- **Jeu à deux en réseau local** à la place du câble série : l'autre joueur est trouvé tout seul.
- **Sauvegardes** rangées au même endroit pour chaque projet, sur desktop et Android.

Aucune donnée de jeu n'est fournie : le joueur apporte ses propres fichiers. Les portages ne sont
jamais monétisés.

| Module | Rôle | Plateforme |
|---|---|---|
| `kit-amiga` | dépackers (RNC, PowerPacker, Imploder, Crunch-Mania, ByteKiller, StoneCracker, =SB=, TPWM, LZH), exécutables à hunks et animations IFF ANIM | Java 17, Android 8+ |
| `kit-adf` | lecture des images de disquettes et des archives LHA | Java 17, Android 8+ |
| `kit-data` | `config_adf.json`, recherche, identification, import, téléchargement, volume des disquettes en mémoire, sauvegardes | Java 17, Android 8+ |
| `kit-display` | réglages, rythme 50 Hz, shaders, manette logique, disposition du pad tactile | Java 17, Android 8+ |
| `kit-render2d` | 2D sur GPU : textures qui survivent à la perte du contexte, atlas, SpriteBatch, caméra 2D, calques, image à palette, éclairage, eau, lueurs et particules | Java 17, Android 8+ |
| `kit-launcher-desktop` | écrans de démarrage et « Options » desktop | Java 17 (Swing) |
| `kit-display-desktop` | fenêtre du jeu : OpenGL, plein écran, rendus, clavier, manettes | Java 17 (LWJGL 3) |
| `kit-launcher-android` | activité de démarrage et « Options » Android | Android 8+ (API 26) |
| `kit-display-android` | écran de jeu : OpenGL ES, rendus, pad tactile, manettes | Android 8+ (API 26) |
| `kit-audio` | son : mélangeur, puce Paula (4 voies, filtre LED), lecteurs ProTracker, OctaMED et RJP1, formats de modules compactés, sortie calée sur le jeu | Java 17, Android 8+ |
| `kit-audio-desktop` | sortie son desktop : OpenAL, Java Sound en secours | Java 17 (LWJGL 3) |
| `kit-audio-android` | sortie son Android : AudioTrack (fréquence native, faible latence) | Android 8+ (API 26) |
| `kit-net` | jeu à deux sur le réseau local à la place du câble série : recherche automatique du maître en multicast, liaison TCP | Java 17, Android 8+ |
| `kit-net-android` | permissions et verrou multicast pour `kit-net` | Android 8+ (API 26) |
| `kit-oracle` | vérification des portages, jamais livré dans un jeu : un Amiga virtuel (68000 ou 68020, CIA, chipset AGA) qui fait tourner le code d'origine pour comparer les images (voir [`docs/oracle.md`](docs/oracle.md)) | Java 17 |
| `demo-android` | application de démonstration | Android |

## Utilisation dans un portage

La bibliothèque se construit en local, à côté des portages (`ports/amiga-port-kit`). Dans le
`settings.gradle.kts` du portage (`ports/<nom>-java/<nom>-java/`), un build composite la
compile à la volée : une modification de la bibliothèque est prise en compte au build suivant du
portage, sans rien publier.

```kotlin
includeBuild("../../amiga-port-kit")
```

```kotlin
dependencies {
    implementation("fr.eloane.kit:kit-launcher-desktop:1.1.1")                 // desktop : démarrage
    implementation("fr.eloane.kit:kit-display-desktop:1.1.1")                  // desktop : fenêtre du jeu
    implementation("fr.eloane.kit:kit-render2d:1.1.1")                         // 2D sur GPU (sprites, éclairage)
    implementation("fr.eloane.kit:kit-display-android:1.1.1")                  // Android (avec le lanceur)
    implementation("fr.eloane.kit:kit-audio-desktop:1.1.1")                    // desktop : son (OpenAL)
    implementation("fr.eloane.kit:kit-audio-android:1.1.1")                    // Android : son (AudioTrack)
    implementation("fr.eloane.kit:kit-net:1.1.1")                              // jeu à deux en réseau local
    testImplementation(testFixtures("fr.eloane.kit:kit-adf:1.1.1"))            // ADF synthétiques
}
```

Gradle remplace ces coordonnées par les modules de `amiga-port-kit`, quelle que soit la version
indiquée. Le portage doit utiliser Gradle 9.6 ou plus récent (exigé par le plugin Android du kit).

Autre possibilité, sans build composite : `./gradlew publishToMavenLocal` dans la bibliothèque,
puis `mavenLocal()` dans les dépôts du portage (à refaire après chaque modification).

## config_adf.json

À la racine de chaque portage, copié de `ports/template/nom-java/config_adf.json` (schéma :
[`schema/config_adf.schema.json`](schema/config_adf.schema.json)).

```json
{
    "game": "Demo Game",
    "data": {
        "required": true,
        "format": "ADF",
        "localImport": true,
        "disks": [
            { "id": "disk1", "label": "Disk 1", "volume": "DEMO  (1/3)" },
            { "id": "disk2", "label": "Disk 2", "volume": "DEMO  (2/3)" },
            { "id": "disk3", "label": "Disk 3", "sha256": ["…"] }
        ],
        "download": {
            "enabled": true,
            "url": "https://…",
            "type": "external",
            "description": "Original Amiga game files",
            "license": "freeware",
            "files": [
                { "url": "https://…/disks.zip", "sha256": "…" }
            ]
        }
    }
}
```

- Sans `disks`, tout ADF valide convient (le premier dossier qui en contient est retenu).
- Les critères d'une disquette (`sha256`, `sps`, `spsDisk`, `volume`, `bootId`, `files`) doivent
  tous correspondre ; `sha256` et `sps` acceptent plusieurs valeurs (versions, copies).
- **Images IPF** (Software Preservation Society) : `sps` est le numéro de release et `spsDisk` le
  numéro de la disquette (0 pour un jeu à une seule disquette), inscrits dans le fichier par la SPS.
  Un ADF n'en a pas et ne remplit jamais ces critères ; quand toutes les disquettes requises ont un
  critère `sps`, l'écran « introuvables » demande les images de la SPS et donne leurs numéros :
  ```json
  { "id": "disk2", "label": "Disk 2", "sps": 9999, "spsDisk": 2 }
  ```
  Quand le portage a besoin de l'IPF, préférer `sps` + `spsDisk` comme critère principal, `sha256`
  en complément. Une disquette sans aucune piste AmigaDOS est acceptée : `Adf.tracksOnly()` est
  vrai, son image est vide, son `sha256` est celui du fichier `.ipf`, et le jeu lit ses pistes MFM
  par `adf.ipf().get().track(cylindre, tête)`.
- `"format": "none"` : jeu sans disquette (le logo s'affiche, puis le jeu démarre).
- `"format": "files"` : jeu installé sur disque dur, publié en archives LHA ou ZIP. `data.files` décrit le dossier attendu :
  ```json
  "files": { "dir": "DemoGame", "required": ["DemoGame.Exe", "Level01.Map"],
             "extract": ["DemoGame/", "Manual/", "Licence.Txt"] }
  ```
  `required` (obligatoire) : fichiers qui doivent tous être dans le dossier des données ; `dir` :
  nom de ce dossier, cherché dans chaque dossier de recherche, à sa racine ou un niveau plus bas ;
  `extract` : débuts de chemins à garder des archives (vide : tout). Le joueur importe les archives
  (décompressées dans le dossier de stockage, CRC vérifiés) ou désigne le dossier où le jeu est déjà
  installé (retenu sans copie, dans `dossiers.txt`). Les archives déposées dans le dossier de
  stockage sont décompressées à la recherche suivante ; une archive déjà décompressée n'est pas
  retéléchargée. Le jeu lit ses fichiers avec `DiskSet.read("Level01.Map")` ou directement dans
  `DiskSet.root()`. Le décodeur LHA (`-lh0-`, `-lh5-`, en-têtes de niveau 0) est
  `fr.eloane.kit.adf.LhaArchive`.
  Un jeu sur CD utilise le même format : le joueur importe l'image du CD (`.iso`, ou le `.bin`
  d'un couple bin/cue, seul ou zippé comme dans les copies courantes), dont les fichiers sont
  extraits comme ceux d'une archive, avec leurs chemins sur le CD (`"required": ["DATA/LEVELS.DAT"]`) ;
  ou désigne le dossier d'un CD monté. Le lecteur est `fr.eloane.kit.adf.IsoImage`.
- `"editions"` (facultatif) : autres éditions du jeu acceptées par le portage, par exemple le
  CD32 à côté des disquettes. Chacune est un fichier de configuration complet rangé à côté de
  `config_adf.json` (ressources, assets Android), avec le même `id` ; `"edition"` la nomme pour le
  joueur :
  ```json
  { "game": "Demo Game", "id": "demo", "edition": "Disquettes",
    "editions": ["config_cd.json"], "data": { "format": "ADF", ... } }
  ```
  Le lanceur cherche chaque édition à son tour et garde la première trouvée ; l'import accepte
  les fichiers de n'importe laquelle (disquettes d'abord, puis archives et images de CD ; un
  `.cue` est ignoré, les données sont dans le `.bin` ; sur desktop, un dossier comme un CD monté
  va aux éditions au format `"files"`), et l'écran « introuvable » cite les autres éditions
  acceptées. Le jeu sait laquelle a été trouvée par `PortDisks.edition(context)` sur Android,
  `PortLauncher.launchEdition(...)` sur desktop, ou `PortEditions.scan(...).edition()`
  (`fr.eloane.kit.data.PortEditions`).
- `"render3d": true` et `"gpu2d": true` (facultatifs, false par défaut) : ce que le jeu sait dessiner,
  pour que l'écran « Options » du lanceur propose la résolution de la 3D, ou le moteur graphique,
  l'éclairage et les effets (voir [2D sur GPU](#2d-sur-gpu-kit-render2d-depuis-100)).
- `download.url` est la page ouverte dans le navigateur.
- `download.license` : droit de diffuser les disquettes — `freeware` (libérées par les ayants
  droit), `permission` (accord écrit), `commercial` ou `unknown` (par défaut).
- Le lanceur affiche toujours, sous l'écran « introuvables », un lien vers le site du
  studio (https://studio.eloane.fr). Il n'y a pas de bouton de don dans les portages.
- `download.sources` (facultatif) : sources officielles publiées par les ayants droit (par exemple
  sous GPL, avec les données), affichées en lien sous la description.
- `download.files` (facultatif) : fichiers que le lanceur télécharge lui-même quand le joueur appuie
  sur « Télécharger » (jamais sans son accord), **seulement si `license` vaut `freeware` ou
  `permission`** ; sinon seule la page est proposée. Pour un jeu commercial, s'en tenir à l'import
  et, au besoin, à une page d'information ou d'achat légal. Ce sont des `.adf`, `.adz`, `.ipf` ou `.zip` de disquettes
  (ou des archives pour le format `"files"`) ;
  les redirections sont suivies, le `sha256` du fichier téléchargé est vérifié s'il est donné, puis
  les disquettes obtenues sont importées et identifiées comme un import manuel. Le bouton
  « Télécharger » remplace alors celui de la page.

## Lire les disquettes comme un dossier (`MemoryVolume`)

Un jeu qui lit ses données avec `java.nio.file` (`Files.readAllBytes`, `Files.list`,
`Files.walk`…) peut les lire **directement sur les disquettes**, sans rien extraire :
`fr.eloane.kit.data.vfs.MemoryVolume` monte les disquettes en mémoire, en lecture seule, sous
forme de `Path`.

```java
List<Adf> ordre = List.of(disks.disk("disk3").get(), disks.disk("disk2").get());
Path racine = MemoryVolume.mount("jeu", ordre,
        (chemin, data) -> MonDepacker.isPacked(data) ? MonDepacker.unpack(data) : data);
byte[] niveau = Files.readAllBytes(racine.resolve("levels/level_a/map.bin"));
```

- Une disquette montée plus tard remplace les fichiers de même chemin (l'ordre de copie d'un
  installeur).
- Les noms ignorent la casse, comme sous AmigaDOS (`Includes` et `includes` sont le même
  dossier) ; les listes gardent la première orthographe vue.
- La fonction, si elle est donnée, transforme chaque fichier une fois, au montage (dépaquetage,
  par exemple).
- Un chemin du volume n'a pas de `java.io.File` : lire avec `Files.newByteChannel` plutôt que
  `RandomAccessFile`. Écrire lève `ReadOnlyFileSystemException` ; `Files.copy` vers le vrai disque
  fonctionne (copie sur écriture pour les sauvegardes).

## Sauvegardes (`Saves`, depuis 0.13.0)

`fr.eloane.kit.data.Saves` range tout ce qu'un portage sauvegarde (parties, meilleurs scores,
progression…) à un même endroit au nom du projet, en binaire, en texte ou sous forme d'objets Java :

| | Dossier |
|---|---|
| Desktop : `Saves.desktop(config)` ou `Saves.desktop("demo-game")` | `~/.amiga-ports/<id>/saves` |
| Android : `PortDisks.saves(context)` | `saves`, dans le stockage privé de l'application |

```java
Saves saves = Saves.desktop(config);
saves.writeBytes("slot1.sav", etat);                        // binaire, tel quel
saves.writeText("progress.txt", "level=3");                 // texte UTF-8
saves.writeObject("scores.obj", scores);                    // objet Serializable

Optional<byte[]> etat = saves.readBytes("slot1.sav");       // vide : pas encore de sauvegarde
Scores scores = saves.readObject("scores.obj", Scores.class).orElseGet(Scores::new);
```

- `list()`, `exists`, `modified` et `delete` suffisent à un menu d'emplacements ; un nom peut contenir
  des dossiers (`"slot1/map.bin"`) ; `path(nom)` donne le fichier à un jeu qui l'écrit lui-même.
- Une sauvegarde remplace la précédente d'un coup : si le jeu s'arrête au milieu, l'ancienne est
  intacte.
- Objets : donner à la classe un `serialVersionUID` fixe, sinon la modifier rend les anciennes
  sauvegardes illisibles. Pour une sauvegarde faite pour durer ou être échangée, préférer le binaire
  ou le texte. Seules les classes du paquet du type attendu (et des paquets indiqués après lui) et
  les types courants de Java sont relus, car un fichier de sauvegarde peut venir de quelqu'un d'autre.
- `-Dport.saves.dir=…` désigne un autre dossier sur desktop (essais).

## Desktop

```java
public static void main(String[] args) {
    DiskSet disks = PortLauncher.launch();          // config_adf.json : ressource ou fichier courant
    byte[] level = disks.read("disk2:levels/l1");   // ou disks.disk("disk3").get().track(40, 0)
    new Game(disks).run();
}
```

Les disquettes sont cherchées dans cet ordre : `-Dport.adf.dir=…`, la variable `PORT_ADF_DIR`,
`~/.amiga-ports/<id>/adf` (où vont les imports), puis `./adf` et `../adf` (le dossier `adf/` du
dossier de travail `ports/<nom>-java/` en développement). Sans écran, `launch()` lève une erreur
explicite au lieu d'afficher la fenêtre.

Démo : `./gradlew :kit-launcher-desktop:demo -Pconfig=chemin/config_adf.json -Padf=dossier/adf`

## Android

`config_adf.json` dans `src/main/assets/`, puis dans le manifeste du portage :

```xml
<activity
    android:name="fr.eloane.kit.launcher.android.PortLauncherActivity"
    android:theme="@style/kit_LauncherTheme"
    android:configChanges="orientation|screenSize|screenLayout|keyboardHidden"
    android:exported="true">
    <intent-filter>
        <action android:name="android.intent.action.MAIN" />
        <category android:name="android.intent.category.LAUNCHER" />
    </intent-filter>
    <meta-data android:name="fr.eloane.kit.GAME_ACTIVITY" android:value="mon.jeu.GameActivity" />
</activity>
```

L'activité du jeu hérite de `GameActivity<T>` (kit-display-android, depuis 0.9.0), qui fait tout
ce qui est commun : retour au lanceur s'il manque des disquettes, préparation des données sur un
fil de travail avec un message d'attente, « Disquettes illisibles » en cas d'erreur, écran allumé,
plein écran immersif, pause et son coupés en arrière-plan, Retour (geste compris, Android 13+) qui
ferme « Options » ou demande avant de quitter, clavier et manettes. Le portage ne fournit que
`prepare` (sur le fil de travail), `game` et `geometry`, et au besoin `touchKeys`, `bindKeys`,
`ready`, `started` ; une classe héritée ajoute le reste (vues par-dessus le jeu avec `root()`).

```java
public final class MonJeuActivity extends GameActivity<Path> {
    protected Path prepare(DiskSet disks, Progress progress) throws Exception {
        return Extracteur.installe(disks, new File(getFilesDir(), "data").toPath(), progress::step);
    }
    protected Game game(Path data) {
        MonJeu jeu = new MonJeu(data);
        jeu.onQuit(this::quit);
        return jeu;
    }
    protected Geometry geometry() {
        return Geometry.of(320, 256);
    }
}
```

Les disquettes viennent de `PortDisks.get(this)` (donné à `prepare`). Les imports passent par le
sélecteur de fichiers Android et sont copiés dans le stockage de l'application ; le joueur peut
aussi copier ses fichiers dans `Android/data/<paquet>/files/adf`.

Le téléchargement direct (`download.files`) n'est proposé que si l'application déclare
`<uses-permission android:name="android.permission.INTERNET" />` : le kit ne l'ajoute pas lui-même.

## Affichage et commandes

| Android, thème Amiga 1200 (par défaut) | Les quatre thèmes console |
|---|---|
| ![Pad tactile Amiga 1200](docs/screenshots/pad-a1200.png) | ![Amiga 1200, Workbench 1.3, CD32, Copper néon](docs/screenshots/pad-themes.png) |
| Boutons **transparents** sur l'image en plein écran | Écran **« Options »** (lanceur desktop) |
| ![Pad tactile transparent](docs/screenshots/pad-glass.png) | ![Options](docs/screenshots/options-desktop.png) |

Depuis la 0.4.0, le kit affiche aussi le jeu, sur desktop et sur Android, avec le même code pour le
rythme et les rendus :

- **Rythme 50 Hz** (`FramePacer`) : un pas du jeu toutes les k images sur un écran proche d'un
  multiple de 50 Hz (100, 144, 150 Hz…), sinon un motif fixe compté en images (5 pas toutes les 6 à
  60 Hz), et l'horloge quand le pilote n'attend pas l'écran ou avec `-D<id>.sync=50`.
- **Rendus** (shaders GLSL communs à OpenGL 2.1 et OpenGL ES 2.0) : pixels nets, lissé, scanlines,
  écran CRT (faisceau, grille de couleurs, courbure au choix) ; agrandissement entier ou ajusté,
  pixels carrés ou 4:3.
- **Commandes** : une manette logique (`Button`, `Pad`) : clavier, manettes (base SDL de GLFW sur
  desktop, périphériques d'Android), et sur Android un **pad tactile** décrit par le portage
  (`TouchKey` : boutons d'action à droite, petits boutons `TOP_LEFT`/`TOP_RIGHT`), caché quand une
  manette sert. Depuis la 0.5.0, il est habillé en console autour de l'image : **Amiga 1200** (par
  défaut), **Workbench 1.3**, **CD32**, **Copper néon**, ou boutons **transparents** sur l'image en
  plein écran ; croix fixe ou stick (interrupteur en haut à gauche). L'image prend toute la hauteur,
  au plus la largeur moins deux bandes d'une demi-hauteur pour les commandes, la même place pour
  tous les jeux ; les petits boutons vont en bas des bandes (ceux de gauche sous la croix, ceux de
  droite sous les boutons d'action).
- **Options en jeu** : le bouton **Options** du pad tactile ouvre l'écran des options par-dessus le
  jeu, mis en attente ; les changements s'appliquent tout de suite ; Retour ou B le referme
  (`GameScreen.onBack()`).
- **Écran « Options »** dans les deux lanceurs (bouton de l'écran des disquettes manquantes, ou
  « Options » / `O` pendant le logo) : mode, écran, résolution, taille de la fenêtre, rendu,
  agrandissement, proportions, synchronisation, manettes, thème du pad tactile, croix ou stick,
  taille, opacité et vibration ; en plus, la résolution de la 3D (jeux `render3d`), ou le moteur
  graphique, l'éclairage et les effets (jeux `gpu2d`). Enregistré dans `display.properties` (`~/.amiga-ports/<id>/` sur desktop, stockage de
  l'application sur Android).

Desktop (`kit-display-desktop`, LWJGL) :

```java
KitWindow w = KitWindow.tryOpen("Mon jeu", "monjeu", Geometry.of(320, 256));  // null sans OpenGL 2
w.bind(GLFW_KEY_SPACE, Button.FIRE).onKey((key, scancode, pressed, mods) -> { /* touches du jeu */ });
w.run(game);   // Game : step(Pad) 50 fois par seconde, frame() → Frame(int[] 0xRRGGBB, l, h)
```

F11 ou Alt+Entrée passent en plein écran (un mode multiple de 50 Hz si l'écran en propose), F12
change de rendu. Un jeu qui tourne sur son propre fil passe par `ThreadedGame` (`present` /
`waitFrame`). Pour les essais, `-Dkit.screenshot=<fichier.png>` enregistre l'image
`-Dkit.screenshot.after` (300) et ferme.

**Souris** (depuis 0.6.0) : `w.bindMouse(Mouse.LEFT, Button.FIRE)` fait tenir un bouton de la
manette par un bouton de la souris, comme une touche ; `w.mouse()` donne les boutons, le pointeur en
pixels de l'image du jeu (`inside()`, `x()`, `y()`, quels que soient le rendu et l'agrandissement)
et le déplacement relatif (`takeMotion()`, `takeWheel()`, lisibles depuis le fil du jeu) ;
`w.grabMouse(true)` capture la souris au premier clic (pointeur caché, mouvement brut, pour viser
dans les jeux en 3D ; ce clic-là ne va pas au jeu) jusqu'à la perte du focus (Alt+Tab) ou
`releaseMouse()` ; `w.motionScale()` (depuis 0.10.0) convertit ce déplacement en pixels de
l'image, pour un pointeur dessiné par le jeu. Sur Android (depuis 0.7.0), `screen.mouse()` donne les touchers sur l'image du
jeu comme la même `Mouse` : la position en pixels de l'image, `LEFT` tenu tant que le doigt est
posé, ses glissés en déplacement relatif.

**Jeux en 3D** (depuis 0.7.0) : un jeu qui dessine lui-même sa 3D avec OpenGL implémente `GlGame`
(`glInit(Gl)`, `scene()`, `render(Gl, largeur, hauteur, Render3D)`). `Gl` est le sous-ensemble commun
à OpenGL 2.1 et OpenGL ES 2.0, avec les noms d'OpenGL : le même code tourne sur desktop et sur
Android. Tant que `scene()` est vrai, le kit lie une image hors écran avec profondeur à la résolution
de la 3D choisie et appelle `render` ; cette image passe ensuite par le rendu choisi (les scanlines
restent sur les lignes Amiga), l'agrandissement et la place laissée par le pad tactile. Sinon
`frame()` est montrée, comme en 2D (écrans fixes, menus). La résolution de la 3D (`Render3D` :
`AMIGA`, la trame de l'Amiga (colonnes du jeu, lignes PAL) où le jeu dessine l'aspect d'origine en
gros pixels ; `LORES`, la surface du jeu ;
`HIRES`, le double ; `SCREEN`, celle de l'écran) est dans l'écran « Options » des jeux en 3D
(`"render3d": true` dans `config_adf.json`), sur F10 pendant le jeu, et le jeu peut la proposer dans
ses propres menus avec `settings.render3d(…)`. Démo : `./gradlew :kit-display-desktop:demo3d`.

**Profil OpenGL 3** (optionnel, depuis 1.0.0) : un portage qui veut OpenGL 3.3 Core (desktop) ou OpenGL ES 3.0
(Android) le demande à l'ouverture de l'affichage, avec `KitWindow.open(…, GlProfile.GL3)` ou
`new GameScreen(…, GlProfile.GL3)` ; les machines qui ne l'ont pas reçoivent le profil habituel
(`GlProfile.GL2`). `GameActivity` ouvre son écran dans le profil habituel. `gl.gl3()` donne alors `Gl3` (VAO, instanciation, textures à un ou deux canaux),
ou null. Les shaders écrits en GLSL 1.20 tournent sans changement dans les deux profils :
`gl.program` met le bon en-tête (`Shaders.vertexHeader` / `fragmentHeader`). En Core, tout dessin
demande un VAO lié, et il n'y a plus de tableaux de sommets hors buffer ni de textures
`GL_LUMINANCE`. Vérifications : `./gradlew :kit-display-desktop:demo3d -Pgl3` et
`./gradlew :kit-display-desktop:shaderCheck` (chaque rendu compilé dans les deux profils sur la
carte graphique de la machine).

Android (`kit-display-android`) :

```java
screen = new GameScreen(this, game, Geometry.of(320, 256), List.of(
        TouchKey.action(Button.FIRE, "FIRE"),
        TouchKey.top(Button.START, "PAUSE", TouchKey.Place.TOP_RIGHT)));
setContentView(screen.view());
// onPause/onResume → screen.onPause()/onResume() ; dispatchKeyEvent → screen.onKey(e) ;
// dispatchGenericMotionEvent → screen.onMotion(e) ; commandes pour le fil du jeu → screen.queue(...)
```

Démos : `./gradlew :kit-display-desktop:demo` (mire animée) et l'application `demo-android`.

## 2D sur GPU (`kit-render2d`, depuis 1.0.0)

Pour un jeu qui dessine sa 2D avec OpenGL (un `GlGame`), dans les deux profils (`GlProfile.GL2` et
`GL3`), sur desktop et Android, sans rien de propre à une plateforme :

- `Texture` : garde ses pixels (RGBA, ou un octet par pixel lu dans `.r`), envoyés au GPU au premier
  usage et renvoyés après un changement ou une perte du contexte ; `GlResources` oublie ou libère
  d'un coup toutes les ressources d'un jeu (`forget()` dans `glInit`) ;
- `TextureAtlas` : plusieurs images dans une seule texture, pour les dessiner sans changer de texture ;
- `SpriteBatch` : rectangles texturés dessinés par lots (buffers de sommets et d'indices, VAO en
  OpenGL 3) : un seul appel de dessin tant que la texture et le mélange ne changent pas, jusqu'à
  16 383 rectangles ; teinte, textures à un octet servant de masques, mélange par opacité ou
  additif ; aucune allocation par sprite ;
- `Camera2D` : la partie du monde vue (pixels du jeu, y vers le bas), agrandissement, arrondi au
  pixel du jeu, et facteur de défilement d'un calque en parallaxe ;
- `SpriteLayers` : des sprites ajoutés dans n'importe quel ordre, dessinés du calque du fond vers
  celui de devant, chacun avec son défilement ;
- `PaletteImage` : une image comme les machines à palette la faisaient, un numéro de couleur par
  pixel et les couleurs de chaque ligne (dégradés du copper, fondus), mise en couleurs par le GPU,
  au pixel près ;
- `Lighting2D` : un éclairage 2D posé sur une image déjà dessinée, au niveau que le joueur choisit :
  `OFF` (l'image telle quelle), `BASIC` (une ambiance et des lumières additives, dessinées comme des
  sprites dans un tampon de lumière, autant qu'on veut), `ADVANCED` (du relief : normales tirées de la
  luminosité de l'image, direction de la lumière tirée de la pente du tampon de lumière), `COMPLETE`
  (un halo autour des parties les plus claires) ; les lignes du bas peuvent rester sans éclairage (un
  panneau des scores) ; tout sur le GPU, dans les deux profils et en OpenGL ES 2, environ 0,4 ms par
  image en 320 × 216 sur la carte graphique d'un portable ;
- `ColorTarget` : une image hors écran où dessiner, puis à lire comme une texture ;
- `Water2D` : de l'eau modernisée posée sur une image déjà dessinée : reflet de ce qui est au-dessus
  de la surface, ondulation, caustiques et liseré brillant sur la surface ; seuls les pixels que le
  jeu marque comme liquide, dans les étendues qu'il déclare (8 au plus), changent ; des étendues
  empilées se rejoignent sans raccord visible ;
  elle dessine aussi des ronds dans l'eau là où quelque chose traverse la surface (`ripple`, 16 au
  plus à la fois) et de
  l'air chaud qui tremble au-dessus de la lave ou du sol brûlé de soleil (`heat`, un masque de
  forces), sur les pixels qui ne sont pas du liquide ;
- `GlowSprites` : des lueurs additives (étincelles, traînées, les lumières de l'éclairage) en un
  appel de dessin ;
- `Sparks2D` : de petites particules lumineuses (étincelles, gouttes, braises) qui volent, tombent
  et s'éteignent, calculées sur le processeur sans allocation et dessinées en lueurs (1 024 au
  plus) ; le jeu les fait avancer à son rythme.

```java
private final GlResources resources = new GlResources();
private final SpriteBatch batch = resources.add(new SpriteBatch());
private final SpriteLayers layers = new SpriteLayers(2).scroll(0, 0.5f);   // fond deux fois moins rapide
private final Camera2D camera = new Camera2D(320, 256);
private final float[] matrix = new float[16];

public void glInit(Gl gl) {
    resources.forget();                                                    // contexte neuf : tout sera renvoyé
}

public void render(Gl gl, int width, int height, DisplaySettings.Render3D mode) {
    camera.moveTo(scrollX, scrollY);
    layers.add(0, background, 0, 0);                                       // Region : atlas.region(i)
    layers.add(1, hero, heroX, heroY);
    batch.begin(gl, camera.matrix(matrix));
    layers.draw(batch, camera, matrix);
    batch.end();
}
```

Un jeu qui sait dessiner sa 2D des deux façons (depuis 1.0.0) le dit (`"gpu2d": true` dans `config_adf.json`, et
`gpu2d()` de son `GlGame`) : l'écran Options propose alors le rendu (processeur ou carte graphique,
`DisplaySettings.render2d()`) et, avec la carte graphique, l'éclairage (`lighting()`) et les effets,
d'origine ou modernes (`effects()`) ; la fenêtre
donne au jeu ses réglages vivants (`GlGame.settings`), pour qu'un changement pendant la partie
s'applique tout de suite. Un jeu 2D qui passe par OpenGL répond false à `GlGame.threeD()`, pour que
la résolution de la 3D ne soit pas proposée.

Un portage vérifie son propre rendu sur GPU dans ses tests avec `HeadlessGl` (kit-display-desktop) :
un contexte OpenGL de l'un ou l'autre profil sans fenêtre visible, qui dessine dans une image hors
écran relue pixel par pixel (`HeadlessGl.open(GlProfile.GL3, 320, 200)`, null sans OpenGL).

Vérifications sur la carte graphique de la machine : `./gradlew :kit-display-desktop:render2dCheck`
(l'image à palette comparée pixel par pixel au calcul du CPU, mélange des sprites, les quatre niveaux
d'éclairage, l'eau et les lueurs, dans les deux profils) ; démo : `./gradlew :kit-display-desktop:demo2d [-Pgl3] [-Psprites=20000]` (20 320 sprites
en 3 appels de dessin).

## Son (`kit-audio`, depuis 0.8.0)

Un `Mixer` par jeu additionne ses sources en un flux stéréo 16 bits (volume général, limiteur
doux) ; un `Speaker` le joue par OpenAL sur desktop (Java Sound si OpenAL ne s'ouvre pas,
`-Dkit.audio=openal|javasound|none` pour forcer) et AudioTrack sur Android, à la fréquence de la
machine.

**Le son suit le jeu** (depuis 0.9.0) : après chaque pas de sa logique, le jeu appelle
`speaker.step()`, qui calcule le son de ce pas et le donne à la sortie sans jamais attendre.
Musique, bruitages et image restent ensemble par construction : un bruitage lancé pendant un pas
sonne au début du son de ce pas. Le `Speaker` mesure ce qui attend dans la sortie (pas seulement ce
qu'il a écrit) et le tient près d'une cible : assez pour ne jamais manquer entre deux pas (un écran
à 60 Hz laisse 33 ms entre deux pas une fois sur six), pas plus. Pour la tenir, le son d'un pas
prend quelques trames de plus ou de moins (Paula joue à sa période : la hauteur ne bouge pas) ; la
cible monte si la sortie se vide, et redescend doucement. Après une pause ou un arrêt du jeu
(chargement), la sortie est vidée et repart de la cible, sans retard accumulé. Un jeu sans pas
utilise `speaker.play()` : un fil remplit la sortie par blocs de 10 ms.

`-Dkit.audio.debug=true` (Android : `adb shell setprop log.tag.kit-audio DEBUG`) écrit chaque
seconde l'état de la sortie : cible, tampon, retard du matériel, manques, correction, temps de
calcul d'un pas.

- `Paula` : les quatre voies de l'Amiga. Un bloc (`play`, ou `trigger` sans toucher à la boucle)
  puis la boucle mémorisée (`loop`, sans fin ou un nombre de fois) ; `ended()` compte les sons
  arrivés à leur fin (l'interruption audio de l'original). Période (horloge PAL / période), volume
  0-64, gain par voie (lissé), voies 0+3 à gauche et 1+2 à droite avec un `crossfeed` réglable,
  lecture bloquée ou linéaire, filtre « LED » de l'A500. Des `Ticker`s (lecteur de module, routine
  de sons d'un jeu) tournent pendant le rendu, à l'échantillon près. `channel(c).pan(-1..1)` place
  une voie où l'on veut (depuis 0.9.0).
- `ProTracker` : lecteur PT2.3, adapté de pt2-clone (BSD-3, voir [THIRD-PARTY.md](THIRD-PARTY.md)) (tous les effets et leurs défauts, tempo CIA, E0x commande le filtre
  LED) sur une `Paula`, `Module` pour lire les fichiers MOD. `vblank(true)` : lecteur PT 1.x appelé
  à chaque image (tout Fxx est une vitesse). `position()` (depuis 0.14.1) : position en cours dans la
  liste des motifs, pour caler des images sur la musique.
- `OctaMed` (depuis 0.9.0) : lecteur MED/OctaMED (MMD0 à MMD3, échantillons 8 bits, quatre
  premières pistes), écrit d'après le format MMD public et le comportement relevé sur le lecteur
  d'origine, sans reprise de son code : minuterie CIA PAL, ordre de l'arpège, profondeurs du vibrato et du trémolo,
  maintien et extinction, volumes en hexadécimal ou en décimal.
- `Rjp1` (depuis 0.10.0) : lecteur RJP1 (format de Richard Joseph :
  partition `.sng` et échantillons `.ins`, lus par `Rjp1Song`), écrit d'après une description du
  format et du comportement établie en étudiant le lecteur d'origine (désassemblage compris), sans
  reprise de son code : un pas par image, enveloppes, tables de
  vibrato et de trémolo, glissando 16.16, volumes de fondu par voie, note qui part une image après
  son pas comme sur l'Amiga, et bruitages joués comme des motifs du morceau par un second jeu de
  registres (`sound(voie, motif)`) pendant que la musique de la voie avance en silence.
- Les lecteurs partagent `Replayer` : `start`, `stop`, `volume`, `fadeOut`, `loops`,
  `ledFilter`. Les voies sont partagées avec les bruitages du jeu comme sur l'Amiga :
  `effect(voie, ...)` prête une voie le temps d'un son, la musique la reprend à sa note suivante.
- `fr.eloane.kit.audio.formats` (depuis 0.9.0) : modules compactés changés en modules ProTracker
  (`toMod`) ou directement en `Module` : `P60` (The Player 6.0), `P61` (The Player 6.1A),
  `NoisePacker`, `TrackerPacker3`. Vérifiés à l'octet près contre les anciens
  convertisseurs des portages sur de vrais fichiers.
- `PaulaRegisters` (depuis 0.9.0) : les registres audio de l'Amiga (AUDxLC/LEN/PER/VOL, DMACON)
  devant une `Paula`, pour les portages qui émulent le 68000 ; les échantillons sont lus dans la
  mémoire chip du jeu, chaque départ de bloc lève l'interruption de la voie (`interrupts()`).
- Pause : `Game.paused(boolean)` (kit-display) est appelé quand la fenêtre est réduite,
  l'application Android passe en arrière-plan ou l'écran Options s'ouvre ; le jeu appelle
  `speaker.pause`. `Game.pace` donne au `Speaker` l'ordre de grandeur du rythme des pas
  (`speaker.pace`) ; le rythme réel est mesuré.
- Vitesse : chaque voie est calculée d'un trait sur le bloc (pas d'avancée calculé au changement
  de période, voies muettes sautées, gain en rampe sur le bloc), le filtre LED ne tourne que s'il
  est allumé, le limiteur se passe de `tanh`, rien n'est alloué pendant le rendu.

```java
Speaker speaker = DesktopAudio.open();           // Android : AndroidAudio.open() ; fréquence de la machine
Paula paula = speaker.mixer().paula();
ProTracker music = ProTracker.of(octetsDuModule, paula);
music.start();
...
// dans Game.step, après la logique du jeu :
music.effect(2, echantillon, 0, echantillon.length, 428, 64);
speaker.step();
...
speaker.close();
```

`./gradlew :kit-audio-desktop:listen -Pmod=<fichier.mod>` joue un module par la sortie du kit.

## Jeu à deux en réseau (`kit-net`, depuis 1.1.0)

Remplace le câble série entre deux Amiga. Le joueur qui choisit « maître » attend ; l'autre le trouve
tout seul sur le réseau local (question en multicast sur toutes les cartes réseau, réponse directe du
maître), puis tout passe par une liaison TCP : rien de perdu, rien dans le désordre.

```java
LanGame lan = new LanGame("ab3d2-tkg", 1);         // le jeu, et la version de ce qu'il échange

PendingLink pending = lan.host("Alice");           // maître (joueur 1)
PendingLink pending = lan.join("Bob");             // client (joueur 2) : le premier maître qui répond

SerialLink link = pending.poll();                  // à chaque image du menu ; null : personne encore
int[] his = link.exchange(mine);                   // à chaque image du jeu : un seul paquet
link.close();                                      // l'autre joueur est prévenu
```

- **Trois façons de s'en servir**, selon le jeu d'origine : `exchange(mots)`, le rendez-vous d'une image
  (Alien Breed 3D) ; `send(octet)`, `available()` et `receive()`, comme le port série (Gloom, un octet de
  manette par image) ; `send(octets)` et `receive(n)` pour des paquets sans rendez-vous (Fears).
- **Regrouper** : chaque envoi part aussitôt, en un paquet. Attendre une réponse à chaque octet, comme en
  1996, coûte un aller-retour par octet, soit 44 par image pour Alien Breed 3D II : injouable en Wi-Fi.
- **Fin de partie** : toute attente se termine par une `LinkException` dont `reason()` dit quoi afficher :
  `PEER_LEFT` (parti), `PEER_LOST` (plus de nouvelles depuis 5 s, `setSilenceTimeout`), `TIMEOUT`
  (`setReadTimeout`, sans délai par défaut)… Une pause ou un chargement ne coupe pas la liaison.
- **Versions** : deux versions d'échange différentes sont refusées (`INCOMPATIBLE`) au lieu de se
  désynchroniser. Un menu qui interroge `poll()` le sait par `pending.incompatible()`, vrai chez le maître comme
  chez le client dès qu'une autre version du même jeu est vue ; la recherche continue. Un mode à part prend un autre nom de jeu (`"ab3d2-tkg/coop"`).
- **Choisir son adversaire** : `lan.search(Duration.ofSeconds(1))` liste les maîtres. Si le réseau bloque la
  recherche (VPN, Wi-Fi invité) : `lan.join("Bob", "192.168.1.20", LanGame.PORT)`.
- **Pare-feu** : au premier essai, Windows peut demander chez le maître s'il faut autoriser le jeu (port 26442,
  UDP et TCP). La liaison n'est pas chiffrée : réseau de confiance seulement.
- **Android** : ajouter `kit-net-android` et tenir un `MulticastHold` pendant l'attente du maître. Envoyer et
  attendre hors du fil de l'interface. Une application qui vise Android 17 (API 37) doit aussi déclarer et demander
  [`ACCESS_LOCAL_NETWORK`](https://developer.android.com/privacy-and-security/local-network-permission).

Essai entre deux machines : `./gradlew :kit-net:linkCheck -Prole=master`, puis `-Prole=client` sur l'autre.

## Dépackers (`kit-amiga`)

Les formats de compactage des jeux, en Java pur, vérifiés octet pour octet contre les anciens
décodeurs des portages sur leurs vraies disquettes. Référence complète (formats, signatures,
appels, pièges, tests) : [docs/depack.md](docs/depack.md).

```java
byte[] data = Depack.unpack(file);              // RNC, PP20, Imploder, CrM!/CrM2, =SB=, S404, TPWM ; sinon inchangé
byte[] block = ByteKiller.unpack(packed);       // formats sans signature : appel direct
HunkFile exe = HunkFile.read(bytes);            // exécutable à hunks, image relogée par exe.image(bases)
```

- Une seule exception, `DepackException` (non vérifiée), pour tout fichier tronqué ou abîmé.
- =SB= est LHA `-lh6-` : un seul décodeur `Lzh`, aussi utilisé par `LhaArchive`.
- `fr.eloane.kit.amiga.iff.IffAnim` (depuis 0.14.0) : animations IFF ANIM (première image ILBM, brute
  ou ByteRun1, puis différences « op 5 »), décodées en plans séparés.
- `PackFixtures` (test fixtures) fabrique des données packées synthétiques pour les tests des
  portages.

## Images sans AWT (`fr.eloane.kit.display.image`, depuis 0.8.0)

Pour les jeux écrits avec Java2D qui doivent aussi tourner sur Android, `kit-display` propose un
petit remplaçant qui n'a besoin que de `java.base` :

- `Picture` : une image ARGB (ou indexée, avec sa palette et son entrée transparente), opaque
  comme `TYPE_INT_RGB` ou avec transparence ; `pixels()` donne le tableau, `getRGB`, `setRGB`,
  `getSubimage`.
- `Painter` : la partie de `Graphics2D` dont les portages se servent : couleur et transparence
  globale, `fillRect`, `drawRect`, `drawImage` (copie, étirée, ou partie d'une image), découpe,
  translation, et `drawString` avec une petite police 3×5 intégrée (textes de mise au point).
- `Png` : lit tous les PNG (tous types et profondeurs de couleur, palette et `tRNS`, entrelacés) et
  écrit des PNG RVB, RVBA, indexés ou en niveaux de gris.

```java
Picture ecran = new Picture(320, 256, true);
Painter g = ecran.createGraphics();
g.drawImage(Png.read(chemin), 0, 0);
Png.write(ecran, Path.of("capture.png"));
```

## Intégrer le kit dans un portage

1. `config_adf.json` à la racine du dépôt du portage, avec les `sha256` des disquettes attendues
   et, seulement si les ayants droit ont libéré les disquettes, `download.license` (`freeware` ou
   `permission`) et `download.files`.
2. Desktop : `includeBuild("../../amiga-port-kit")` dans `settings.gradle(.kts)`, la dépendance
   `fr.eloane.kit:kit-launcher-desktop:1.1.1`, et `config_adf.json` copié dans les ressources :
   `tasks.named('processResources') { from('config_adf.json') }`. Le `main` appelle
   `PortLauncher.launch(...)` avant d'ouvrir la fenêtre du jeu.
3. Android : `includeBuild` vers le kit, la dépendance `fr.eloane.kit:kit-display-android:1.1.1`,
   `config_adf.json` copié dans les assets, `PortLauncherActivity` comme activité de lancement
   (l'activité du jeu n'est plus exportée) et `PortDisks.get(this)` dans le jeu. Pour les assets,
   en Groovy :

   ```groovy
   abstract class PortConfigAsset extends DefaultTask {
       @InputFile abstract RegularFileProperty getConfig()
       @OutputDirectory abstract DirectoryProperty getOutputDir()
       @TaskAction void copy() {
           File out = outputDir.get().asFile
           out.mkdirs()
           java.nio.file.Files.copy(config.get().asFile.toPath(), new File(out, 'config_adf.json').toPath(),
                   java.nio.file.StandardCopyOption.REPLACE_EXISTING)
       }
   }
   def portConfigAsset = tasks.register('portConfigAsset', PortConfigAsset) { config = file('../config_adf.json') }
   androidComponents {
       onVariants(selector().all()) { v -> v.sources.assets?.addGeneratedSourceDirectory(portConfigAsset, { it.outputDir }) }
   }
   ```
4. Affichage : `KitWindow` sur desktop et `GameScreen` sur Android, avec un `Game` commun aux deux
   dans le code sans plateforme du portage.
5. Supprimer le code du portage que le kit remplace (dialogues de disquettes, import,
   téléchargement, fenêtre, rythme, commandes tactiles).

## Construire

```
./gradlew build                     # modules Java et tests
./gradlew :demo-android:lintDebug   # vérifie aussi kit-adf, kit-data, kit-display et kit-net pour Android 8
```

Les modules Android ne sont inclus que si un SDK est connu (`local.properties` ou `ANDROID_HOME`).
Le logo du studio a une source unique, `branding/logo.webp`, copiée au build vers le desktop et
Android.

Les tests n'utilisent aucune disquette originale : `AdfBuilder` et `LhaFixtures` (test fixtures de
`kit-adf`) fabriquent des ADF OFS/FFS et des archives LHA synthétiques, `IsoFixtures` des images de CD. Pour vérifier le décodeur
LHA sur une vraie archive : `./gradlew :kit-adf:test -Dkit.lha=<archive.lha> -Dkit.lha.data=<dossier extrait>` ;
le lecteur de CD sur une vraie image : `-Dkit.iso=<image.bin> -Dkit.iso.data=<dossier extrait>`.
Pour comparer les dépackers aux anciens décodeurs sur le corpus local (jamais versionné) :
`./gradlew :kit-amiga:test :kit-adf:test -Dkit.depack.corpus=<dossier>` (voir [docs/depack.md](docs/depack.md)).

## Licence

[MIT](LICENSE). Les classes adaptées d'autres projets sont citées, avec leurs mentions, dans
[THIRD-PARTY.md](THIRD-PARTY.md). Le nom et le logo d'Eloane Studio ne sont pas couverts : voir
[branding/LICENSE.md](branding/LICENSE.md).

Amiga, Workbench, CD32 et les autres noms cités sont des marques de leurs titulaires respectifs ; ce
projet ne leur est pas affilié.
