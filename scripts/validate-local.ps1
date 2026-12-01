#!/usr/bin/env pwsh
<#
.SYNOPSIS
    Validates the NexFusion-Extras build locally by running tests and assembling the .nxb bundle.

.DESCRIPTION
    This script runs the full validation pipeline locally:
    1. Runs unit tests (testDebugUnitTest)
    2. Assembles the .nxb bundle (assembleBundle)
    3. Verifies the .nxb file was generated and is non-empty

.NOTES
    Run from the repository root: ./scripts/validate-local.ps1
#>

param()

$ErrorActionPreference = "Stop"

Write-Host "=== NexFusion-Extras Local Validation ===" -ForegroundColor Cyan
Write-Host "Working directory: $(Get-Location)" -ForegroundColor Gray

# Ensure we're in the repository root
$repoRoot = $PSScriptRoot | Split-Path -Parent
Set-Location $repoRoot

# Step 1: Run unit tests
Write-Host "`n[1/3] Running unit tests..." -ForegroundColor Yellow
$testResult = & ./gradlew testDebugUnitTest --no-configuration-cache 2>&1
$testExitCode = $LASTEXITCODE

if ($testExitCode -ne 0) {
    Write-Host "Unit tests FAILED (exit code $testExitCode):" -ForegroundColor Red
    Write-Host $testResult
    exit $testExitCode
}
Write-Host "Unit tests PASSED" -ForegroundColor Green

# Step 2: Assemble bundle
Write-Host "`n[2/3] Assembling .nxb bundle..." -ForegroundColor Yellow
$buildResult = & ./gradlew assembleBundle --no-configuration-cache 2>&1
$buildExitCode = $LASTEXITCODE

if ($buildExitCode -ne 0) {
    Write-Host "Bundle assembly FAILED (exit code $buildExitCode):" -ForegroundColor Red
    Write-Host $buildResult
    exit $buildExitCode
}
Write-Host "Bundle assembly PASSED" -ForegroundColor Green

# Step 3: Verify .nxb artifact
Write-Host "`n[3/3] Verifying .nxb artifact..." -ForegroundColor Yellow
$nxbFiles = Get-ChildItem -Path "bundles/extras/build/outputs/bundle/*.nxb" -ErrorAction SilentlyContinue

if (-not $nxbFiles -or $nxbFiles.Count -eq 0) {
    Write-Host "ERROR: No .nxb files were generated!" -ForegroundColor Red
    exit 1
}

$allValid = $true
foreach ($file in $nxbFiles) {
    $size = $file.Length
    if ($size -eq 0) {
        Write-Host "ERROR: Bundle artifact $($file.FullName) is empty!" -ForegroundColor Red
        $allValid = $false
    } else {
        Write-Host "Verified: $($file.FullName) ($size bytes)" -ForegroundColor Green
    }
}

if (-not $allValid) {
    exit 1
}

Write-Host "`n=== All validation checks PASSED ===" -ForegroundColor Cyan
Write-Host "Ready for manual testing and release." -ForegroundColor Gray