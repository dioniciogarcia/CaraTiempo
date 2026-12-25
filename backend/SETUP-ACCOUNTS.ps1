$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
Write-Host 'Checking account secret for the existing Worker. Do not rotate an existing secret.'
$raw = & npx.cmd wrangler secret list --format json
if ($LASTEXITCODE -ne 0) { throw 'Cannot verify existing secrets. No changes were made.' }
try { $items = ($raw -join "`n") | ConvertFrom-Json } catch { throw 'Could not parse the secret list. No changes were made.' }
if ($items | Where-Object { $_.name -eq 'ACCOUNT_PEPPER' }) {
    Write-Host 'Account secret already exists; leaving it unchanged.'
} else {
    $secret = & node -e "process.stdout.write(require('crypto').randomBytes(32).toString('hex'))"
    if ($LASTEXITCODE -ne 0 -or $secret.Length -ne 64) { throw 'Secret generation failed.' }
    $secret | & npx.cmd wrangler secret put ACCOUNT_PEPPER
    $secret = $null
    if ($LASTEXITCODE -ne 0) { throw 'Secret setup failed. Check the Worker dashboard before retrying.' }
    Write-Host 'Account secret configured.'
}
