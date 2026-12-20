# Build desktop setup binaries. No signing identity or account data is read.
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
Push-Location "$PSScriptRoot/setup"
$oldOS = $env:GOOS
$oldArch = $env:GOARCH
$oldCgo = $env:CGO_ENABLED
try {
    New-Item -ItemType Directory -Force -Path ../out | Out-Null
    $env:CGO_ENABLED = '0'
    $targets = 'windows amd64 Windows-x64.exe','darwin arm64 Mac-AppleSilicon','darwin amd64 Mac-Intel','linux amd64 Linux-x64'
    foreach ($target in $targets) {
        $env:GOOS,$env:GOARCH,$name = $target.Split(' ')
        go build -trimpath -buildvcs=false -ldflags='-s -w' -o "../out/CouchRelay-Setup-$name" .
    }
} finally {
    $env:GOOS = $oldOS
    $env:GOARCH = $oldArch
    $env:CGO_ENABLED = $oldCgo
    Pop-Location
}
