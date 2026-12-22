# UwUtils

```text
| |      | | _|_ o |  _ 
|_| \/\/ |_|  |_| | | _>
```

**made by fonfon with much <3**

UwUtils is a Minecraft **1.8.9** utility client with a legit-only module set, a square single-panel ClickGUI drawn in Silkscreen, and a TUI injector that works on Forge, Lunar Client, CMPack and OneClient.

No login. No key system. Inject and play.

---

## Highlights

- **ClickGUI** - `INSERT`. One square panel, category rail on the left, search, inline accordion settings, `made by fonfon` in the intro.
- **AntiCheat** — legit detection module that flags suspicious players (reach, velocity, killaura, aim snap, timer, fastplace, autoclicker).
- **Overlays** — HUD, Stats Overlay, Scoreboard, Watermark, Keystrokes, Target HUD, Armor Status, Spotify HUD with synced lyrics, Damage Tags, Trails.
- **Utilities** — Hotbar Organizer: per-slot item/category rules that keep your hotbar sorted. Target HUD follows who you aim at, hit or who hit you. Spotify HUD reads the Windows media session and highlights the current LRCLIB lyric line. Trails draws fading ribbons behind players.
- **Injection** — `UwUtilsInjector.exe` is a single native binary with a centered TUI: process list, client badge (`FORGE`, `LUNAR`, `CMPACK`, `ONECLIENT`), one key to inject.
- **No client lock-in** — one jar, works across stock Forge 1.8.9 and the popular 1.8.9 clients.

## Modules

| Category | Modules |
|---|---|
| Movement | Sprint |
| World | Weather |
| Player | Hotbar Organizer |
| Render | HUD, Scoreboard, Stats Overlay, Damage Tags, TargetHUD, Spotify, Trails, Armor Status, AntiShuffle, Extend Camera, Extra Bobbing, Fall View, NoCameraClip, NoHurtCam |
| Other | AntiCheat, Hit Particles, Latency Alerts |
| Client | Command Line, Chat Commands, Gui, Settings |
| Profiles | Manager |

## Usage

1. Grab `UwUtilsInjector.exe` and `UwUtilsClient.jar` from `native/build/win-x64/` (build them yourself below, or use a release).
2. Start your 1.8.9 game (Forge, Lunar Client, CMPack or OneClient).
3. Run `UwUtilsInjector.exe` — it lists running game processes with the detected client badge.
4. Press the inject key on the target process.
5. In game, press `INSERT` to open the ClickGUI; press it again to close.

## Building

Requirements: JDK 8 (or JDK 17 with a Java 8 toolchain), Gradle 8.x.

### Client jar

```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk1.8.0_xxx"
gradle build
```

Output: `build/libs/UwUtilsClient.jar`.

### Injector (Windows x64)

Requires LLVM MinGW (`x86_64-w64-mingw32-gcc`), JDK 8 `javac` and `windres`.

```powershell
powershell -ExecutionPolicy Bypass -File native\build.ps1
```

Output: `native\build\win-x64\UwUtilsInjector.exe` (the client jar is embedded inside the executable).

## Project layout

```text
src/main/java/xyz/uwutils/
  gui/uw/          ClickGUI panel, Silkscreen renderer, settings rows
  module/          module system, categories, settings
  runtime/         runtime transformer, mappings, bootstrap, hooks
  gui/moon/        HUD editors, login-free panels, font handling
native/            injector TUI (C), payload loader (Java), DLL
```

---

made by fonfon with much <3
