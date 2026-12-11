<#
.SYNOPSIS
    One-command live activation & verification for May Bidet Ba? Supabase cloud sync.
.DESCRIPTION
    1. Verifies .env contains SUPABASE_URL, SUPABASE_PUBLISHABLE_KEY, and SUPABASE_SECRET_KEY.
    2. Checks that 001_maybidetba_schema.sql and 002_desktop_full_sync.sql are applied on Supabase.
    3. Idempotently pushes all local SQLite data (data/maybidetba.db) to Supabase.
    4. If local Facebook exports exist in ./data/raw/, runs the ingestion pipeline (parse + upsert).
#>

$ErrorActionPreference = "Stop"

Write-Host "`n=== May Bidet Ba? Live Supabase Activation ===" -ForegroundColor Cyan

if (-not (Test-Path ".env")) {
    Write-Host "[ERROR] .env file not found. Copy .env.example to .env and fill in your Supabase keys." -ForegroundColor Red
    exit 1
}

# Parse .env without printing secrets
$envMap = @{}
Get-Content ".env" | ForEach-Object {
    $line = $_.Trim()
    if ($line -and -not $line.StartsWith("#") -and $line.Contains("=")) {
        $parts = $line.Split("=", 2)
        $envMap[$parts[0].Trim()] = $parts[1].Trim().Trim('"').Trim("'")
    }
}

$url = $envMap["SUPABASE_URL"]
$pub = $envMap["SUPABASE_PUBLISHABLE_KEY"]
$sec = $envMap["SUPABASE_SECRET_KEY"]

if (-not $url -or -not $pub -or -not $sec) {
    Write-Host "[BLOCKED] Missing Supabase API keys in .env." -ForegroundColor Yellow
    Write-Host "  1. Open: https://supabase.com/dashboard/project/rhcglsyxklgsddbjecrk/settings/api-keys"
    Write-Host "  2. Paste SUPABASE_PUBLISHABLE_KEY and SUPABASE_SECRET_KEY into .env"
    Write-Host "  3. Re-run: .\scripts\activate_live.ps1"
    exit 2
}

Write-Host "[OK] Found SUPABASE_URL ($url) and API keys in .env." -ForegroundColor Green

# Verify tables exist on Supabase via PostgREST OpenAPI spec
$headers = @{
    "apikey" = $sec
    "Accept" = "application/openapi+json"
    "User-Agent" = "maybidetba-activator/1.0"
}
if (-not $sec.StartsWith("sb_secret_") -and ($sec.Split(".").Count -eq 3)) {
    $headers["Authorization"] = "Bearer $sec"
}

try {
    $spec = Invoke-RestMethod -Uri "$url/rest/v1/" -Headers $headers -TimeoutSec 20
    $tables = @($spec.definitions.PSObject.Properties.Name)
    $required = @("venues", "restrooms", "source_posts", "reviews", "status_reports", "user_favorites", "audit_logs")
    $missing = $required | Where-Object { $tables -notcontains $_ }
    if ($missing.Count -gt 0) {
        Write-Host "[ACTION NEEDED] Missing tables on Supabase: $($missing -join ', ')" -ForegroundColor Yellow
        Write-Host "  Run these two SQL files in Supabase SQL Editor first:"
        Write-Host "    1) supabase/migrations/001_maybidetba_schema.sql"
        Write-Host "    2) supabase/migrations/002_desktop_full_sync.sql"
        Write-Host "  SQL Editor: https://supabase.com/dashboard/project/rhcglsyxklgsddbjecrk/sql/new"
        exit 3
    }
    Write-Host "[OK] All 7 required Supabase tables detected!" -ForegroundColor Green
} catch {
    Write-Host "[ERROR] Could not reach Supabase REST API: $($_.Exception.Message)" -ForegroundColor Red
    exit 4
}

# Push all local SQLite data to Supabase
Write-Host "`n--- Pushing local SQLite (data/maybidetba.db) to Supabase ---" -ForegroundColor Cyan
python -m pipeline.push_sqlite_to_supabase
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

# Check ./data/raw/ for manual Facebook exports
$rawFiles = Get-ChildItem -Path "data/raw" -File -ErrorAction SilentlyContinue |
    Where-Object { $_.Extension -in @(".html", ".htm", ".json", ".jsonl", ".csv", ".txt") }

if ($rawFiles -and $rawFiles.Count -gt 0) {
    Write-Host "`n--- Found $($rawFiles.Count) raw export file(s) in data/raw/ — running ingestion pipeline ---" -ForegroundColor Cyan
    python -m pipeline.run_pipeline --offline-only
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
} else {
    Write-Host "`n[INFO] No manual Facebook export dumps found in ./data/raw/ yet (skipping Stage 1-2)." -ForegroundColor DarkGray
    Write-Host "       Drop exported .html/.json/.csv/.txt posts from facebook.com/maybidetba into ./data/raw/ and re-run."
}

Write-Host "`n=== Live Activation Complete! ===" -ForegroundColor Green
Write-Host "Desktop App: Launch normally — it will auto-sync with Supabase on startup and auto-save all changes."
Write-Host "Mobile PWA : Open your GitHub Pages URL -> Account -> paste SUPABASE_PUBLISHABLE_KEY -> Connect & Sync Now."
