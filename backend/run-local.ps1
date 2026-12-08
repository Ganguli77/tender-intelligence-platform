$ErrorActionPreference = "Stop"

Set-Location -LiteralPath $PSScriptRoot

if ([string]::IsNullOrWhiteSpace($env:SERVER_PORT)) {
    $env:SERVER_PORT = "8081"
}
if ([string]::IsNullOrWhiteSpace($env:SPRING_DATASOURCE_URL)) {
    $env:SPRING_DATASOURCE_URL = "jdbc:h2:file:./data/tender-ai-local;MODE=MySQL;DATABASE_TO_LOWER=TRUE;AUTO_SERVER=TRUE"
}
$env:SPRING_DATASOURCE_DRIVER = "org.h2.Driver"
$env:SPRING_DATASOURCE_USERNAME = "sa"
$env:SPRING_DATASOURCE_PASSWORD = ""
$env:SPRING_JPA_HIBERNATE_DDL_AUTO = "update"
$env:APP_SEED_DATA = "true"

# Windows processes keep the environment they inherited when they started. A
# long-lived terminal or VS Code session can therefore miss newer User/Machine
# AI settings and silently fall back to values from the repository .env.local.
# Refresh configured AI variables from persistent Windows settings before the
# Spring process starts. Values are kept in process memory and never printed.
$aiEnvironmentNames = @(
    "AI_PROVIDER",
    "GEMINI_API_KEY",
    "GEMINI_MODEL",
    "OPENROUTER_API_KEY",
    "OPENROUTER_MODEL",
    "OPENAI_API_KEY",
    "OPENAI_MODEL"
)
foreach ($name in $aiEnvironmentNames) {
    $value = [Environment]::GetEnvironmentVariable($name, "User")
    if ([string]::IsNullOrWhiteSpace($value)) {
        $value = [Environment]::GetEnvironmentVariable($name, "Machine")
    }
    if (-not [string]::IsNullOrWhiteSpace($value)) {
        Set-Item -Path "Env:$name" -Value $value | Out-Null
    }
}

$googleConfigPath = Join-Path $PSScriptRoot ".env.local"
if (Test-Path -LiteralPath $googleConfigPath) {
    $googleClientSetting = Get-Content -LiteralPath $googleConfigPath |
        Where-Object { $_ -match '^\s*GOOGLE_CLIENT_ID\s*=' } |
        Select-Object -First 1

    if ($googleClientSetting -match '^\s*GOOGLE_CLIENT_ID\s*=\s*(.*?)\s*$') {
        $env:GOOGLE_CLIENT_ID = $matches[1].Trim('"').Trim("'")
    }
}

Write-Output "Starting backend on http://localhost:$($env:SERVER_PORT)"
if ($env:SPRING_DATASOURCE_URL.StartsWith("jdbc:h2:mem:")) {
    Write-Output "Using an isolated in-memory local database"
} else {
    Write-Output "Using isolated local database: backend/data/tender-ai-local"
}
if ($env:GOOGLE_CLIENT_ID) {
    Write-Output "Google OAuth client ID is configured"
}
.\mvnw.cmd spring-boot:run
exit $LASTEXITCODE
