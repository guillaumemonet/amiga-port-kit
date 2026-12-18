# amiga-port-kit

Bibliothèque commune des portages Amiga → Java du studio **Eloane** : ce que chaque portage
refaisait de son côté, écrit une fois.

- **Lecture des disquettes** : images ADF (DD et HD), AmigaDOS OFS/FFS avec modes international
  et cache de répertoires, sous-répertoires, liens, accès brut aux secteurs et aux pistes pour les
  jeux à chargeur maison, archives `.adz` et `.zip`.
- **Identification** des disquettes d'un jeu d'après son `config_adf.json` (sha256, nom de volume,
  amorce, fichiers présents), import des fichiers de l'utilisateur.
- **Démarrage** : logo du studio pendant 1 à 2 s le temps de trouver et lire les ADF, barre de
  progression cyan → rouge en bas, puis, si les disquettes manquent, un écran qui propose de les
  importer ou d'ouvrir la page de téléchargement. Sur **desktop** (Swing, avant l'ouverture du
  moteur) et sur **Android**.

Aucune donnée de jeu n'est fournie : le joueur apporte ses propres disquettes.

| Module | Rôle | Plateforme |
|---|---|---|
| `kit-adf` | lecture des images de disquettes | Java 17, Android 8+ |
| `kit-data` | `config_adf.json`, recherche, identification, import | Java 17, Android 8+ |
| `kit-launcher-desktop` | écran de démarrage desktop | Java 17 (Swing) |
| `kit-launcher-android` | activité de démarrage Android | Android 8+ (API 26) |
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
    implementation("fr.eloane.kit:kit-launcher-desktop:0.1.0")                 // desktop
    implementation("fr.eloane.kit:kit-launcher-android:0.1.0")                 // Android
    testImplementation(testFixtures("fr.eloane.kit:kit-adf:0.1.0"))            // ADF synthétiques
}
```

Gradle remplace ces coordonnées par les modules de `amiga-port-kit`, quelle que soit la version
indiquée.

Autre possibilité, sans build composite : `./gradlew publishToMavenLocal` dans la bibliothèque,
puis `mavenLocal()` dans les dépôts du portage (à refaire après chaque modification).

## config_adf.json

À la racine de chaque portage, copié de `ports/template/config_adf.json` (schéma :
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
            "description": "Original Amiga game files"
        }
    }
}
```

- Sans `disks`, tout ADF valide convient (le premier dossier qui en contient est retenu).
- Les critères d'une disquette (`sha256`, `volume`, `bootId`, `files`) doivent tous correspondre ;
  `sha256` accepte plusieurs empreintes (versions, copies).
- `"format": "none"` : jeu sans disquette (le logo s'affiche, puis le jeu démarre).
- `download` n'est qu'un lien : le portage ouvre la page dans le navigateur, il ne télécharge rien.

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

L'activité du jeu récupère ses disquettes avec `PortDisks.get(this)`. Les imports passent par le
sélecteur de fichiers Android et sont copiés dans le stockage de l'application ; le joueur peut
aussi copier ses fichiers dans `Android/data/<paquet>/files/adf`.

## Construire

```
./gradlew build                     # modules Java et tests
./gradlew :demo-android:lintDebug   # vérifie aussi kit-adf et kit-data pour Android 8
```

Les modules Android ne sont inclus que si un SDK est connu (`local.properties` ou `ANDROID_HOME`).
Le logo du studio a une source unique, `branding/logo.webp`, copiée au build vers le desktop et
Android.

Les tests n'utilisent aucune disquette originale : `AdfBuilder` (test fixtures de `kit-adf`)
fabrique des ADF OFS/FFS synthétiques.
