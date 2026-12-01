#!/usr/bin/env bash
# Local validation script for NexFusion-Extras
# Runs unit tests, assembles the .nxb bundle, and verifies the output.
# Usage: ./scripts/validate-local.sh (from repository root)

set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

echo "=== NexFusion-Extras Local Validation ==="
echo "Working directory: $REPO_ROOT"

# Step 1: Run unit tests
echo ""
echo "[1/3] Running unit tests..."
if ! ./gradlew testDebugUnitTest --no-configuration-cache; then
    echo "::error::Unit tests FAILED"
    exit 1
fi
echo "Unit tests PASSED"

# Step 2: Assemble bundle
echo ""
echo "[2/3] Assembling .nxb bundle..."
if ! ./gradlew assembleBundle --no-configuration-cache; then
    echo "::error::Bundle assembly FAILED"
    exit 1
fi
echo "Bundle assembly PASSED"

# Step 3: Verify .nxb artifact
echo ""
echo "[3/3] Verifying .nxb artifact..."
shopt -s nullglob
files=(bundles/extras/build/outputs/bundle/*.nxb)

if (( ${#files[@]} == 0 )); then
    echo "::error::No .nxb files were generated!"
    exit 1
fi

all_valid=true
for f in "${files[@]}"; do
    if [[ ! -s "$f" ]]; then
        echo "::error::Bundle artifact $f is empty!"
        all_valid=false
    else
        echo "Verified: $f ($(stat -c%s "$f") bytes)"
    fi
done

if [[ "$all_valid" != "true" ]]; then
    exit 1
fi

echo ""
echo "=== All validation checks PASSED ==="
echo "Ready for manual testing and release."