# Builds the online-music extension as a standalone dex (0.11.0, Kotlin).
#
# The extension is Kotlin source compiled against the host app's contract files
# (OnlineBridge.kt / OnlineTrack.kt). kotlin-stdlib is NOT bundled: the watch app
# already ships it, so the extension dex only contains com.fangcun.music.onlineext.
#
# Output:
#   build/out/online-ext-v1.dex
#   build/manifest-fragment.json  (paste into docs/extensions/online.json)

param(
    [string]$Version = "1",
    [string]$Jdk = "",
    [string]$AndroidSdk = "",
    [string]$AndroidJar = "",
    [string]$GradleHome = "",
    [string]$D8 = ""
)

$ErrorActionPreference = "Stop"
$root = $PSScriptRoot
$repo = Split-Path -Parent $root
$buildDir = Join-Path $root "build"
$classesDir = Join-Path $buildDir "classes"
$outDir = Join-Path $buildDir "out"

# --- locate JDK -------------------------------------------------------------
if (-not $Jdk) { $Jdk = $env:JAVA_HOME }
if (-not $Jdk -or -not (Test-Path (Join-Path $Jdk "bin\javac.exe"))) {
    $Jdk = "D:\DevTools\jdk\jdk-21"
}
$java = Join-Path $Jdk "bin\java.exe"
if (-not (Test-Path $java)) {
    throw "java not found. Pass -Jdk <path to JDK>."
}

# --- locate Android SDK / platform jar / d8 ---------------------------------
if (-not $AndroidSdk) { $AndroidSdk = $env:ANDROID_HOME }
if (-not $AndroidSdk) { $AndroidSdk = "D:\DevTools\android\android-sdk" }

if (-not $AndroidJar) {
    $platforms = Get-ChildItem -Path (Join-Path $AndroidSdk "platforms") -Directory -ErrorAction SilentlyContinue |
        Sort-Object Name -Descending
    foreach ($p in $platforms) {
        $candidate = Join-Path $p.FullName "android.jar"
        if (Test-Path $candidate) { $AndroidJar = $candidate; break }
    }
}
if (-not $AndroidJar -or -not (Test-Path $AndroidJar)) {
    throw "android.jar not found. Pass -AndroidJar <path to android.jar>."
}

if (-not $D8) {
    $buildTools = Get-ChildItem -Path (Join-Path $AndroidSdk "build-tools") -Directory -ErrorAction SilentlyContinue |
        Sort-Object Name -Descending
    foreach ($b in $buildTools) {
        $candidate = Join-Path $b.FullName "d8.bat"
        if (Test-Path $candidate) { $D8 = $candidate; break }
    }
}
if (-not $D8 -or -not (Test-Path $D8)) {
    throw "d8 not found. Pass -D8 <path to d8.bat>."
}

# --- locate Kotlin compiler + stdlib from the Gradle cache ------------------
if (-not $GradleHome) { $GradleHome = $env:GRADLE_USER_HOME }
if (-not $GradleHome) { $GradleHome = "D:\DevTools\caches\gradle-home" }

$kotlinBase = Join-Path $GradleHome "caches\modules-2\files-2.1\org.jetbrains.kotlin"
if (-not (Test-Path $kotlinBase)) {
    throw "Kotlin cache not found under $kotlinBase"
}

# 优先使用与 app 相同的 Kotlin 版本（R8/d8 对过新的 metadata 版本只告警）
$preferredKotlin = "2.2.10"
$compilerCandidates = Get-ChildItem -Path (Join-Path $kotlinBase "kotlin-compiler-embeddable") -Recurse -Filter "kotlin-compiler-embeddable-*.jar" -ErrorAction SilentlyContinue |
    Where-Object { $_.Name -notmatch 'sources|javadoc' }
$compiler = $compilerCandidates |
    Where-Object { $_.Name -eq "kotlin-compiler-embeddable-$preferredKotlin.jar" } |
    Select-Object -First 1
if (-not $compiler) {
    $compiler = $compilerCandidates | Sort-Object Name -Descending | Select-Object -First 1
}
if (-not $compiler) { throw "kotlin-compiler-embeddable not found under Gradle cache" }
$kotlinVersion = $compiler.Name -replace '^kotlin-compiler-embeddable-', '' -replace '\.jar$', ''

function Find-KotlinJar([string]$artifact) {
    $dir = Join-Path $kotlinBase $artifact
    if (-not (Test-Path $dir)) { return $null }
    $found = Get-ChildItem -Path $dir -Recurse -Filter "$artifact-$kotlinVersion.jar" -ErrorAction SilentlyContinue |
        Select-Object -First 1
    if (-not $found) {
        $found = Get-ChildItem -Path $dir -Recurse -Filter "$artifact-*.jar" -ErrorAction SilentlyContinue |
            Where-Object { $_.Name -notmatch 'sources|javadoc' } |
            Sort-Object Name -Descending | Select-Object -First 1
    }
    if ($found) { return $found.FullName }
    return $null
}

