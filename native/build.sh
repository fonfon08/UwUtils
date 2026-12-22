#!/usr/bin/env bash
# Cross-builds UwUtilsInjector.exe (single file; DLL embedded as RCDATA).
# The DLL embeds UwUtilsClient.jar and the PayloadLoader bootstrap classes.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "$ROOT/.." && pwd)"
TOOLCHAIN="${MINGW_TOOLCHAIN:-/home/fonfon/toolchain/llvm-mingw/bin}"
TARGET="${MINGW_TARGET:-x86_64-w64-mingw32}"
CC="$TOOLCHAIN/${TARGET}-gcc"
WINDRES="$TOOLCHAIN/${TARGET}-windres"
OBJDUMP="$TOOLCHAIN/${TARGET}-objdump"
JAVAC="${JAVAC:-/usr/lib/jvm/java-8-openjdk/bin/javac}"
PAYLOAD_JAR="${PAYLOAD_JAR:-$PROJECT_ROOT/build/libs/UwUtilsClient.jar}"
OUT="${OUT:-$ROOT/build/win-x64}"
GEN="$ROOT/build/generated"
PAYLOAD_CLASSES="$GEN/payload-classes"

if [[ ! -x "$CC" ]]; then
    echo "missing cross compiler: $CC" >&2
    exit 1
fi
if [[ ! -x "$WINDRES" ]]; then
    echo "missing windres: $WINDRES" >&2
    exit 1
fi
if [[ ! -x "$JAVAC" ]]; then
    echo "missing Java 8 javac: $JAVAC" >&2
    exit 1
fi
if [[ ! -f "$PAYLOAD_JAR" ]]; then
    echo "missing payload jar (run the Gradle build first): $PAYLOAD_JAR" >&2
    exit 1
fi

mkdir -p "$OUT" "$GEN" "$PAYLOAD_CLASSES"
ABS_JAR="$(cd "$(dirname "$PAYLOAD_JAR")" && pwd)/$(basename "$PAYLOAD_JAR")"

rm -f "$PAYLOAD_CLASSES"/*.class
"$JAVAC" -source 8 -target 8 -encoding UTF-8 -d "$PAYLOAD_CLASSES" \
    "$ROOT/payload/PayloadLoader.java"

DESC_DIR="$PAYLOAD_CLASSES"
D='$'
sed \
    -e "s|@UWUTILS_PAYLOAD_JAR@|$ABS_JAR|g" \
    -e "s|@PAYLOAD_LOADER_CLASS@|$DESC_DIR/PayloadLoader.class|g" \
    -e "s|@PAYLOAD_MEMORY_LOADER_CLASS@|$DESC_DIR/PayloadLoader${D}MemoryLoader.class|g" \
    -e "s|@PAYLOAD_STREAM_HANDLER_CLASS@|$DESC_DIR/PayloadLoader${D}MemoryURLStreamHandler.class|g" \
    -e "s|@PAYLOAD_CONNECTION_CLASS@|$DESC_DIR/PayloadLoader${D}MemoryURLConnection.class|g" \
    "$ROOT/payload.rc.in" > "$GEN/payload.rc"
"$WINDRES" -i "$GEN/payload.rc" -o "$GEN/payload.o" -O coff

CFLAGS=(
    -std=gnu11 -O2 -Wall -Wextra -Werror
    -DUNICODE -D_UNICODE -D_WIN32_WINNT=0x0601 -DWINVER=0x0601
    -I"$ROOT/include"
)

"$CC" "${CFLAGS[@]}" -shared -o "$OUT/UwUtilsNative.dll" \
    "$ROOT/dllmain.c" "$ROOT/native_bridge.c" "$GEN/payload.o" \
    -static-libgcc -Wl,--no-insert-timestamp

ABS_DLL="$(cd "$OUT" && pwd)/UwUtilsNative.dll"
sed "s|@UWUTILS_NATIVE_DLL@|$ABS_DLL|g" "$ROOT/injector.rc.in" > "$GEN/injector.rc"
"$WINDRES" -i "$GEN/injector.rc" -o "$GEN/injector.o" -O coff

"$CC" "${CFLAGS[@]}" -municode -o "$OUT/UwUtilsInjector.exe" \
    "$ROOT/injector.c" "$GEN/injector.o" \
    -static-libgcc -Wl,--no-insert-timestamp

if [[ -x "$OBJDUMP" ]]; then
    "$OBJDUMP" -p "$OUT/UwUtilsNative.dll" | grep -E 'DLL Name|Name:' | head -20
    "$OBJDUMP" -h "$OUT/UwUtilsNative.dll" | grep -E '\.text|\.rdata|\.data|\.reloc|\.refptr|\.pdata' || true
fi
ls -la "$OUT"
