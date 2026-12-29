# amiga-port-kit

*[Version française](README_fr.md)*

API reference (javadoc of every module): [guillaumemonet.github.io/amiga-port-kit](https://guillaumemonet.github.io/amiga-port-kit/),
regenerated with `./gradlew javadocSite` (output in `build/docs/javadoc-site`).

Shared library of the Amiga → Java ports by [Eloane Studio](https://studio.eloane.fr/en/): what
every port used to rewrite on its own, written once.

- **Disk reading**: ADF images (DD and HD), AmigaDOS OFS/FFS with international and directory
  cache modes, subdirectories, links, raw sector and track access for games with a custom loader,
  `.adz` and `.zip` archives, **IPF** images (SPS) decoded to ADF (the IPF stays available through `Adf.ipf()` and the
  import keeps it as is; disks entirely in a custom format are accepted too, their MFM tracks being
  read with `Adf.ipf()`), "Sensi disk" disks (no AmigaDOS).
- **LHA archives** (`-lh0-`, `-lh5-`, CRC checked) for games published as a hard-disk
  installation, as on Aminet (`"files"` format).
- **CD-ROM images** (ISO 9660, Rock Ridge names): `.iso`, or the raw `.bin` track of a bin/cue
  pair (2352-byte MODE1 or MODE2 sectors), alone or in a `.zip`, for Amiga CD and CD32 games
  (`"files"` format).
- **Identification** of a game's data from its `config_adf.json` (sha256, volume name, boot block,
  files present), import of the user's files.
- **Direct download**, only when the player asks for it and only when the rights holders allow it
  (`license` `freeware` or `permission`); otherwise a link to the download page.
- **Start-up**: the studio logo for 1 to 2 s while the data is found and read, a cyan → red
  progress bar at the bottom, then, if data is missing, a screen offering to import it, download
  it or open the download page, with a link to the studio's website. On **desktop** (Swing, before
  the engine opens) and on **Android**.
- **Display and controls**: the game's picture in step with the screen (50 Hz pace), renderings
  (sharp pixels, scanlines, CRT), full screen, keyboard, gamepads and Android touch pad, with an
  **Options** screen in the launcher.
- **2D on the GPU** (optional): sprites, layers and palette pictures drawn with OpenGL, and modern
  effects laid over the original picture (lighting, water, hot air, sparks), which the player turns
  on or off.
- **Sound**: the Amiga's Paula chip, ProTracker, OctaMED and RJP1 music, in step with the game.
- **Two players on the local network** instead of the serial cable: the other player is found automatically.
- **Saved games** in one place per project, on desktop and Android.

No game data is provided: players bring their own files. The ports are never monetized.

| Module | Role | Platform |
|---|---|---|
| `kit-amiga` | depackers (RNC, PowerPacker, Imploder, Crunch-Mania, ByteKiller, StoneCracker, =SB=, TPWM, LZH), hunk executables and IFF ANIM animations | Java 17, Android 8+ |
| `kit-adf` | disk image and LHA archive reading | Java 17, Android 8+ |
| `kit-data` | `config_adf.json`, search, identification, import, download, in-memory disk volume, saved games | Java 17, Android 8+ |
| `kit-display` | settings, 50 Hz pace, shaders, logical pad, touch pad layout | Java 17, Android 8+ |
| `kit-render2d` | 2D on the GPU: textures that survive a lost context, atlas, sprite batch, 2D camera, layers, palette picture, lighting, water, glows and particles | Java 17, Android 8+ |
| `kit-launcher-desktop` | desktop start-up and Options screens | Java 17 (Swing) |
| `kit-display-desktop` | game window: OpenGL, full screen, renderings, keyboard, gamepads | Java 17 (LWJGL 3) |
| `kit-launcher-android` | Android start-up and Options activity | Android 8+ (API 26) |
| `kit-display-android` | game screen: OpenGL ES, renderings, touch pad, gamepads | Android 8+ (API 26) |
| `kit-audio` | sound: mixer, Paula chip (4 channels, LED filter), ProTracker, OctaMED and RJP1 replayers, packed module formats, output in step with the game | Java 17, Android 8+ |
| `kit-audio-desktop` | desktop sound output: OpenAL, Java Sound as a fallback | Java 17 (LWJGL 3) |
| `kit-audio-android` | Android sound output: AudioTrack (native rate, low latency) | Android 8+ (API 26) |
| `kit-net` | two players on the local network instead of the serial cable: automatic multicast search for the master, TCP link | Java 17, Android 8+ |
| `kit-net-android` | permissions and multicast lock for `kit-net` | Android 8+ (API 26) |
| `kit-oracle` | port checking, never shipped in a game: a virtual Amiga (68000 or 68020, CIA, AGA chipset) running the original code to compare pictures (see [`docs/oracle.md`](docs/oracle.md)) | Java 17 |
| `demo-android` | demo application | Android |

## Using it in a port

The library is built locally, next to the ports (`ports/amiga-port-kit`). In the port's
`settings.gradle.kts` (`ports/<name>-java/<name>-java/`), a composite build compiles it on the
fly: a change to the library is picked up by the port's next build, with nothing to publish.

