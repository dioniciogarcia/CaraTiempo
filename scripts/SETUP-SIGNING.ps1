$ErrorActionPreference = 'Stop'
# The signing key is generated on the owner's PC. Nothing secret belongs in Git.
$repo = 'https://github.com/dioniciogarcia/CaraTiempo'
$backup = Join-Path $env:LOCALAPPDATA 'CaraTiempo\Signing'
$bundle = Join-Path $backup 'signing-bundle.json'
New-Item -ItemType Directory -Path $backup -Force | Out-Null
if (Test-Path $bundle) {
    Write-Host 'Existing signing backup found. Reusing it, not generating a new key.'
    $json = Get-Content -LiteralPath $bundle -Raw
    $saved = $json | ConvertFrom-Json
    if (-not $saved.keystore -or -not $saved.password -or $saved.sha256 -notmatch '^[a-f0-9]{64}$') { throw 'Existing backup is invalid. Restore it; do not replace your release key.' }
} else {
    Write-Host 'If you have previously configured CaraTiempo signing on another PC, STOP and restore that backup instead.'
    if ((Read-Host 'Type CREATE to generate your first permanent key') -cne 'CREATE') { throw 'Cancelled. No key created.' }
    $tempPfx = Join-Path $backup 'caratiempo-first-key.p12'
    if (Test-Path $tempPfx) { throw 'An incomplete signing backup exists. Do not overwrite it.' }
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    $random = New-Object byte[] 32
    $rng.GetBytes($random); $rng.Dispose()
    $password = -join ($random | ForEach-Object { $_.ToString('x2') })
    $secure = ConvertTo-SecureString $password -AsPlainText -Force
    $cert = New-SelfSignedCertificate -Type Custom -Subject 'CN=CaraTiempo Android Release' -KeyAlgorithm RSA -KeyLength 3072 -HashAlgorithm SHA256 -KeyUsage DigitalSignature -KeyExportPolicy Exportable -KeyFriendlyName 'CaraTiempo release' -CertStoreLocation 'Cert:\CurrentUser\My' -NotAfter (Get-Date).AddYears(30)
    Export-PfxCertificate -Cert $cert -FilePath $tempPfx -Password $secure -ChainOption EndEntityCertOnly -CryptoAlgorithmOption AES256_SHA256 | Out-Null
    $sha = [System.Security.Cryptography.SHA256]::Create()
    $fingerprint = -join ($sha.ComputeHash($cert.RawData) | ForEach-Object { $_.ToString('x2') }); $sha.Dispose()
    $json = @{keystore=[Convert]::ToBase64String([IO.File]::ReadAllBytes($tempPfx)); password=$password; sha256=$fingerprint} | ConvertTo-Json -Compress
    # Write out the only backup before deleting the temporary PFX.
    [IO.File]::WriteAllText($bundle,$json,(New-Object System.Text.UTF8Encoding($false)))
    Remove-Item -LiteralPath $tempPfx
    $password = $null; $secure = $null
}
Write-Host ''
Write-Host 'Your signing bundle is private. Back it up securely (not in GitHub, email or chat):'
Write-Host $bundle
Write-Host ''
Write-Host 'The bundle will be copied to your clipboard. Paste it ONLY into the GitHub Actions secret value field.'
Write-Host 'Secret name: CARATIEMPO_SIGNING_BUNDLE'
Write-Host 'Never replace an existing GitHub secret unless you are restoring this exact key.'
Set-Clipboard -Value $json
Start-Process "$repo/settings/secrets/actions/new"
Read-Host 'After saving the secret in GitHub, press Enter to clear the clipboard' | Out-Null
Set-Clipboard -Value ''
$json = $null
Write-Host 'Open the build workflow, select main and click Run workflow.'
Start-Process "$repo/actions/workflows/build.yml"
