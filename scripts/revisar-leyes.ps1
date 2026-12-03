# Monthly review of the legal docs in docs/legal (run by the Windows task "InfinityClinic-RevisarLeyes").
# Claude follows docs/legal/REVISION.md: it checks every source, updates the docs and logs the result.
# Edits are limited to docs/legal; the full transcript goes to %LOCALAPPDATA%\InfinityClinic\legal-review.
# Unattended runs need a long-lived token (`claude setup-token`) stored in the user variable
# CLAUDE_CODE_OAUTH_TOKEN; a normal sign-in expires and the run would fail silently.
$ErrorActionPreference = 'Stop'
$repo = Split-Path $PSScriptRoot -Parent
Set-Location $repo

$logDir = Join-Path $env:LOCALAPPDATA 'InfinityClinic\legal-review'
New-Item -ItemType Directory -Force $logDir | Out-Null
$log = Join-Path $logDir ("{0:yyyy-MM-dd}.log" -f (Get-Date))

$prompt = 'Haz la revisión periódica de la normativa siguiendo docs/legal/REVISION.md al pie de la letra. Hoy es ' +
    (Get-Date -Format 'yyyy-MM-dd') + '.'

# No --permission-mode: anything outside this allow-list is denied in print mode.
claude -p $prompt `
    --allowedTools 'Read' 'Glob' 'Grep' 'WebSearch' 'WebFetch' 'Agent' `
        'Edit(docs/legal/**)' 'Bash(pdftotext:*)' `
    --disallowedTools 'Bash(git:*)' `
    *>&1 | Tee-Object -FilePath $log