```kotlin
includeBuild("../../amiga-port-kit")
```

```kotlin
dependencies {
    implementation("fr.eloane.kit:kit-launcher-desktop:1.1.1")                 // desktop: start-up
    implementation("fr.eloane.kit:kit-display-desktop:1.1.1")                  // desktop: game window
    implementation("fr.eloane.kit:kit-render2d:1.1.1")                         // 2D on the GPU (sprites, lighting)
    implementation("fr.eloane.kit:kit-display-android:1.1.1")                  // Android (with the launcher)
    implementation("fr.eloane.kit:kit-audio-desktop:1.1.1")                    // desktop: sound (OpenAL)
    implementation("fr.eloane.kit:kit-audio-android:1.1.1")                    // Android: sound (AudioTrack)
    implementation("fr.eloane.kit:kit-net:1.1.1")                              // two players on the local network
    testImplementation(testFixtures("fr.eloane.kit:kit-adf:1.1.1"))            // synthetic ADFs
}
```

Gradle replaces these coordinates with the `amiga-port-kit` modules, whatever the version given.
The port needs Gradle 9.6 or later (required by the Android plugin of the kit).

Alternatively, without a composite build: `./gradlew publishToMavenLocal` in the library, then
`mavenLocal()` in the port's repositories (to redo after each change).

## config_adf.json

