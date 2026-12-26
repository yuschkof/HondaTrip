# Run once on the owner's Windows PC. Never pass the password on the command line.
[CmdletBinding()]
param([switch]$Publish)

$ErrorActionPreference = 'Stop'
$repo = 'yuschkof/HondaTrip'
$dir = Join-Path $HOME '.hondatrip'
$store = Join-Path $dir 'release.p12'
$pinPath = 'android/signing.sha256'
$env:GH_HOST = 'github.com'
Remove-Item Env:GH_DEBUG -ErrorAction SilentlyContinue

function Assert-CommandSuccess([string]$step) {
    if ($LASTEXITCODE -ne 0) { throw "$step failed ($LASTEXITCODE). No automatic key replacement." }
}

$keytool = Get-Command keytool -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1 -ExpandProperty Source
if (!$keytool -and $env:JAVA_HOME) { $keytool = Join-Path $env:JAVA_HOME 'bin/keytool.exe' }
if (!$keytool -or !(Test-Path -LiteralPath $keytool)) {
    $keytool = "$env:ProgramFiles\Android\Android Studio\jbr\bin\keytool.exe"
}
if (!(Test-Path -LiteralPath $keytool)) { throw 'Install JDK 17/21 or Android Studio first.' }
if (!(Get-Command gh -ErrorAction SilentlyContinue)) { throw 'Install GitHub CLI and run gh auth login.' }
$owner = gh api user --jq .login
Assert-CommandSuccess 'GitHub login (gh auth login)'
if ($owner -ne 'yuschkof') { throw 'Switch gh to the yuschkof account.' }

$listing = gh api "repos/$repo/contents/android?ref=main" --jq '.[].name'
Assert-CommandSuccess 'Read signing configuration'
$pin = $null
if ($listing -contains 'signing.sha256') {
    $pin = gh api "repos/$repo/contents/${pinPath}?ref=main" -H 'Accept: application/vnd.github.raw+json'
    Assert-CommandSuccess 'Read certificate fingerprint'
    if ($pin -notmatch '^[a-f0-9]{64}$') { throw 'Invalid certificate fingerprint in Git.' }
}
$names = gh secret list --repo $repo --json name --jq '.[].name'
Assert-CommandSuccess 'Read Actions secret names'
$exists = ($names -contains 'HONDATRIP_KEYSTORE_B64') -or ($names -contains 'HONDATRIP_STORE_PASSWORD')
$newKey = !(Test-Path -LiteralPath $store)
if (($pin -and $newKey) -or ($exists -and !$pin)) {
    throw "Signing was already configured. Restore the original $store and check the pinned fingerprint."
}
if ($newKey) {
    New-Item -ItemType Directory -Force -Path $dir | Out-Null
    Write-Host 'Choose a unique password (16+ printable ASCII characters, no spaces). Save it in your password manager.'
} else {
    Write-Host "Using existing $store"
}
$secure = Read-Host 'HondaTrip signing password' -AsSecureString
$cert = Join-Path $dir ("public-" + [guid]::NewGuid() + ".der")
try {
    $pass = [Net.NetworkCredential]::new('', $secure).Password
    if ($pass -cnotmatch '^[!-~]{16,128}$') { throw 'Use 16-128 printable ASCII characters without spaces.' }
    if ($newKey) {
        $confirm = Read-Host 'Repeat signing password' -AsSecureString
        if ($pass -cne [Net.NetworkCredential]::new('', $confirm).Password) { throw 'Passwords differ.' }
    }
    $env:HT_KEYTOOL_PASS = $pass
    if ($newKey) {
        & $keytool -genkeypair -alias hondatrip -keyalg RSA -keysize 3072 -validity 15000 -dname 'CN=HondaTrip' -storetype PKCS12 -keystore $store -storepass:env HT_KEYTOOL_PASS
        Assert-CommandSuccess 'Generate signing key'
    }
    & $keytool -exportcert -alias hondatrip -storetype PKCS12 -keystore $store -storepass:env HT_KEYTOOL_PASS -file $cert
    Assert-CommandSuccess 'Read certificate'
    Remove-Item Env:HT_KEYTOOL_PASS
    $hash = (Get-FileHash -LiteralPath $cert -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($pin -and $hash -ne $pin) { throw 'Different key! GitHub secrets were not modified.' }
    if (!$pin) {
        # No "sha" is supplied, so an existing file can never be overwritten here.
        $publicData = [Convert]::ToBase64String([Text.Encoding]::ASCII.GetBytes($hash + [char]10))
        gh api --method PUT "repos/$repo/contents/$pinPath" -f 'message=Pin public Android signing certificate' -f "content=$publicData" -f 'branch=main' --silent
        Assert-CommandSuccess 'Pin public certificate'
    }
    [Convert]::ToBase64String([IO.File]::ReadAllBytes($store)) | gh secret set HONDATRIP_KEYSTORE_B64 --repo $repo
    Assert-CommandSuccess 'Upload keystore to Actions Secrets'
    $pass | gh secret set HONDATRIP_STORE_PASSWORD --repo $repo
    Assert-CommandSuccess 'Upload password to Actions Secrets'
    Write-Host "Signing configured. Back up $store privately. Keep the password separately."
} finally {
    Remove-Item Env:HT_KEYTOOL_PASS -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath $cert -Force -ErrorAction SilentlyContinue
    $pass = $null
    $secure.Dispose()
    if ($confirm) { $confirm.Dispose() }
}
if ($Publish) {
    gh workflow run android-release.yml --repo $repo --ref main
    Assert-CommandSuccess 'Start release'
    Write-Host "Check https://github.com/$repo/actions/workflows/android-release.yml"
}
