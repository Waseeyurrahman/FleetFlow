$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
function New-FleetFlowSecret {
    $bytes = New-Object byte[] 32
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    [Convert]::ToBase64String($bytes)
}
if (!(Test-Path .env)) {
    @("DB_PASSWORD=$(New-FleetFlowSecret)", "RABBIT_PASSWORD=$(New-FleetFlowSecret)",
      "JWT_SECRET=$(New-FleetFlowSecret)", "EVAL_ENABLED=true") | Set-Content .env -Encoding ascii
}
docker compose up --build