At the root of each port, copied from `ports/template/nom-java/config_adf.json` (schema:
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

- Without `disks`, any valid ADF will do (the first folder that contains some is used).
- A disk's criteria (`sha256`, `sps`, `spsDisk`, `volume`, `bootId`, `files`) must all match;
  `sha256` and `sps` accept several values (versions, copies).
- **IPF images** (Software Preservation Society): `sps` is the release number and `spsDisk` the disk
  number (0 for a single-disk game), both written in the file by the SPS. An ADF has neither and
  never matches them; when every required disk has an `sps` criterion, the missing disks screen asks
  for the SPS images and gives their numbers:
  ```json
  { "id": "disk2", "label": "Disk 2", "sps": 9999, "spsDisk": 2 }
  ```
  When the port needs the IPF, prefer `sps` + `spsDisk` as the main criterion, with `sha256` as a
  complement. A disk with no AmigaDOS track at all is accepted: `Adf.tracksOnly()` is true, its
  image is empty, its `sha256` is that of the `.ipf` file, and the game reads its MFM tracks with
  `adf.ipf().get().track(cylinder, head)`.
- `"format": "none"`: game without disks (the logo is shown, then the game starts).
- `"format": "files"`: game installed on hard disk, published as LHA or ZIP archives. `data.files` describes the expected folder:
  ```json
  "files": { "dir": "DemoGame", "required": ["DemoGame.Exe", "Level01.Map"],
             "extract": ["DemoGame/", "Manual/", "Licence.Txt"] }
  ```
  `required` (mandatory): files that must all be in the data folder; `dir`: name of that folder,
  looked for in each search folder, at its root or one level down; `extract`: path prefixes to keep
  from the archives (empty: everything). The player imports the archives (extracted into the
  storage folder, CRC checked) or points to the folder where the game is already installed (kept
  as is, not copied, in `dossiers.txt`). Archives dropped into the storage folder are extracted at
  the next search; an archive already extracted is not downloaded again. The game reads its files
  with `DiskSet.read("Level01.Map")` or directly in `DiskSet.root()`. The LHA decoder (`-lh0-`,
  `-lh5-`, level 0 headers) is `fr.eloane.kit.adf.LhaArchive`.
  A CD game uses the same format: the player imports the CD image (`.iso`, or the `.bin` of a
  bin/cue pair, alone or zipped as in the usual dumps), whose files are extracted like an
  archive's, with their CD paths (`"required": ["DATA/LEVELS.DAT"]`); or points to the folder of a
  mounted CD. The reader is `fr.eloane.kit.adf.IsoImage`.
- `"editions"` (optional): other editions of the game the port accepts, for example the CD32
  next to the floppies. Each is a complete configuration file placed next to `config_adf.json`
  (resources, Android assets) with the same `id`; `"edition"` names it for the player:
  ```json
  { "game": "Demo Game", "id": "demo", "edition": "Floppy disks",
    "editions": ["config_cd.json"], "data": { "format": "ADF", ... } }
  ```
  The launcher looks for each edition in turn and keeps the first one found; the import accepts
  the files of any of them (floppies first, then archives and CD images; a `.cue` is skipped, the
  data is in the `.bin`; on desktop, a folder such as a mounted CD goes to the `"files"`
  editions), and the "not found" screen lists the other accepted editions. The game learns which
  one was found with `PortDisks.edition(context)` on Android, `PortLauncher.launchEdition(...)`
  on desktop, or `PortEditions.scan(...).edition()` (`fr.eloane.kit.data.PortEditions`).
- `"render3d": true` and `"gpu2d": true` (optional, false by default): what the game can draw, so that
  the launcher's Options screen offers the 3D resolution, or the graphics engine, the lighting and
  the effects (see [2D on the GPU](#2d-on-the-gpu-kit-render2d-since-100)).
- `download.url` is the page opened in the browser.
- `download.license`: right to distribute the data — `freeware` (released by the rights holders),
  `permission` (written agreement), `commercial` or `unknown` (default).
- Under the "not found" screen, the launcher always shows a link to the studio's website
  (https://studio.eloane.fr). There is no donation button in the ports.
- `download.sources` (optional): official sources published by the rights holders (for example
  under the GPL, with the data), shown as a link under the description.
- `download.files` (optional): files the launcher downloads itself when the player presses
  "Download" (never without their consent), **only if `license` is `freeware` or `permission`**;
  otherwise only the page is offered. For a commercial game, stick to import and, if needed, a page
  with information or a legal purchase. They are `.adf`, `.adz`, `.ipf` or `.zip` disk files (or archives
  for the `"files"` format); redirects are followed, the downloaded file's `sha256` is checked if
  given, then the result is imported and identified like a manual import. The "Download" button
  then replaces the page button.

## Reading the disks like a folder (`MemoryVolume`)

A game that reads its data with `java.nio.file` (`Files.readAllBytes`, `Files.list`,
`Files.walk`…) can read it **straight from the disks**, without extracting anything:
`fr.eloane.kit.data.vfs.MemoryVolume` mounts the disks in memory, read-only, as a `Path`.

```java
List<Adf> order = List.of(disks.disk("disk3").get(), disks.disk("disk2").get());
Path root = MemoryVolume.mount("game", order,
        (path, data) -> MyDepacker.isPacked(data) ? MyDepacker.unpack(data) : data);
byte[] level = Files.readAllBytes(root.resolve("levels/level_a/map.bin"));
```

- A disk mounted later replaces the files with the same path (an installer's copy order).
- Names are case-insensitive, as under AmigaDOS (`Includes` and `includes` are the same folder);
  listings use the first spelling seen.
- The function, if given, transforms each file once at mount time (unpacking, for instance).
- A volume path has no `java.io.File`: read with `Files.newByteChannel` rather than
  `RandomAccessFile`. Writing throws `ReadOnlyFileSystemException`; `Files.copy` to the real disk
  works (copy-on-write for saves).

## Saved games (`Saves`, since 0.13.0)

`fr.eloane.kit.data.Saves` keeps everything a port saves (games, high scores, progress…) in one
place named after the project, as raw bytes, text or Java objects:

| | Folder |
|---|---|
| Desktop: `Saves.desktop(config)` or `Saves.desktop("demo-game")` | `~/.amiga-ports/<id>/saves` |
| Android: `PortDisks.saves(context)` | `saves`, in the application's private storage |

```java
Saves saves = Saves.desktop(config);
saves.writeBytes("slot1.sav", state);                       // binary, as is
saves.writeText("progress.txt", "level=3");                 // UTF-8 text
saves.writeObject("scores.obj", scores);                    // Serializable object

Optional<byte[]> state = saves.readBytes("slot1.sav");      // empty: nothing saved yet
Scores scores = saves.readObject("scores.obj", Scores.class).orElseGet(Scores::new);
```

- `list()`, `exists`, `modified` and `delete` are enough for a slot menu; a name may contain folders
  (`"slot1/map.bin"`); `path(name)` gives the file to a game that writes it itself.
- A save replaces the previous one in one go: if the game stops half-way, the old one is intact.
- Objects: give the class a fixed `serialVersionUID`, otherwise changing the class makes old saves
  unreadable. For a save meant to last or to be shared, prefer bytes or text. Only classes from the
  package of the expected type (and from the packages listed after it) and common Java types are read
  back, since a save file may come from someone else.
- `-Dport.saves.dir=…` selects another folder on desktop (tests).

## Desktop

```java
public static void main(String[] args) {
    DiskSet disks = PortLauncher.launch();          // config_adf.json: resource or current file
    byte[] level = disks.read("disk2:levels/l1");   // or disks.disk("disk3").get().track(40, 0)
    new Game(disks).run();
}
```

Data is looked for in this order: `-Dport.adf.dir=…`, the `PORT_ADF_DIR` variable,
`~/.amiga-ports/<id>/adf` (where imports go), then `./adf` and `../adf` (the `adf/` folder of the
`ports/<name>-java/` working folder during development). Without a screen, `launch()` throws an
explicit error instead of showing the window.

Demo: `./gradlew :kit-launcher-desktop:demo -Pconfig=path/config_adf.json -Padf=folder/adf`

## Android

`config_adf.json` in `src/main/assets/`, then in the port's manifest:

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
    <meta-data android:name="fr.eloane.kit.GAME_ACTIVITY" android:value="my.game.GameActivity" />
</activity>
```

The game activity extends `GameActivity<T>` (kit-display-android, since 0.9.0), which does
everything that is shared: back to the launcher when disks are missing, data preparation on a
worker thread with a waiting message, "disks unreadable" on error, screen kept on, immersive full
screen, game and sound paused in the background, Back (gesture included, Android 13+) closing
Options or asking before leaving, keyboard and gamepads. The port only provides `prepare` (on the
worker thread), `game` and `geometry`, plus `touchKeys`, `bindKeys`, `ready`, `started` if needed;
a subclass adds the rest (views over the game with `root()`).

```java
public final class MyGameActivity extends GameActivity<Path> {
    protected Path prepare(DiskSet disks, Progress progress) throws Exception {
        return Extractor.install(disks, new File(getFilesDir(), "data").toPath(), progress::step);
    }
    protected Game game(Path data) {
        MyGame game = new MyGame(data);
        game.onQuit(this::quit);
        return game;
    }
    protected Geometry geometry() {
        return Geometry.of(320, 256);
    }
}
```

The disks come from `PortDisks.get(this)` (handed to `prepare`). Imports go through the Android file
picker and are copied into the app's storage; players can also copy their files into
`Android/data/<package>/files/adf`.

Direct download (`download.files`) is only offered if the app declares
`<uses-permission android:name="android.permission.INTERNET" />`: the kit does not add it itself.

## Display and controls

| Android, Amiga 1200 theme (default) | The four console themes |
|---|---|
| ![Amiga 1200 touch pad](docs/screenshots/pad-a1200.png) | ![Amiga 1200, Workbench 1.3, CD32, Copper neon](docs/screenshots/pad-themes.png) |
| **See-through** buttons over a full screen picture | **Options** screen (desktop launcher) |
| ![See-through touch pad](docs/screenshots/pad-glass.png) | ![Options](docs/screenshots/options-desktop.png) |

Since 0.4.0 the kit also shows the game, on desktop and on Android, with the same code for the pace
and the renderings:

- **50 Hz pace** (`FramePacer`): the game steps once every k pictures on a screen near a multiple of
  50 Hz (100, 144, 150 Hz…), otherwise with a fixed pattern counted in pictures (5 steps every 6 at
  60 Hz), and on the clock when the driver does not wait for the screen or with `-D<id>.sync=50`.
- **Renderings** (GLSL shaders shared by OpenGL 2.1 and OpenGL ES 2.0): sharp pixels, smooth,
  scanlines, CRT screen (beam, colour mask, optional curve); whole or fitted scaling, square pixels
  or 4:3.
- **Controls**: one logical pad (`Button`, `Pad`): keyboard, gamepads (GLFW's SDL database on
  desktop, Android's input devices), and on Android a **touch pad** described by the port
  (`TouchKey`: action buttons on the right, small buttons with `TOP_LEFT`/`TOP_RIGHT`), hidden while
  a gamepad is used. Since 0.5.0 it is dressed as a console around the picture: **Amiga 1200**
  (default), **Workbench 1.3**, **CD32**, **Copper neon**, or **see-through** buttons over a full
  screen picture; a fixed D-pad or a floating stick (switch at the top left). The picture takes the
  whole height, at most the width less two bands of half the height for the controls, the same
  space for every game; the small buttons go at the bottom of the bands (left ones under the D-pad,
  right ones under the action buttons).
- **Options in the game**: the touch pad's **Options** button opens the options screen over the
  game, which waits; changes apply at once; Back or B closes it (`GameScreen.onBack()`).
- **Options screen** in both launchers (button on the missing-disks screen, or "Options" / `O`
  during the logo): mode, screen, resolution, window size, rendering, scaling, aspect, pace,
  gamepads, touch pad theme, D-pad or stick, size, opacity and vibration; plus the 3D resolution
  (`render3d` games), or the graphics engine, the lighting and the effects (`gpu2d` games). Saved in `display.properties`
  (`~/.amiga-ports/<id>/` on desktop, the app's storage on Android).

Desktop (`kit-display-desktop`, LWJGL):

```java
KitWindow w = KitWindow.tryOpen("My game", "mygame", Geometry.of(320, 256));  // null without OpenGL 2
w.bind(GLFW_KEY_SPACE, Button.FIRE).onKey((key, scancode, pressed, mods) -> { /* game keys */ });
w.run(game);   // Game: step(Pad) 50 times a second, frame() → Frame(int[] 0xRRGGBB, w, h)
```

F11 or Alt+Enter switch to full screen (a mode at a multiple of 50 Hz when the screen has one), F12
changes the rendering. A game running on its own thread goes through `ThreadedGame`
(`present` / `waitFrame`). For tests, `-Dkit.screenshot=<file.png>` saves picture
`-Dkit.screenshot.after` (300) and closes.

**Mouse** (since 0.6.0): `w.bindMouse(Mouse.LEFT, Button.FIRE)` makes a mouse button hold a pad
button, like a key; `w.mouse()` gives the buttons, the pointer in the game's picture pixels
(`inside()`, `x()`, `y()`, whatever the rendering and the scaling) and the relative motion
(`takeMotion()`, `takeWheel()`, readable from the game's thread); `w.grabMouse(true)` captures the
mouse at the first click (hidden pointer, raw motion, for aiming in 3D games; that click does not
reach the game) until the window loses the focus (Alt+Tab) or `releaseMouse()`;
`w.motionScale()` (since 0.10.0) converts that motion to picture pixels, for a pointer drawn by the
game. On Android
(since 0.7.0), `screen.mouse()` gives the touches on the game's picture as the same `Mouse`: the
position in picture pixels, `LEFT` held while the finger is down, its drags as relative motion.

**3D games** (since 0.7.0): a game that draws its own 3D with OpenGL implements `GlGame`
(`glInit(Gl)`, `scene()`, `render(Gl, width, height, Render3D)`). `Gl` is the subset common to
OpenGL 2.1 and OpenGL ES 2.0, with OpenGL's names: the same code runs on desktop and Android. While
`scene()` is true, the kit binds an off-screen picture with depth at the chosen 3D resolution and
calls `render`; that picture then goes through the chosen rendering (scanlines stay on the Amiga
lines), the scaling and the room left by the touch pad. Otherwise `frame()` is shown, as for 2D
(title screens, menus). The 3D resolution (`Render3D`: `AMIGA`, the Amiga raster (the game's columns, PAL
lines) where the game draws the original chunky look; `LORES`, the game's surface; `HIRES`, twice that; `SCREEN`, the screen's) is in the
Options screen of 3D games (`"render3d": true` in `config_adf.json`), on F10 during the game, and
the game can offer it in its own menus with `settings.render3d(…)`. Demo:
`./gradlew :kit-display-desktop:demo3d`.

**OpenGL 3 profile** (optional, since 1.0.0): a port that wants OpenGL 3.3 Core (desktop) or OpenGL ES 3.0
(Android) asks for it when it opens the display, with `KitWindow.open(…, GlProfile.GL3)` or
`new GameScreen(…, GlProfile.GL3)`; the machines without it get the usual profile (`GlProfile.GL2`).
`GameActivity` opens its screen in the usual profile.
`gl.gl3()` then gives `Gl3` (vertex arrays, instancing, one- and two-channel textures), or null.
Shaders written in GLSL 1.20 run unchanged in both profiles: `gl.program` puts the right header
(`Shaders.vertexHeader` / `fragmentHeader`). In Core, every draw needs a vertex array bound, and
there is no more client-side vertex array nor `GL_LUMINANCE` texture. Checks:
`./gradlew :kit-display-desktop:demo3d -Pgl3` and `./gradlew :kit-display-desktop:shaderCheck`
(every rendering compiled in both profiles on the machine's graphics card).

Android (`kit-display-android`):

```java
screen = new GameScreen(this, game, Geometry.of(320, 256), List.of(
        TouchKey.action(Button.FIRE, "FIRE"),
        TouchKey.top(Button.START, "PAUSE", TouchKey.Place.TOP_RIGHT)));
setContentView(screen.view());
// onPause/onResume → screen.onPause()/onResume(); dispatchKeyEvent → screen.onKey(e);
// dispatchGenericMotionEvent → screen.onMotion(e); commands for the game thread → screen.queue(...)
```

Demos: `./gradlew :kit-display-desktop:demo` (moving test pattern) and the `demo-android` app.

## 2D on the GPU (`kit-render2d`, since 1.0.0)

For a game that draws its 2D with OpenGL (a `GlGame`), in both profiles (`GlProfile.GL2` and
`GL3`), on desktop and Android, with nothing that belongs to a platform:

- `Texture`: keeps its pixels (RGBA, or one byte per pixel read in `.r`), sent to the GPU on first
  use and sent again after a change or a lost context; `GlResources` forgets or frees all of a
  game's resources at once (`forget()` in `glInit`);
- `TextureAtlas`: many pictures in one texture, so that they are drawn without changing texture;
- `SpriteBatch`: textured rectangles drawn in batches (vertex and index buffers, a vertex array in
  OpenGL 3): one draw call as long as the texture and the blending stay the same, up to 16,383
  rectangles; tint, one-byte textures used as masks, alpha or additive blending; no allocation per
  sprite;
- `Camera2D`: the part of the world in view (game pixels, y downwards), zoom, rounding to the game's
  pixel, and the scrolling factor of a parallax layer;
- `SpriteLayers`: sprites added in any order, drawn from the back layer to the front one, each
  layer with its own scrolling;
- `PaletteImage`: a picture as palette machines made it, a colour number per pixel and the colours
  of each line (copper gradients, fades), turned into colours by the GPU, pixel for pixel;
- `Lighting2D`: 2D lighting laid over a picture already drawn, at the level the player chooses:
  `OFF` (the picture as it is), `BASIC` (an ambient light and additive lights, drawn as sprites into a
  light buffer, as many as wanted), `ADVANCED` (relief: normals from the brightness of the picture,
  the direction of the light from the slope of the light buffer), `COMPLETE` (a halo around the
  brightest parts); the bottom rows can be left unlit (a score panel); all on the GPU, in both
  profiles and on OpenGL ES 2, about 0.4 ms a picture at 320 × 216 on a laptop's graphics card;
- `ColorTarget`: an off-screen picture to draw into, then read as a texture;
- `Water2D`: modernised water laid over a picture already drawn: reflection of what is above the
  surface, ripples, caustics and a shining line on the surface; only the pixels the game marks as
  liquid, in the areas it declares (at most 8), change; areas stacked on each other join without a seam;
  it also draws rings in the water where something goes through the surface (`ripple`, at most 16
  at a time) and hot air
  that shimmers over lava or sun-baked ground (`heat`, a mask of strengths), on the pixels that are
  not liquid;
- `GlowSprites`: additive glows (sparks, trails, the lights of the lighting) in one draw call;
- `Sparks2D`: small glowing particles (sparks, drops, embers) that fly, fall and fade, computed on
  the processor without allocation and drawn as glows (at most 1,024); the game moves them at its
  own pace.

```java
private final GlResources resources = new GlResources();
private final SpriteBatch batch = resources.add(new SpriteBatch());
private final SpriteLayers layers = new SpriteLayers(2).scroll(0, 0.5f);   // background at half speed
private final Camera2D camera = new Camera2D(320, 256);
private final float[] matrix = new float[16];

public void glInit(Gl gl) {
    resources.forget();                                                    // new context: everything is sent again
}

public void render(Gl gl, int width, int height, DisplaySettings.Render3D mode) {
    camera.moveTo(scrollX, scrollY);
    layers.add(0, background, 0, 0);                                       // Region: atlas.region(i)
    layers.add(1, hero, heroX, heroY);
    batch.begin(gl, camera.matrix(matrix));
    layers.draw(batch, camera, matrix);
    batch.end();
}
```

A game that can draw its 2D both ways (since 1.0.0) says so (`"gpu2d": true` in `config_adf.json`, and `gpu2d()`
of its `GlGame`): the Options screen then offers the rendering (processor or graphics card,
`DisplaySettings.render2d()`) and, with the graphics card, the lighting (`lighting()`) and the
effects, original or modern (`effects()`); the window
gives the game its live settings (`GlGame.settings`), so that a change during the game applies at
once. A 2D game that goes through OpenGL answers false to `GlGame.threeD()`, so that the 3D
resolution is not offered.

A port checks its own GPU rendering in its tests with `HeadlessGl` (kit-display-desktop): an
OpenGL context of either profile without a visible window, drawing into an off-screen picture read
back pixel by pixel (`HeadlessGl.open(GlProfile.GL3, 320, 200)`, null without OpenGL).

Checks on the machine's graphics card: `./gradlew :kit-display-desktop:render2dCheck` (the palette
picture compared pixel by pixel with the CPU, blending of sprites, the four levels of lighting, the
water and the glows, in both profiles); demo:
`./gradlew :kit-display-desktop:demo2d [-Pgl3] [-Psprites=20000]` (20,320 sprites in 3 draw
calls).

## Sound (`kit-audio`, since 0.8.0)

One `Mixer` per game sums its sources into a 16-bit stereo stream (master volume, soft limiter);
a `Speaker` plays it through OpenAL on desktop (Java Sound if OpenAL does not open,
`-Dkit.audio=openal|javasound|none` to force) and AudioTrack on Android, at the device's own rate.

**The sound follows the game** (since 0.9.0): after each step of its logic, the game calls
`speaker.step()`, which renders the sound of that step and hands it to the output without ever
waiting. Music, sound effects and picture stay together by construction: an effect started during a
step is heard at the start of that step's sound. The `Speaker` measures what is queued in the output
(not only what it wrote) and keeps it near a target: enough never to run dry between two steps (a
60 Hz screen leaves 33 ms between two steps once in six), no more. To hold it, a step's sound is a
few samples longer or shorter (Paula plays at its period: the pitch does not move); the target goes
up if the output runs dry and slowly back down. After a pause or a stall (loading), the output is
emptied and starts again from the target, with no lag left over. A game without steps uses
`speaker.play()`: a thread fills the output by 10 ms blocks.

`-Dkit.audio.debug=true` (Android: `adb shell setprop log.tag.kit-audio DEBUG`) logs the output
every second: target, queue, device latency, underruns, correction, rendering time per step.

- `Paula`: the Amiga's four channels. A block (`play`, or `trigger` without touching the loop) then
  the latched loop (`loop`, endless or a number of times); `ended()` counts the sounds that reached
  their end (the original's audio interrupt). Period (PAL clock / period), volume 0-64, per-channel
  gain (smoothed), channels 0+3 left and 1+2 right with a configurable `crossfeed`, nearest or
  linear reading, A500 "LED" filter. `Ticker`s (a module replayer, a game's sound routine) run during
  the rendering, to the sample. `channel(c).pan(-1..1)` places a channel anywhere (since 0.9.0).
- `ProTracker`: PT2.3 replayer, adapted from pt2-clone (BSD-3, see [THIRD-PARTY.md](THIRD-PARTY.md)) (every effect and its quirks, CIA tempo, E0x drives the LED filter)
  on a `Paula`, `Module` reading the MOD files. `vblank(true)`: PT 1.x replayer called once per
  frame (every Fxx is a speed). `position()` (since 0.14.1): current position in the pattern list, to
  time pictures on the music.
- `OctaMed` (since 0.9.0): MED/OctaMED replayer (MMD0 to MMD3, 8-bit samples, first four tracks),
  written from the public MMD format and the behaviour noted on the original replayer, without
  reusing its code: PAL CIA timer, arpeggio order, vibrato and tremolo depths, hold/decay, hex or decimal volumes.
- `Rjp1` (since 0.10.0): RJP1 replayer (Richard Joseph's format: `.sng`
  score + `.ins` samples, read by `Rjp1Song`), written from a description of the format and
  behaviour made by studying the original replayer (disassembly included), without reusing its code: one step per frame, envelopes, vibrato and tremolo
  tables, 16.16 glide, per-channel fade volumes, the note starting one frame after its step as on the
  Amiga, and sound effects played as patterns of the song by a second set of registers
  (`sound(channel, pattern)`) while the music of that channel goes on silently.
- The replayers share `Replayer`: `start`, `stop`, `volume`, `fadeOut`, `loops`, `ledFilter`. The
  channels are shared with the game's sound effects as on the Amiga: `effect(channel, ...)` borrows a
  channel for one sound, the music takes it back at its next note.
- `fr.eloane.kit.audio.formats` (since 0.9.0): packed modules turned into ProTracker modules
  (`toMod`) or straight into a `Module`: `P60` (The Player 6.0), `P61` (The Player 6.1A),
  `NoisePacker`, `TrackerPacker3`. Checked byte for byte against the ports' former
  converters on real files.
- `PaulaRegisters` (since 0.9.0): the Amiga's audio registers (AUDxLC/LEN/PER/VOL, DMACON) in front of
  a `Paula`, for ports that emulate the 68000; the samples are read in the game's chip memory, each
  block start raises the channel's interrupt (`interrupts()`).
- Pause: `Game.paused(boolean)` (kit-display) is called when the window is minimised, the Android
  application goes to the background or the Options screen opens; the game calls `speaker.pause`.
  `Game.pace` gives the speaker the rough pace of the steps (`speaker.pace`); the real one is measured.
- Speed: each channel is rendered in one go over the block (step computed when the period changes,
  silent channels skipped, gain ramped over the block), the LED filter runs only when it is on, the
  limiter has no `tanh`, nothing is allocated while rendering.

```java
Speaker speaker = DesktopAudio.open();           // Android: AndroidAudio.open(); the device's rate
Paula paula = speaker.mixer().paula();
ProTracker music = ProTracker.of(modBytes, paula);
music.start();
...
// in Game.step, after the game's logic:
music.effect(2, sample, 0, sample.length, 428, 64);
speaker.step();
...
speaker.close();
```

`./gradlew :kit-audio-desktop:listen -Pmod=<file.mod>` plays a module through the kit's output.

## Two players on the network (`kit-net`, since 1.1.0)

Replaces the serial cable between two Amigas. The player who picks "master" waits; the other one finds
them automatically on the local network (multicast question on every network card, direct answer from
the master), then everything goes through a TCP link: nothing lost, nothing out of order.

```java
LanGame lan = new LanGame("ab3d2-tkg", 1);         // the game, and the version of what it exchanges

PendingLink pending = lan.host("Alice");           // master (player 1)
PendingLink pending = lan.join("Bob");             // client (player 2): the first master to answer

SerialLink link = pending.poll();                  // every menu frame; null: nobody yet
int[] his = link.exchange(mine);                   // every game frame: a single packet
link.close();                                      // the other player is told
```

- **Three ways to use it**, depending on the original game: `exchange(words)`, the once-per-frame
  rendezvous (Alien Breed 3D); `send(byte)`, `available()` and `receive()`, like the serial port (Gloom, one
  joystick byte per frame); `send(bytes)` and `receive(n)` for packets without a rendezvous (Fears).
- **Group your data**: each send leaves at once, as one packet. Waiting for an answer to every byte, as in
  1996, costs one round trip per byte, 44 per frame for Alien Breed 3D II: unplayable over Wi-Fi.
- **End of the game**: every wait ends with a `LinkException` whose `reason()` says what to show:
  `PEER_LEFT` (gone), `PEER_LOST` (no news for 5 s, `setSilenceTimeout`), `TIMEOUT` (`setReadTimeout`, no
  limit by default)… A pause or a loading screen does not cut the link.
- **Versions**: two different exchange versions are refused (`INCOMPATIBLE`) instead of drifting out of
  step. A menu that calls `poll()` knows it from `pending.incompatible()`, true for the master and the client
  alike as soon as another version of the same game is seen; the search goes on. A separate mode takes another game name (`"ab3d2-tkg/coop"`).
- **Choosing an opponent**: `lan.search(Duration.ofSeconds(1))` lists the masters. If the network blocks the
  search (VPN, guest Wi-Fi): `lan.join("Bob", "192.168.1.20", LanGame.PORT)`.
- **Firewall**: the first time, Windows may ask on the master's side whether to allow the game (port 26442, UDP
  and TCP). The link is not encrypted: trusted networks only.
- **Android**: add `kit-net-android` and hold a `MulticastHold` while the master waits. Send and wait off the
  UI thread. An application targeting Android 17 (API 37) must also declare and request
  [`ACCESS_LOCAL_NETWORK`](https://developer.android.com/privacy-and-security/local-network-permission).

Trying it between two machines: `./gradlew :kit-net:linkCheck -Prole=master`, then `-Prole=client` on the other.

## Depackers (`kit-amiga`)

The games' packing formats, in pure Java, checked byte for byte against the ports' former
decoders on their real disks. Full reference (formats, signatures, calls, pitfalls, tests),
in French: [docs/depack.md](docs/depack.md).

```java
byte[] data = Depack.unpack(file);              // RNC, PP20, Imploder, CrM!/CrM2, =SB=, S404, TPWM; else unchanged
byte[] block = ByteKiller.unpack(packed);       // formats without a signature: direct call
HunkFile exe = HunkFile.read(bytes);            // hunk executable, relocated image with exe.image(bases)
```

- A single exception, `DepackException` (unchecked), for any truncated or damaged file.
- =SB= is LHA `-lh6-`: a single `Lzh` decoder, also used by `LhaArchive`.
- `fr.eloane.kit.amiga.iff.IffAnim` (since 0.14.0): IFF ANIM animations (first ILBM picture, raw or
  ByteRun1, then "op 5" deltas), decoded to separate bitplanes.
- `PackFixtures` (test fixtures) builds synthetic packed data for the ports' tests.

## Pictures without AWT (`fr.eloane.kit.display.image`, since 0.8.0)

For games written with Java2D that should also run on Android, `kit-display` has a small
replacement that only needs `java.base`:

- `Picture`: an ARGB picture (or indexed, with its palette and transparent entry), opaque like
  `TYPE_INT_RGB` or with alpha; `pixels()` gives the array, `getRGB`, `setRGB`, `getSubimage`.
- `Painter`: the part of `Graphics2D` the ports use: colour and global alpha, `fillRect`,
  `drawRect`, `drawImage` (copy, stretched, or part of a picture), clipping, translation, and
  `drawString` with a small built-in 3×5 font (debug texts).
- `Png`: reads every PNG (all colour types and depths, palette and `tRNS`, interlaced) and writes
  RGB, RGBA, indexed or grey PNGs.

```java
Picture screen = new Picture(320, 256, true);
Painter g = screen.createGraphics();
g.drawImage(Png.read(path), 0, 0);
Png.write(screen, Path.of("shot.png"));
```

## Integrating the kit into a port

1. `config_adf.json` at the root of the port's repository, with the `sha256` of the expected disks
   and, only if the rights holders have released the data, `download.license` (`freeware` or
   `permission`) and `download.files`.
2. Desktop: `includeBuild("../../amiga-port-kit")` in `settings.gradle(.kts)`, the
   `fr.eloane.kit:kit-launcher-desktop:1.1.1` dependency, and `config_adf.json` copied into the
   resources: `tasks.named('processResources') { from('config_adf.json') }`. `main` calls
   `PortLauncher.launch(...)` before opening the game window.
3. Android: `includeBuild` to the kit, the `fr.eloane.kit:kit-display-android:1.1.1` dependency,
   `config_adf.json` copied into the assets, `PortLauncherActivity` as the launcher activity (the
   game activity is no longer exported) and `PortDisks.get(this)` in the game. For the assets, in
   Groovy:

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
4. Display: `KitWindow` on desktop and `GameScreen` on Android, with a `Game` shared by both in the
   port's platform-free code.
5. Remove the port's code that the kit replaces (disk dialogs, import, download, window, pace,
   touch controls).

## Building

```
./gradlew build                     # Java modules and tests
./gradlew :demo-android:lintDebug   # also checks kit-adf, kit-data, kit-display and kit-net for Android 8
```

The Android modules are only included if an SDK is known (`local.properties` or `ANDROID_HOME`).
The studio logo has a single source, `branding/logo.webp`, copied at build time to desktop and
Android.

The tests use no original disk: `AdfBuilder` and `LhaFixtures` (test fixtures of `kit-adf`) build
synthetic OFS/FFS ADFs and LHA archives, `IsoFixtures` synthetic CD images. To check the LHA decoder against a real archive:
`./gradlew :kit-adf:test -Dkit.lha=<archive.lha> -Dkit.lha.data=<extracted folder>`; the CD reader
against a real image: `-Dkit.iso=<image.bin> -Dkit.iso.data=<extracted folder>`.
To compare the depackers with the former decoders on the local corpus (never committed):
`./gradlew :kit-amiga:test :kit-adf:test -Dkit.depack.corpus=<folder>` (see [docs/depack.md](docs/depack.md)).

## License

[MIT](LICENSE). Classes adapted from other projects are listed, with their notices, in
[THIRD-PARTY.md](THIRD-PARTY.md). The Eloane Studio name and logo are not covered: see
[branding/LICENSE.md](branding/LICENSE.md).

Amiga, Workbench, CD32 and the other names quoted are trademarks of their respective owners; this
project is not affiliated with them.
