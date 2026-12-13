<#
.SYNOPSIS
  Packages "May Bidet Ba? Desktop" as a self-contained Windows desktop application
  (native .exe + bundled Java runtime + pre-seeded SQLite DB + publishable-only Supabase config)
  and exports a portable Windows x64 ZIP bundle in ./dist-desktop/.

.NOTES
  SECRET HYGIENE: Copies ONLY SUPABASE_URL and SUPABASE_PUBLISHABLE_KEY into the desktop bundle.
  NEVER embeds SUPABASE_SECRET_KEY in exported desktop distributions.
#>
param(
    [string]$JdkHome = "",
    [string]$MavenCmd = "",
    [switch]$SkipTests
)

$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot
Set-Location $Root

# 1. Locate JDK 21+ with jpackage
if (-not $JdkHome) {
    $candidates = @()
    if ($env:JAVA_HOME) { $candidates += $env:JAVA_HOME }
    $jdksDir = Join-Path $env:USERPROFILE ".jdks"
    if (Test-Path $jdksDir) {
        $candidates += (Get-ChildItem $jdksDir -Directory | Sort-Object Name -Descending | Select-Object -ExpandProperty FullName)
    }
    foreach ($c in $candidates) {
        if ((Test-Path (Join-Path $c "bin\jpackage.exe")) -and ($c -notmatch "jdk-1[0-9]\b|jdk-8")) {
            $JdkHome = $c
            break
        }
    }
}
if (-not $JdkHome -or -not (Test-Path (Join-Path $JdkHome "bin\jpackage.exe"))) {
    throw "JDK 21+ with jpackage.exe not found. Pass -JdkHome <path>."
}
$env:JAVA_HOME = $JdkHome
$JPackage = Join-Path $JdkHome "bin\jpackage.exe"

# 2. Locate Maven
if (-not $MavenCmd) {
    $mvnOnPath = Get-Command mvn -ErrorAction SilentlyContinue
    if ($mvnOnPath) {
        $MavenCmd = $mvnOnPath.Source
    } else {
        $MavenCmd = Get-ChildItem -Path "C:\Program Files\JetBrains", $env:USERPROFILE -Filter "mvn.cmd" -Recurse -ErrorAction SilentlyContinue |
            Select-Object -First 1 -ExpandProperty FullName
    }
}
if (-not $MavenCmd) {
    throw "Maven (mvn.cmd) not found. Install Maven or pass -MavenCmd <path>."
}

Write-Host "[1/5] Building JAR and runtime dependencies with Maven..."
$mvnArgs = @("clean", "package")
if ($SkipTests) { $mvnArgs += "-DskipTests" }
& $MavenCmd @mvnArgs
if ($LASTEXITCODE -ne 0) { throw "Maven package failed (exit $LASTEXITCODE)." }

# Read project version dynamically from pom.xml
[xml]$PomXml = Get-Content (Join-Path $Root "pom.xml")
$AppVersion = $PomXml.project.version.Trim()

$InputDir = Join-Path $Root "target\jpackage-input"
$MainJar = "may-bidet-ba-desktop-$AppVersion.jar"
Copy-Item (Join-Path $Root "target\$MainJar") (Join-Path $InputDir $MainJar) -Force

# 3. Prepare dist-desktop output
$DistDir = Join-Path $Root "dist-desktop"
$AppName = "May Bidet Ba"
$AppImageDir = Join-Path $DistDir $AppName
$ZipPath = Join-Path $DistDir "MayBidetBa-Desktop-$AppVersion-Windows-x64.zip"

if (Test-Path $AppImageDir) { Remove-Item $AppImageDir -Recurse -Force }
if (Test-Path $ZipPath) { Remove-Item $ZipPath -Force }
New-Item -ItemType Directory -Path $DistDir -Force | Out-Null

# 4. Run jpackage to build self-contained Windows app-image
Write-Host "[2/5] Running jpackage (native .exe + bundled Java runtime)..."
$IconPath = Join-Path $Root "src\main\resources\icons\app_icon.ico"
$jpArgs = @(
    "--type", "app-image",
    "--dest", $DistDir,
    "--name", $AppName,
    "--app-version", $AppVersion,
    "--vendor", "May Bidet Ba? PH",
    "--description", "May Bidet Ba? : Check Before You Sit Desktop",
    "--input", $InputDir,
    "--main-jar", $MainJar,
    "--main-class", "ph.maybidetba.Launcher",
    "--java-options", "-Dmaybidetba.home=`$APPDIR",
    "--java-options", "--enable-native-access=ALL-UNNAMED"
)
if (Test-Path $IconPath) {
    $jpArgs += @("--icon", $IconPath)
}

