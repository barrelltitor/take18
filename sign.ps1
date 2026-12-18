# Generate the personal Android signing identity once, outside the project.
# Protect its secret using the current Windows user's DPAPI profile.
$ErrorActionPreference = 'Stop'
$folder = Join-Path $env:LOCALAPPDATA 'MusiciansToolkit\Signing'
$key = Join-Path $folder 'toolkit.p12'
$secret = Join-Path $folder 'password.dpapi'
$source = Join-Path $PSScriptRoot 'build\outputs\apk\release\Take18-release-unsigned.apk'
if (!(Test-Path -LiteralPath $source)) { throw 'Build the release APK first.' }
$metadata = Get-Content -Raw -LiteralPath (Join-Path (Split-Path $source) 'output-metadata.json') | ConvertFrom-Json
$version = Get-Content -Raw -LiteralPath (Join-Path $PSScriptRoot 'version.properties') | ConvertFrom-StringData
if ($metadata.elements[0].versionName -ne $version.versionName -or $metadata.elements[0].versionCode -ne [int]$version.versionCode) {
    throw 'The APK version is stale. Run assembleRelease again.'
}
$target = Join-Path $PSScriptRoot "Take18-$($version.versionName).apk"
if (!$env:ANDROID_HOME) { $env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
$signer = Join-Path $env:ANDROID_HOME 'build-tools\36.0.0\apksigner.bat'
if (!(Test-Path -LiteralPath $signer)) { throw 'Android build tools 36.0.0 missing.' }
if (!(Test-Path -LiteralPath $folder)) { New-Item -ItemType Directory -Path $folder | Out-Null }
if ((Test-Path -LiteralPath $key) -ne (Test-Path -LiteralPath $secret)) { throw 'Incomplete signing identity. Restore the original key pair.' }
try {
    if (!(Test-Path -LiteralPath $key)) {
        $bytes = New-Object byte[] 32
        $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
        $rng.GetBytes($bytes)
        $rng.Dispose()
        $env:TOOLKIT_SIGN_PASS = [Convert]::ToBase64String($bytes)
        ConvertTo-SecureString $env:TOOLKIT_SIGN_PASS -AsPlainText -Force | ConvertFrom-SecureString | Set-Content -LiteralPath $secret
        keytool -genkeypair -alias toolkit -keyalg RSA -keysize 3072 -validity 12000 -storetype PKCS12 -keystore $key -storepass:env TOOLKIT_SIGN_PASS -dname 'CN=Take18'
        if ($LASTEXITCODE) { throw 'Signing identity creation failed.' }
    } else {
        $secure = Get-Content -LiteralPath $secret | ConvertTo-SecureString
        $env:TOOLKIT_SIGN_PASS = [System.Net.NetworkCredential]::new('', $secure).Password
    }
    & $signer sign --ks $key --ks-key-alias toolkit --ks-pass env:TOOLKIT_SIGN_PASS --out $target $source
    if ($LASTEXITCODE) { throw 'Signing failed.' }
    & $signer verify --verbose --print-certs $target
    if ($LASTEXITCODE) { throw 'Signature verification failed.' }
    Get-FileHash -LiteralPath $target
} finally {
    $env:TOOLKIT_SIGN_PASS = $null
}
