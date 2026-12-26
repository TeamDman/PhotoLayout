$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
Push-Location $root
try {
    $out = Join-Path $root 'build/jvm-tests'
    if (Test-Path -LiteralPath $out) {
        Remove-Item -LiteralPath $out -Recurse -Force
    }
    New-Item -ItemType Directory -Path $out -Force | Out-Null

    $coreSources = @(Get-ChildItem -LiteralPath (Join-Path $root 'src/ca/teamdman/photolayout/core') -Filter '*.java' | Select-Object -ExpandProperty FullName)
    $testSources = @(Get-ChildItem -LiteralPath (Join-Path $root 'tests/ca/teamdman/photolayout/core') -Filter '*.java' | Select-Object -ExpandProperty FullName)

    & javac -encoding UTF-8 --release 11 -d $out @coreSources @testSources
    if ($LASTEXITCODE) { throw 'JVM test compilation failed.' }

    & java -cp $out ca.teamdman.photolayout.core.CoreContractTest
    if ($LASTEXITCODE) { throw 'CoreContractTest failed.' }

    & java -cp $out ca.teamdman.photolayout.core.EndToEndStitchTest
    if ($LASTEXITCODE) { throw 'EndToEndStitchTest failed.' }

    Write-Output 'All PhotoLayout JVM tests passed.'
} finally {
    Pop-Location
}
