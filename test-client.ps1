param([switch] $Pair)
$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    New-Item -ItemType Directory -Force 'runs/qa' | Out-Null
    # Public signed texture properties for the test world only.
    foreach ($id in '069a79f444e94726a5befca90e38aaf5', '61699b2ed3274a019f1e0ea8c3f06bc6') {
        $path = "runs/qa/$id.json"
        if (!(Test-Path -LiteralPath $path)) {
            $profile = Invoke-RestMethod "https://sessionserver.mojang.com/session/minecraft/profile/$($id)?unsigned=false"
            $property = $profile.properties | Where-Object name -eq 'textures'
            if (!$property.signature) { throw 'No signed skin property' }
            $property | ConvertTo-Json | Set-Content -LiteralPath $path -Encoding ascii
        }
    }
    $flags = @('-Pqa')
    if ($Pair) { $flags += '-Ppair' }
    & .\gradlew.bat @flags runClient
    if ($LASTEXITCODE) { throw "QA failed with exit code $LASTEXITCODE" }
} finally {
    Pop-Location
}