& $JPackage @jpArgs
if ($LASTEXITCODE -ne 0) { throw "jpackage failed (exit $LASTEXITCODE)." }

# 5. Bundle pre-seeded SQLite snapshot + publishable-only .env inside app/
Write-Host "[3/5] Bundling local SQLite snapshot and publishable-only Supabase config..."
$BundleAppDir = Join-Path $AppImageDir "app"
$BundleDataDir = Join-Path $BundleAppDir "data"
New-Item -ItemType Directory -Path $BundleDataDir -Force | Out-Null

$SrcDb = Join-Path $Root "data\maybidetba.db"
$DstDb = Join-Path $BundleDataDir "maybidetba.db"
if (Test-Path $SrcDb) {
    # Use SQLite online backup API via Python so WAL transactions are cleanly flushed
    $pyBackup = @"
import sqlite3
src = sqlite3.connect(r'$SrcDb')
dst = sqlite3.connect(r'$DstDb')
src.backup(dst)
dst.close()
src.close()
"@
    $pyBackup | python -
    if ($LASTEXITCODE -ne 0) {
        Copy-Item $SrcDb $DstDb -Force
    }
}

# Secret hygiene: ONLY copy SUPABASE_URL and SUPABASE_PUBLISHABLE_KEY (NEVER SUPABASE_SECRET_KEY)
$EnvFile = Join-Path $Root ".env"
$SupaUrl = "https://rhcglsyxklgsddbjecrk.supabase.co"
$SupaPub = ""
if (Test-Path $EnvFile) {
    foreach ($line in (Get-Content $EnvFile)) {
        if ($line -match "^\s*SUPABASE_URL\s*=\s*(.+)$") { $SupaUrl = $Matches[1].Trim().Trim('"').Trim("'") }
        if ($line -match "^\s*SUPABASE_PUBLISHABLE_KEY\s*=\s*(.+)$") { $SupaPub = $Matches[1].Trim().Trim('"').Trim("'") }
    }
}
if ($SupaPub.StartsWith("sb_secret_") -or $SupaPub.StartsWith("service_role")) {
    throw "SECRET HYGIENE ERROR: Refusing to bundle a secret key into the desktop export."
}
$BundleEnvContent = @(
    "# May Bidet Ba? Desktop — Public Live Sync Config (publishable key only)"
    "SUPABASE_URL=$SupaUrl"
    "SUPABASE_PUBLISHABLE_KEY=$SupaPub"
) -join "`r`n"
Set-Content -Path (Join-Path $BundleAppDir ".env") -Value $BundleEnvContent -Encoding UTF8

# Write quick-start README inside the portable folder
$ReadmeContent = @(
    "May Bidet Ba? : Check Before You Sit Desktop (v$AppVersion - Windows x64)"
    "==================================================================="
    ""
    "How to run:"
    "  1. Extract this entire folder anywhere on your Windows PC."
    "  2. Double-click 'May Bidet Ba.exe' (no Java installation required!)."
    ""
    "Notes:"
    "  - Pre-loaded with the latest verified restroom database (app/data/maybidetba.db)."
    "  - Syncs live with Supabase automatically using only the public publishable key."
) -join "`r`n"
Set-Content -Path (Join-Path $AppImageDir "README.txt") -Value $ReadmeContent -Encoding UTF8

# 6. Export portable ZIP
Write-Host "[4/5] Creating portable Windows ZIP archive..."
Compress-Archive -Path $AppImageDir -DestinationPath $ZipPath -CompressionLevel Optimal -Force

$ExePath = Join-Path $AppImageDir "$AppName.exe"
$ZipSizeMb = [Math]::Round((Get-Item $ZipPath).Length / 1MB, 1)
Write-Host "[5/5] DONE!"
Write-Host "  App Folder : $AppImageDir"
Write-Host "  Executable : $ExePath"
Write-Host "  ZIP Export : $ZipPath ($ZipSizeMb MB)"