$compilerJars = @()
foreach ($artifact in @('kotlin-compiler-embeddable', 'kotlin-stdlib', 'kotlin-reflect', 'kotlin-script-runtime', 'kotlin-daemon-embeddable')) {
    $jar = Find-KotlinJar $artifact
    if ($jar) { $compilerJars += $jar }
}

# kotlin-compiler-embeddable needs coroutines + jetbrains annotations at runtime
$kotlinxBase = Join-Path $GradleHome "caches\modules-2\files-2.1\org.jetbrains.kotlinx"
if (Test-Path $kotlinxBase) {
    $coroutines = Get-ChildItem -Path $kotlinxBase -Recurse -Filter "kotlinx-coroutines-core-jvm-*.jar" -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -notmatch 'sources|javadoc' } |
        Sort-Object Name -Descending | Select-Object -First 1
    if ($coroutines) { $compilerJars += $coroutines.FullName }
}
$annotationsBase = Join-Path $GradleHome "caches\modules-2\files-2.1\org.jetbrains\annotations"
if (Test-Path $annotationsBase) {
    $annotations = Get-ChildItem -Path $annotationsBase -Recurse -Filter "annotations-*.jar" -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -notmatch 'sources|javadoc' } |
        Sort-Object Name -Descending | Select-Object -First 1
    if ($annotations) { $compilerJars += $annotations.FullName }
}
$stdlibJar = Find-KotlinJar "kotlin-stdlib"
if (-not $stdlibJar) { throw "kotlin-stdlib not found under Gradle cache" }

# --- clean ------------------------------------------------------------------
if (Test-Path $buildDir) { Remove-Item $buildDir -Recurse -Force }
New-Item -ItemType Directory -Path $classesDir -Force | Out-Null
New-Item -ItemType Directory -Path $outDir -Force | Out-Null

# --- compile (extension sources + host contract sources) --------------------
$sources = @()
$sources += (Get-ChildItem -Path (Join-Path $root "src") -Recurse -Filter *.kt | ForEach-Object { $_.FullName })
$sources += (Join-Path $repo "app\src\main\java\com\fangcun\music\data\online\OnlineBridge.kt")
$sources += (Join-Path $repo "app\src\main\java\com\fangcun\music\data\online\OnlineTrack.kt")

& $java -cp ($compilerJars -join ';') org.jetbrains.kotlin.cli.jvm.K2JVMCompiler `
    -no-stdlib -no-reflect -jvm-target 1.8 -nowarn `
    -classpath "$AndroidJar;$stdlibJar" `
    -d $classesDir @sources
if ($LASTEXITCODE -ne 0) {
    throw "kotlinc failed with exit code $LASTEXITCODE"
}

# --- dex (only the extension package; host contracts stay out) --------------
# 新版 d8 不再接受目录输入，先把扩展包打成 jar 再转 dex
$extClasses = Join-Path $classesDir "com\fangcun\music\onlineext"
$contractClasses = Join-Path $classesDir "com\fangcun\music\data\online"
$extJar = Join-Path $buildDir "onlineext.jar"
$contractJar = Join-Path $buildDir "contracts.jar"
$env:JAVA_HOME = $Jdk
Push-Location $classesDir
try {
    & (Join-Path $Jdk "bin\jar.exe") cf $extJar "com/fangcun/music/onlineext"
    if ($LASTEXITCODE -ne 0) { throw "jar failed with exit code $LASTEXITCODE" }
    & (Join-Path $Jdk "bin\jar.exe") cf $contractJar "com/fangcun/music/data/online"
    if ($LASTEXITCODE -ne 0) { throw "jar failed with exit code $LASTEXITCODE" }
} finally {
    Pop-Location
}
& $D8 --min-api 23 --lib $AndroidJar --lib $stdlibJar --lib $contractJar --output $outDir $extJar
if ($LASTEXITCODE -ne 0) {
    throw "d8 failed with exit code $LASTEXITCODE"
}

$dexPath = Join-Path $outDir "classes.dex"
$targetName = "online-ext-v$Version.dex"
$targetPath = Join-Path $outDir $targetName
Move-Item -Path $dexPath -Destination $targetPath -Force

$size = (Get-Item $targetPath).Length
$hash = (Get-FileHash -Path $targetPath -Algorithm SHA256).Hash.ToLower()

$fragment = [ordered]@{
    version = [int]$Version
    url     = "https://github.com/Criwoma/FangcunMusic/releases/download/online-ext-v$Version/$targetName"
    sha256  = $hash
    size    = $size
    entry   = "com.fangcun.music.onlineext.OnlineBridgeImpl"
    notes   = "Online music extension v$Version (Kotlin)"
}

$manifest = [ordered]@{ extension = $fragment }
$manifest | ConvertTo-Json -Depth 4 | Set-Content -Path (Join-Path $buildDir "manifest-fragment.json") -Encoding UTF8

Write-Host ""
Write-Host "Kotlin : $kotlinVersion"
Write-Host "Built  : $targetPath"
Write-Host "Size   : $size bytes"
Write-Host "SHA    : $hash"
Write-Host ""
Write-Host "Manifest fragment (docs/extensions/online.json -> extension):"
$manifest | ConvertTo-Json -Depth 4
