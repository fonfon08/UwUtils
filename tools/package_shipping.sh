#!/usr/bin/env bash
# Builds the shipping zip: the self-contained injector exe and README.
# Run after `gradle remapJar` and `native/build.sh`.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
VERSION="1.0.0"
EXE="$ROOT/native/build/win-x64/UwUtilsInjector.exe"
DIST="$ROOT/dist"
README="$DIST/README.txt"
ZIP="$DIST/UwUtilsClient-$VERSION-win-x64.zip"

if [[ ! -f "$EXE" ]]; then
    echo "missing artifact: $EXE" >&2
    exit 1
fi

mkdir -p "$DIST"
cat > "$README" <<'README_EOF'
UwUtils Client 1.0.0 — Windows x64 / Forge 1.8.9 (incl. Lunar Client)

Contents
  UwUtilsInjector.exe   Self-contained injector: native bootstrap and client
                          payload are embedded as resources and mapped directly
                          into the running game JVM. No DLL, JAR, temp file or
                          log file is extracted or written to disk.

Usage
  1. Start Minecraft Forge 1.8.9 or Lunar Client and wait for the game window.
  2. Run UwUtilsInjector.exe. The selector refreshes live and lists visible
     Minecraft/Lunar game windows whose process has jvm.dll loaded.
  3. Pick the window with Up/Down and press Enter (or pass the game PID as the
     sole argument). The injector maps the embedded image into that process.
  4. Open the menu as usual (INSERT) in game or on the UwUtils main menu
     and sign in with your UwUtils account. Accounts are issued only on the
     UwUtils server.

Account, HWID and saved data
  Sign-in uses a challenge-response (PBKDF2-HMAC-SHA256 + HMAC-SHA256) over a
  certificate-pinned TLS connection; the password never leaves the machine.
  Each account is bound to the machine HWID and sessions live in memory only.
  Client settings, profiles, scripts and script config are stored server-side
  and pulled on sign-in. Nothing is written to the local disk.

First-time onboarding
  The first time the menu opens for an account, a short intro and four-step
  tutorial walk through the rail, module columns, search and configs. The
  completion flag is stored on the server, so it appears once per account.

Lunar Client 1.8.9
  The native bootstrap locates the game class loader by the client thread's
  context loader first (Lunar's named runtime), then Minecraft classes, then a
  net.minecraft loader, then a Lunar loader, and the payload classes are
  defined from memory parented to that loader. Before any class is defined the
  bootstrap fingerprints the running Minecraft namespace: Forge runs SRG member
  names, vanilla runs the original Notch names, and Lunar Client 1.8.9 runs
  MCP/named members on net.minecraft classes. The embedded 1.8.9 mapping table
  (class, member, override and string rows with both Notch and MCP columns)
  rewrites the payload from SRG to the detected namespace in memory, and the
  runtime transformer converts each game class to SRG before patching and back
  after, so the same payload and hooks run on Forge, vanilla and Lunar.

Main-menu injection
  Injection works both in game and at the main menu. Targets already loaded
  when the client boots (Minecraft, EntityRenderer, GuiScreen, ...) are
  redefined immediately. Targets that only load when joining a world (World,
  NetHandlerPlayClient, EntityPlayerSP, ...) are queued and patched by a
  persistent JVMTI ClassFileLoadHook the first time they are loaded, so
  injecting on the title screen still arms every hook before multiplayer
  starts. All runtime HUD and render handlers are null-safe while no player or
  world exists. On injection at the title screen the vanilla main menu is
  swapped for the UwUtils menu immediately, and INSERT opens the sign-in /
  client menu from there; closing the client menu returns to the main menu.

Notes
  - Run the game with a 64-bit Java runtime (required).
  - The injector aborts if the target is not x64.
  - Diagnostics are emitted through OutputDebugString (native) and stderr
    (runtime); use DebugView or a console for troubleshooting.
  - If the game was already injected in the same process, the duplicate
    bootstrap is skipped safely.
README_EOF

rm -f "$ZIP"
zip -q -9 -j "$ZIP" "$EXE" "$README"
unzip -l "$ZIP"
sha256sum "$ZIP"
