# PowerShell 7, JDK 17 and Go 1.22 or newer
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
Push-Location $PSScriptRoot
try {
    New-Item -ItemType Directory -Path out/tests -Force | Out-Null
    $jar = 'out/json-20240303.jar'
    if (!(Test-Path $jar)) {
        Invoke-WebRequest "https://repo.maven.apache.org/maven2/org/json/json/20240303/json-20240303.jar" -OutFile $jar
    }
    if ((Get-FileHash $jar).Hash -ne '3CF6CD6892E32E2B4C1C39E0F52F5248A2F5B37646FDFBB79A66B46B618414ED') {
        throw 'Unexpected org.json test dependency checksum'
    }
    javac -encoding UTF-8 -cp $jar -d out/tests src/Transfer.java src/Server.java tests/Tests.java
    java -cp "out/tests$([IO.Path]::PathSeparator)$jar" app.couchrelay.tv.Tests
    Push-Location setup
    try {
        go test -count=1 ./...
        go vet ./...
    } finally { Pop-Location }
} finally { Pop-Location }
