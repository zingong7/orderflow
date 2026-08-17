<#
Measures what the Redis cache is actually worth on the product read path.

Runs the same k6 load twice against the same data, once with the cache off
(CACHE_TYPE=none) and once with it on, then reports the delta. Numbers quoted
anywhere about this project should come from here, not from a guess.

Usage:
    .\run-benchmark.ps1                     # 50 VUs for 60s per arm
    .\run-benchmark.ps1 -Vus 100 -Duration 120s

Needs: Docker Desktop running, and k6 (winget install Grafana.k6).
#>
[CmdletBinding()]
param(
    [int]$Vus = 50,
    [string]$Duration = '60s',
    [int]$ProductCount = 200,
    [string]$BaseUrl = 'http://localhost:8082'
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$results = Join-Path $PSScriptRoot 'results'
New-Item -ItemType Directory -Force $results | Out-Null

function Wait-ForHealth {
    param([string]$Url, [int]$TimeoutSeconds = 120)
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        try {
            $r = Invoke-RestMethod -Uri "$Url/actuator/health" -TimeoutSec 5
            if ($r.status -eq 'UP') { return }
        } catch { }
        Start-Sleep -Seconds 3
    }
    throw "inventory-service did not become healthy within ${TimeoutSeconds}s"
}

# Native tools here write progress to stderr. Under $ErrorActionPreference='Stop'
# Windows PowerShell turns that into a terminating NativeCommandError even when
# the command succeeded, so exit codes are checked explicitly instead.
function Invoke-Native {
    param([scriptblock]$Command, [string]$What)
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        & $Command
        $code = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $previous
    }
    if ($code -ne 0) { throw "$What failed with exit code $code" }
}

function Restart-Inventory {
    param([string]$CacheType)
    Write-Host "`n--- bringing inventory-service up with CACHE_TYPE=$CacheType ---" -ForegroundColor Cyan
    $env:CACHE_TYPE = $CacheType
    Push-Location $root
    try {
        Invoke-Native -What 'docker compose up' -Command {
            docker compose up -d --force-recreate inventory-service 2>&1 | Out-String | Write-Verbose
        }
    } finally {
        Pop-Location
    }
    Wait-ForHealth -Url $BaseUrl
}

function Seed-Products {
    param([int]$Count)
    Write-Host "seeding $Count products" -ForegroundColor Cyan
    $ids = New-Object System.Collections.Generic.List[string]
    $stamp = [DateTimeOffset]::UtcNow.ToUnixTimeSeconds()
    for ($i = 0; $i -lt $Count; $i++) {
        $body = @{
            sku               = "BENCH-$stamp-$i"
            name              = "Bench product $i"
            price             = 19.99
            availableQuantity = 100000
        } | ConvertTo-Json
        $p = Invoke-RestMethod -Uri "$BaseUrl/api/products" -Method Post -Body $body -ContentType 'application/json'
        $ids.Add($p.id)
    }
    $idsFile = Join-Path $results 'product-ids.json'
    # Written without a BOM on purpose: Set-Content -Encoding utf8 emits one on
    # Windows PowerShell, and k6's JSON.parse rejects it.
    [System.IO.File]::WriteAllText(
        $idsFile,
        ($ids | ConvertTo-Json -Compress),
        (New-Object System.Text.UTF8Encoding($false)))
    Write-Host "wrote $($ids.Count) ids to $idsFile"
}

function Invoke-Arm {
    param([string]$Label)
    $summary = Join-Path $results "summary-$Label.json"
    Write-Host "`n--- load: $Label ($Vus VUs, $Duration) ---" -ForegroundColor Cyan
    Invoke-Native -What "k6 run ($Label)" -Command {
        & k6 run `
            --env "BASE_URL=$BaseUrl" `
            --env "VUS=$Vus" `
            --env "DURATION=$Duration" `
            --env "IDS_FILE=$(Join-Path $results 'product-ids.json')" `
            --env "SUMMARY_FILE=$summary" `
            (Join-Path $PSScriptRoot 'product-read.js')
    }
    return (Get-Content $summary -Raw | ConvertFrom-Json)
}

if (-not (Get-Command k6 -ErrorAction SilentlyContinue)) {
    throw "k6 not found. Install it with: winget install GrafanaLabs.k6"
}

# Cache-off arm first, and seed against it so neither arm starts pre-warmed.
Restart-Inventory -CacheType 'none'
Seed-Products -Count $ProductCount
$cold = Invoke-Arm -Label 'cache-off'

Restart-Inventory -CacheType 'redis'
$warm = Invoke-Arm -Label 'cache-on'

function Get-Metric { param($Summary, [string]$Stat) $Summary.metrics.product_read_ms.values.$Stat }

$rows = foreach ($stat in @('avg', 'med', 'p(95)', 'p(99)')) {
    $off = Get-Metric $cold $stat
    $on  = Get-Metric $warm $stat
    [pscustomobject]@{
        Statistic    = $stat
        'CacheOff_ms' = [math]::Round($off, 2)
        'CacheOn_ms'  = [math]::Round($on, 2)
        'Change_%'    = [math]::Round(100 * ($off - $on) / $off, 1)
    }
}

Write-Host "`n=== product read latency: cache off vs cache on ===" -ForegroundColor Green
$rows | Format-Table -AutoSize

$rows | ConvertTo-Json -Depth 4 | Set-Content (Join-Path $results 'comparison.json') -Encoding utf8
Write-Host "saved to $(Join-Path $results 'comparison.json')"
Write-Host "`nQuote the p(95) row. If it does not support the number on your resume, change the resume." -ForegroundColor Yellow
