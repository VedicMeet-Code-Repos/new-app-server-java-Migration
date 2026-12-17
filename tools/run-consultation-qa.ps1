[CmdletBinding()]
param(
    [string]$Maven = '',
    [string]$MavenRepository = (Join-Path $env:USERPROFILE 'vedicmeet-build\repo'),
    [string]$LogFile = '',
    [string]$BuildDirectory = '',
    [string]$Test = '',
    [string]$NativeMongoControl = '',
    [string]$DockerHost = 'npipe:////./pipe/docker_engine',
    [switch]$SmokeStart,
    [switch]$Datastores,
    [switch]$Offline,
    [switch]$Clean
)

$ErrorActionPreference = 'Stop'
if($NativeMongoControl -and ($Datastores -or $SmokeStart -or $Clean)){
    throw 'Owned Mongo mode cannot combine Docker, smoke start or clean (its live data is in the QA folder).'
}
if ($SmokeStart -and $Datastores) { throw 'Choose SmokeStart OR Datastores, not both.' }
if ($SmokeStart -and $Test) { throw 'Test selection is unavailable in SmokeStart mode.' }
if ($Datastores -and $DockerHost -notmatch '^npipe://') {
    throw 'Datastore QA requires a local Docker named pipe, not a remote Docker host.'
}
$project = Split-Path $PSScriptRoot -Parent
if ($BuildDirectory) {
    # Maven clean recursively deletes this directory. Validate the exact absolute target first;
    # never allow a repository, home directory, dependency cache or the runs root as a target.
    $runsRoot = [IO.Path]::GetFullPath((Join-Path $env:USERPROFILE 'vedicmeet-build\runs')).TrimEnd('\','/')
    $runTarget = [IO.Path]::GetFullPath($BuildDirectory).TrimEnd('\','/')
    $insideRuns = $runTarget.StartsWith($runsRoot + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)
    $namedQaOutput = [IO.Path]::GetFileName($runTarget) -match '^qa-[a-zA-Z0-9_-]+$'
    if (-not $insideRuns -or -not $namedQaOutput) {
        throw 'BuildDirectory must be a dedicated qa-* output folder under USERPROFILE\vedicmeet-build\runs.'
    }
    $BuildDirectory = $runTarget
}
if (-not $Maven) {
    $installed = Get-Command mvn.cmd -ErrorAction SilentlyContinue
    if ($installed) { $Maven = $installed.Source }
    else { $Maven = Join-Path $env:USERPROFILE 'vedicmeet-build\apache-maven-3.9.16\bin\mvn.cmd' }
}
if($NativeMongoControl){
    if(-not $BuildDirectory -or -not $Test){throw 'Owned Mongo needs dedicated BuildDirectory and exact reviewed test selection.'}
    $control=[IO.Path]::GetFullPath($NativeMongoControl)
    if(-not $control.StartsWith($BuildDirectory+'\native-mongo-',[StringComparison]::OrdinalIgnoreCase) -or [IO.Path]::GetFileName($control) -ne 'control.json' -or -not (Test-Path -LiteralPath $control -PathType Leaf)){
        throw 'Owned Mongo control must be an existing nonce control.json inside this QA build folder.'
    }
}
if (-not (Test-Path -LiteralPath $Maven -PathType Leaf)) { throw 'Maven not found. Supply -Maven with the full mvn.cmd path.' }

# Test-only overrides are process-scoped and restored. Never import the project's .env/local profile.
$isolated = @{
    MONGO_URI = 'mongodb://127.0.0.1:1/vedicmeet_audit_test'
    SPRING_DATA_MONGODB_URI = 'mongodb://127.0.0.1:1/vedicmeet_audit_test'
    MONGO_DB_NAME = 'vedicmeet_audit_test'
    REDIS_HOST = '127.0.0.1'
    REDIS_PORT = '1'
    SPRING_DATA_REDIS_HOST = '127.0.0.1'
    SPRING_DATA_REDIS_PORT = '1'
    SPRING_PROFILES_ACTIVE = 'audit-test'
    SPRING_CONFIG_LOCATION = 'classpath:/application.yml'
    SPRING_CONFIG_IMPORT = ''
    SPRING_CONFIG_ADDITIONAL_LOCATION = ''
    SPRING_APPLICATION_JSON = '{}'
    DISABLE_LEGACY_PAYMENT_WEBHOOKS = 'false'
    SPRING_SECURITY_USER_NAME = 'audit-test-user'
    SPRING_SECURITY_USER_PASSWORD = 'test-only-audit-password-not-a-real-credential'
    JWT_SECRET = 'test-only-jwt-secret-do-not-use-0123456789abcdefghij'
    CRYPTO_SECRET_KEY = 'test-only-crypto-secret-do-not-use'
    CHAT_SERVER_URL = 'http://127.0.0.1:1/api'
    INTERNAL_API_KEY = 'test-only-internal-api-key-not-a-real-credential'
    VEDICMEET_OWNERSHIP_CONSULTANT_STATISTICS = ''
    CONSULTANT_STATISTICS_QUERY_SECONDS = '30'
    SHIPROCKET_WEBHOOK_TOKEN = 'test-only-shipping-callback-not-a-real-credential-0123456789'
    SHIPROCKET_WEBHOOK_KEY_ID = 'audit-test-key'
    BUNDLE_USE_S3 = 'false'
    BUNDLE_CDN_BASE_URL = ''
    MULTIPART_MAX_FILE_BYTES = '52428800'
    MULTIPART_MAX_REQUEST_BYTES = '54525952'
}
if ($SmokeStart) {
    $isolated['MONGO_URI'] = 'mongodb://127.0.0.1:37017/vedicmeet_audit_test?replicaSet=auditRs0&directConnection=true'
    $isolated['SPRING_DATA_MONGODB_URI'] = $isolated['MONGO_URI']
    $isolated['REDIS_PORT'] = '16379'
    $isolated['SPRING_DATA_REDIS_PORT'] = '16379'
    $isolated['PORT'] = '18081'
    $isolated['SERVER_ADDRESS'] = '127.0.0.1'
}
$flags = @('OTA_EXECUTION_ENABLED','OTA_REVIEW_APPROVED','OTA_CLEAR_ENABLED','MIGRATION_WRITES_ENABLED','WAITLIST_TRACKING_ENABLED', 'SOCKET_ENABLED', 'SOCKET_REDIS_FANOUT_ENABLED', 'JAVA_JOIN_ACK_OWNERSHIP_APPROVED',
    'APP_SOCKET_WRITES_ENABLED', 'CALL_EXECUTION_ENABLED', 'CALL_TIMER_WORKER_ENABLED',
    'CALL_OUTBOX_WORKER_ENABLED', 'SESSION_BOOKING_ENABLED', 'SESSION_BOOKING_REVIEW_APPROVED', 'BOOKING_CHAT_FORM_DELIVERY_ENABLED', 'USER_SESSION_COMMANDS_ENABLED',
    'USER_FIXED_SESSION_BOOKING_ENABLED', 'LIVE_EVENT_EXECUTION_ENABLED', 'LIVE_EVENT_TIMER_WORKER_ENABLED',
    'CONSULTANT_SESSION_EXECUTION_ENABLED', 'CONSULTANT_IMMEDIATE_REFUND_ENABLED',
    'CONSULTANT_ONLINE_TIME_ENABLED', 'CONSULTANT_ONLINE_TIME_REVIEW_APPROVED',
    'CONSULTANT_DAILY_STATS_ENABLED', 'CONSULTANT_WEEKLY_STATS_ENABLED', 'CONSULTANT_STATISTICS_REVIEW_APPROVED',
    'ECOMMERCE_CART_ENABLED', 'ECOMMERCE_CART_REVIEW_APPROVED',
    'ECOMMERCE_CHECKOUT_ENABLED', 'ECOMMERCE_CHECKOUT_REVIEW_APPROVED',
    'ECOMMERCE_WALLET_ENABLED', 'ECOMMERCE_WALLET_REVIEW_APPROVED', 'ECOMMERCE_COUPON_NOTIFICATION_WORKER_ENABLED',
    'ECOMMERCE_ONLINE_ENABLED', 'ECOMMERCE_ONLINE_REVIEW_APPROVED', 'ECOMMERCE_ONLINE_WORKER_ENABLED', 'ECOMMERCE_PAYMENT_PROVIDER_ENABLED',
    'ECOMMERCE_ORDERS_ENABLED', 'ECOMMERCE_ORDERS_REVIEW_APPROVED',
    'ECOMMERCE_ADMIN_ENABLED', 'ECOMMERCE_ADMIN_REVIEW_APPROVED',
    'ECOMMERCE_EVENTS_ENABLED', 'ECOMMERCE_EVENTS_REVIEW_APPROVED',
    'ECOMMERCE_SHIPPING_ENABLED', 'ECOMMERCE_SHIPPING_REVIEW_APPROVED', 'ECOMMERCE_SHIPPING_WORKER_ENABLED',
    'ECOMMERCE_SHIPPING_ADMISSION_ENABLED', 'ECOMMERCE_SHIPPING_DISPATCH_ENABLED',
    'ECOMMERCE_SHIPPING_WEBHOOK_ENABLED', 'ECOMMERCE_SHIPPING_WEBHOOK_REVIEW_APPROVED', 'ECOMMERCE_SHIPPING_WEBHOOK_WORKER_ENABLED',
    'ECOMMERCE_CANCEL_ENABLED', 'ECOMMERCE_CANCEL_REVIEW_APPROVED', 'ECOMMERCE_CANCEL_WORKER_ENABLED', 'SHIPROCKET_ENABLED',
    'PAYOUT_EXECUTION_ENABLED', 'WALLET_EXECUTION_ENABLED', 'SUPPORT_REFUND_EXECUTION_ENABLED', 'SUPPORT_BOT_TICKET_ENABLED',
    'TASK_REMINDER_WORKER_ENABLED', 'FCM_ENABLED', 'APNS_VOIP_ENABLED', 'CRON_ENABLED',
    'PAYMENT_RECONCILIATION_ENABLED', 'PAYMENT_RECONCILIATION_REVIEW_APPROVED', 'PAYMENT_INTERNAL_API_ENABLED', 'PAYMENT_RECHARGE_EXTENSION_ENABLED',
    'PAYMENT_RECEIPT_WORKER_ENABLED', 'PAYMENT_RECEIPT_MAIL_ENABLED', 'PAYMENT_RECEIPT_CLEVERTAP_ENABLED', 'PAYMENT_RECEIPT_REVIEW_APPROVED', 'CRON_MAINTENANCE_ENABLED', 'CRON_MISSED_RETRY_ENABLED',
    'CRON_FIXED_SESSION_ENABLED', 'CRON_NEXT_AVAILABLE_ENABLED', 'CRON_UNINSTALL_ENABLED',
    'CRON_PABBLY_ENABLED', 'CRON_INTERAKT_ENABLED', 'MSG91_ENABLED', 'LIVEKIT_ENABLED',
    'PAYMENT_SERVICE_ENABLED', 'PHONEPE_ENABLED', 'PAYTM_ENABLED', 'RAZORPAY_STATUS_ENABLED', 'PABBLY_ENABLED', 'META_CONVERSIONS_ENABLED', 'AUTH_MAIL_ENABLED',
    'CONSULTANT_DIRECT_CALL_ENABLED', 'CONSULTANT_STORE_COUPON_ENABLED', 'EXOTEL_ENABLED', 'EXOTEL_DIRECT_WEBHOOK_ENABLED',
    'EXOTEL_CONSULTATION_ENABLED', 'EXOTEL_CONSULTATION_WEBHOOK_ENABLED', 'EXOTEL_CONSULTATION_REVIEW_APPROVED',
    'ADMIN_CONSULTANT_PROFILE_ENABLED', 'ADMIN_NOTIFICATION_ENABLED', 'MEDIA_UPLOAD_ENABLED', 'PAYOUT_REVIEW_APPROVED')
foreach ($flag in $flags) { $isolated[$flag] = 'false' }
if ($Datastores) { $isolated['DOCKER_HOST'] = $DockerHost }
$previous = @{}
$exitCode = 1
try {
    foreach ($key in $isolated.Keys) {
        $previous[$key] = [Environment]::GetEnvironmentVariable($key, 'Process')
        [Environment]::SetEnvironmentVariable($key, $isolated[$key], 'Process')
    }
    Push-Location -LiteralPath $project
    try {
        $arguments = @('-B', "-Dmaven.repo.local=$MavenRepository")
        if ($LogFile) { $arguments += @('-l', $LogFile) }
        if ($BuildDirectory) { $arguments += "-Dvedicmeet.build.directory=$BuildDirectory" }
        if ($Offline) { $arguments += '-o' }
        if ($Datastores) { $arguments += '-Pdatastore-it' }
        if($NativeMongoControl){$arguments+=@('-Pdatastore-it','-Daudit.nativeMongoOnly=true',"-Daudit.nativeMongoControl=$control")}
        if ($Test) { $arguments += "-Dtest=$Test" }
        if ($Clean) { $arguments += 'clean' }
        if ($SmokeStart) { $arguments += 'spring-boot:run' }
        else { $arguments += 'test' }
        if($NativeMongoControl -and (($arguments -join ' ').Length -gt 6500)){
            # cmd.exe has a smaller limit than CreateProcess. Preserve the EXACT reviewed
            # selection: invoke the same vendor launcher directly, not a wildcard/subset.
            # This path is QA-only and does not import project-local JVM/CLI configuration.
            if($Test -notmatch '^ConsultationDatastoreTest#[A-Za-z0-9]+(\+[A-Za-z0-9]+)*$'){
                throw 'Long owned-Mongo launch requires an exact native method selection.'
            }
            if($env:MAVEN_OPTS -or $env:MAVEN_ARGS -or
                    (Test-Path -LiteralPath (Join-Path $project '.mvn/jvm.config')) -or
                    (Test-Path -LiteralPath (Join-Path $project '.mvn/maven.config'))){
                throw 'Custom Maven JVM/CLI configuration needs review before the long-selection QA launcher can be used.'
            }
            if([IO.Path]::GetFileName($Maven) -ne 'mvn.cmd'){throw 'Long native selection requires the standard Maven distribution layout.'}
            $mavenRoot=Split-Path (Split-Path ([IO.Path]::GetFullPath($Maven)) -Parent) -Parent
            $boot=@(Get-ChildItem -LiteralPath (Join-Path $mavenRoot 'boot') -Filter 'plexus-classworlds-*.jar' -File)
            $worlds=Join-Path $mavenRoot 'bin/m2.conf'
            if($boot.Count -ne 1 -or -not(Test-Path -LiteralPath $worlds -PathType Leaf)){throw 'Vendor Maven launcher/configuration missing.'}
            $java=if($env:JAVA_HOME){Join-Path $env:JAVA_HOME 'bin/java.exe'}else{(Get-Command java.exe -ErrorAction Stop).Source}
            if(-not(Test-Path -LiteralPath $java -PathType Leaf)){throw 'Java launcher missing; keep JAVA_HOME/JDK configuration explicit.'}
            $javaArguments=@('-classpath',$boot[0].FullName,"-Dclassworlds.conf=$worlds","-Dmaven.home=$mavenRoot",
                "-Dlibrary.jansi.path=$(Join-Path $mavenRoot 'lib/jansi-native')","-Dmaven.multiModuleProjectDirectory=$project",
                'org.codehaus.plexus.classworlds.launcher.Launcher')+@($arguments)
            if(($javaArguments -join ' ').Length -gt 30000){throw 'Exact native command exceeds the reviewed direct-launch bound; do not shorten the test selection.'}
            & $java @javaArguments
        }else{
            & $Maven @arguments
        }
        $exitCode = $LASTEXITCODE
    } finally { Pop-Location }
} finally {
    foreach ($key in $previous.Keys) { [Environment]::SetEnvironmentVariable($key, $previous[$key], 'Process') }
}
if ($exitCode -ne 0) { throw "QA failed (Maven exit $exitCode). Check the test reports; missing Docker is not a successful run." }
