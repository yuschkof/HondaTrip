# Restore existing v1.0 credentials only. Never generate a new signing identity.
[CmdletBinding()]
param([string]$Store = (Join-Path $HOME '.android/debug.keystore'))

$ErrorActionPreference = 'Stop'
$env:GH_HOST = 'github.com'
$repo = 'yuschkof/HondaTrip'
$uri = "repos/$repo/environments/production"
if ((gh api user --jq .login) -ne 'yuschkof') { throw 'Expected owner account.' }
$envInfo = gh api $uri | ConvertFrom-Json
$rules = $envInfo.protection_rules | Where-Object type -EQ 'required_reviewers'
$reviewers = @($rules.reviewers)
$branches = gh api "$uri/deployment-branch-policies" | ConvertFrom-Json
if ($reviewers.Count -ne 1 -or $reviewers[0].reviewer.id -ne 61192109 -or
    !$envInfo.deployment_branch_policy.custom_branch_policies -or
    $branches.total_count -ne 1 -or $branches.branch_policies[0].name -ne 'main' -or
    $branches.branch_policies[0].type -ne 'branch') { throw 'Check production protections.' }

$java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/java.exe' } else { 'java.exe' }
& $java "$PSScriptRoot/tools/WrapHondaKey.java" $Store "$PSScriptRoot/signing.sha256"
if ($LASTEXITCODE -ne 0) { throw 'Signing restore failed. Check the original key and both secrets.' }
Write-Host 'Updated the two secrets in production.'
