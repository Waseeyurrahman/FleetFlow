$project = "m3it" + [guid]::NewGuid().ToString("N")

Push-Location $PSScriptRoot

try {
    docker compose -p $project -f compose.m3-it.yaml up --abort-on-container-exit --exit-code-from verify

    if ($LASTEXITCODE -ne 0) {
        throw "M3 integration run failed. Check the first error above."
    }
}
finally {
    docker compose -p $project -f compose.m3-it.yaml down

    Pop-Location
}