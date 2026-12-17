# Start the local Java build for a phone test against the TEST database.
#
#   1. Put the TEST values in new-app-server-java\.env.local (KEY=value per line; git-ignored).
#   2. Run:  powershell -ExecutionPolicy Bypass -File tools\start-local-java.ps1
#   3. Phone over USB:  adb reverse tcp:8090 tcp:8090   and in the app  API_URL = 'http://localhost:8090/v2'
#
# Java runs on 8090 because Metro can use 8081. Every request is logged as "GET /v2/... -> 200 (12 ms)"
# and the whole console is saved under ..\phone-test-logs\ so it can be shared afterwards.

param(
    [string]$EnvFile  = (Join-Path $PSScriptRoot "..\.env.local"),
    [int]   $Port     = 8090,
    [string]$JavaHome = "C:\Program Files\Java\jdk-17",
    [string]$Maven    = "C:\Users\tiwaris5\vedicmeet-build\apache-maven-3.9.16\bin\mvn.cmd",
    [string]$Repo     = "C:\Users\tiwaris5\vedicmeet-build\repo",
    [string]$BuildDir = "C:\Users\tiwaris5\vedicmeet-build\target-local"
)

$ErrorActionPreference = "Stop"
$root = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path

if (-not (Test-Path $EnvFile)) {
    throw "No env file at $EnvFile. Create it with the TEST values (KEY=value per line)."
}

# Load KEY=value lines into this process only.
foreach ($raw in Get-Content $EnvFile) {
    $line = $raw.Trim()
    if ($line -eq "" -or $line.StartsWith("#")) { continue }
    $eq = $line.IndexOf("=")
    if ($eq -lt 1) { continue }
    $key = $line.Substring(0, $eq).Trim()
    $value = $line.Substring($eq + 1).Trim().Trim('"').Trim("'")
    [Environment]::SetEnvironmentVariable($key, $value, "Process")
}

function Get-EnvValue([string]$name) { return [Environment]::GetEnvironmentVariable($name, "Process") }

$required = @("MONGO_URI", "REDIS_PASSWORD", "JWT_SECRET", "CRYPTO_SECRET_KEY")
$missing = @($required | Where-Object { $v = Get-EnvValue $_; (-not $v) -or $v.StartsWith("__REPLACE") })
if ($missing.Count -gt 0) {
    throw "Missing or placeholder values in ${EnvFile}: $($missing -join ', ')"
}
if ((Get-EnvValue "MONGO_URI") -notmatch "db2eekd") {
    Write-Warning "MONGO_URI does not look like the TEST cluster (apps.db2eekd). Writes are ON in this run. Stop now if it is production."
}
if ((Get-EnvValue "CHAT_SERVER_URL") -match "chat-server\.vedicmeet\.com") {
    Write-Warning "CHAT_SERVER_URL in the env file is the production chat server. application-local.yml points Java at the TEST chat server anyway, but fix the env file."
}
if (-not (Get-EnvValue "MSG91_AUTH_KEY")) {
    Write-Warning "MSG91_AUTH_KEY is not set, so OTP login through Java will fail. Log in while the app points at Node, then switch API_URL (the token keeps working if JWT_SECRET matches Node TEST)."
}

# Addresses the phone can use.
$ips = @(Get-NetIPAddress -AddressFamily IPv4 -ErrorAction SilentlyContinue |
    Where-Object { $_.IPAddress -notlike "127.*" -and $_.IPAddress -notlike "169.254.*" -and $_.InterfaceAlias -notmatch "vEthernet|WSL|Loopback" } |
    Select-Object -ExpandProperty IPAddress)
Write-Host ""
Write-Host "Phone over USB : adb reverse tcp:$Port tcp:$Port   then API_URL = 'http://localhost:$Port/v2'"
foreach ($ip in $ips) { Write-Host "Phone over WiFi: API_URL = 'http://${ip}:$Port/v2'  (needs an inbound firewall rule for TCP $Port)" }
Write-Host "Health check   : http://localhost:$Port/v2/health"
Write-Host ""

$logDir = Join-Path (Split-Path $root -Parent) "phone-test-logs"
New-Item -ItemType Directory -Force -Path $logDir | Out-Null
$log = Join-Path $logDir ("java-" + (Get-Date -Format "yyyyMMdd-HHmmss") + ".log")
Write-Host "Console is saved to $log"

$env:JAVA_HOME = $JavaHome
$env:SPRING_PROFILES_ACTIVE = "local"
$jvmArgs = "-Dspring.config.import=optional:file:./src/main/resources/application-local.yml -Dserver.port=$Port"

Set-Location $root
# maven.test.skip: don't compile or run tests here; run them separately with "mvn test".
& $Maven "-Dmaven.repo.local=$Repo" "-Dvedicmeet.build.directory=$BuildDir" "-Dmaven.test.skip=true" spring-boot:run "-Dspring-boot.run.jvmArguments=$jvmArgs" *>&1 |
    Tee-Object -FilePath $log
