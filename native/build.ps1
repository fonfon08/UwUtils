# Cross-builds UwUtilsInjector.exe (single file; DLL embedded as RCDATA).
# The DLL embeds UwUtilsClient.jar and the PayloadLoader bootstrap classes.
# Windows port of build.sh: javac (JDK 8) -> windres -> clang/gcc (llvm-mingw).
$ErrorActionPreference = 'Stop'

$Root        = Split-Path -Parent $MyInvocation.MyCommand.Path
$ProjectRoot = Split-Path -Parent $Root
$Toolchain   = if ($env:MINGW_TOOLCHAIN) { $env:MINGW_TOOLCHAIN } else { 'C:\tools\llvm-mingw\llvm-mingw-20261215-ucrt-x86_64\bin' }
$Target      = if ($env:MINGW_TARGET)    { $env:MINGW_TARGET }    else { 'x86_64-w64-mingw32' }
$CC          = Join-Path $Toolchain "$Target-gcc.exe"
$WINDRES     = Join-Path $Toolchain "$Target-windres.exe"
$JAVAC       = if ($env:JAVAC) { $env:JAVAC } else { 'C:\tools\jdk8\jdk8u514-b01\bin\javac.exe' }
$PayloadJar  = if ($env:PAYLOAD_JAR) { $env:PAYLOAD_JAR } else { Join-Path $ProjectRoot 'build\libs\UwUtilsClient.jar' }
$Out         = if ($env:OUT) { $env:OUT } else { Join-Path $Root 'build\win-x64' }
$Gen         = Join-Path $Root 'build\generated'
$PayloadCls  = Join-Path $Gen 'payload-classes'

foreach ($tool in @($CC, $WINDRES, $JAVAC)) {
    if (-not (Test-Path $tool)) { throw "missing tool: $tool" }
}
if (-not (Test-Path $PayloadJar)) {
    throw "missing payload jar (run the Gradle build first): $PayloadJar"
}

New-Item -ItemType Directory -Force -Path $Out, $Gen, $PayloadCls | Out-Null
$AbsJar = (Resolve-Path $PayloadJar).Path -replace '\\', '/'

# Fresh payload classes so a stale build never ships.
Get-ChildItem $PayloadCls -Filter '*.class' -Recurse -ErrorAction SilentlyContinue | Remove-Item -Force
& $JAVAC -source 8 -target 8 -encoding UTF-8 -d $PayloadCls (Join-Path $Root 'payload\PayloadLoader.java')
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

$DescDir = $PayloadCls -replace '\\', '/'
$payloadRc = @"
421 RCDATA "$AbsJar"
422 RCDATA "$DescDir/PayloadLoader.class"
423 RCDATA "$DescDir/PayloadLoader`$MemoryLoader.class"
424 RCDATA "$DescDir/PayloadLoader`$MemoryURLStreamHandler.class"
425 RCDATA "$DescDir/PayloadLoader`$MemoryURLConnection.class"
"@
$payloadRcPath = Join-Path $Gen 'payload.rc'
[IO.File]::WriteAllText($payloadRcPath, $payloadRc, [Text.Encoding]::ASCII)

& $WINDRES -i $payloadRcPath -o (Join-Path $Gen 'payload.o') -O coff
if ($LASTEXITCODE -ne 0) { throw "windres payload failed" }

$CFlags = @(
    '-std=gnu11', '-O2', '-Wall', '-Wextra', '-Werror',
    '-DUNICODE', '-D_UNICODE', '-D_WIN32_WINNT=0x0601', '-DWINVER=0x0601',
    "-I$Root/include"
)

& $CC @CFlags -shared -o (Join-Path $Out 'UwUtilsNative.dll') `
    (Join-Path $Root 'dllmain.c') (Join-Path $Root 'native_bridge.c') (Join-Path $Gen 'payload.o') `
    -static-libgcc '-Wl,--no-insert-timestamp'
if ($LASTEXITCODE -ne 0) { throw "native dll build failed" }

$AbsDll = ((Resolve-Path (Join-Path $Out 'UwUtilsNative.dll')).Path) -replace '\\', '/'
$injectorRcPath = Join-Path $Gen 'injector.rc'
[IO.File]::WriteAllText($injectorRcPath, "426 RCDATA `"$AbsDll`"`r`n", [Text.Encoding]::ASCII)

& $WINDRES -i $injectorRcPath -o (Join-Path $Gen 'injector.o') -O coff
if ($LASTEXITCODE -ne 0) { throw "windres injector failed" }

& $CC @CFlags -municode -o (Join-Path $Out 'UwUtilsInjector.exe') `
    (Join-Path $Root 'injector.c') (Join-Path $Gen 'injector.o') `
    -static-libgcc '-Wl,--no-insert-timestamp'
if ($LASTEXITCODE -ne 0) { throw "injector build failed" }

Get-ChildItem $Out | Select-Object Name, Length
