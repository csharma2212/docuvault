param([string]$Root)
. "$PSScriptRoot/common/Helpers.ps1"
$Root=Assert-Root $Root
$dirs=@('docs','shared-spec/test-fixtures','windows/smartdoc','windows/tests','windows/assets','android','evaluation/results','output/android','output/windows','logs','backups')
foreach($dir in $dirs){New-Item -ItemType Directory -Force -Path (Join-Path $Root $dir)|Out-Null}
$taxFile = Join-Path $Root 'shared-spec/taxonomy.json'
if (-not (Test-Path -LiteralPath $taxFile -PathType Leaf)) {
    Write-Warning "shared-spec/taxonomy.json was missing; please run build_taxonomy_modules.py to generate authoritative 519-category taxonomy."
}
$appConfig = Join-Path $Root 'shared-spec/app-config.json'
if (-not (Test-Path -LiteralPath $appConfig -PathType Leaf)) {
    $defaultCfg = @{
        backend_url = "https://smartdoc-classifier.csharma2212.workers.dev"
        google_desktop_client_id = ""
        google_web_client_id = ""
    } | ConvertTo-Json -Depth 3
    [IO.File]::WriteAllText($appConfig, $defaultCfg + "`n", [Text.UTF8Encoding]::new($false))
    Write-Status "Initialized shared-spec/app-config.json template"
}
$localProp = Join-Path $Root 'android/local.properties'
if (-not (Test-Path -LiteralPath $localProp -PathType Leaf)) {
    $sdk = Resolve-AndroidSdk $Root
    if ($sdk) {
        $sdkDir = $sdk.Replace('\', '/')
        [IO.File]::WriteAllText($localProp, "sdk.dir=$sdkDir`n", [Text.UTF8Encoding]::new($false))
        Write-Status "Initialized android/local.properties with SDK location: $sdkDir"
    }
}
Write-Status 'Created non-destructive project directories and taxonomy. Application source is bundled; Gradle wrapper generation remains required.'
