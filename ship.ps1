# Check, build, commit, push and send the app in one command.
#   .\ship.ps1 "What changed"            all steps
#   .\ship.ps1 "What changed" -NoPush    no push
#   .\ship.ps1 -CheckOnly                lint, test and build only
#   .\ship.ps1 "What changed" -NoBump    keep the version
# A change in app\ gets a new version: code + 1 and name + 0.1.
# The script stops at the first step that fails. Nothing is committed before lint, test and build are good.
param([string]$Message, [switch]$NoPush, [switch]$NoSend, [switch]$NoBump, [switch]$CheckOnly)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
if (-not $Message -and -not $CheckOnly) { throw 'Give a commit message: .\ship.ps1 "What changed"' }
$env:GIT_TERMINAL_PROMPT = '0'; $env:PYTHONUTF8 = '1'
$logs = Join-Path $PSScriptRoot 'build\ship'; New-Item -ItemType Directory -Force $logs | Out-Null

# Runs one program with a time limit. Shows the end of its log if it fails.
function Invoke-Step([string]$Name, [int]$Seconds, [string]$File, [string[]]$Arguments) {
  Write-Host "== $Name" -ForegroundColor Cyan
  $log = Join-Path $logs "$($Name -replace '\W+', '-').txt"; $t = Get-Date
  $p = Start-Process $File -ArgumentList $Arguments -NoNewWindow -PassThru -RedirectStandardOutput $log -RedirectStandardError "$log.err"
  $null = $p.Handle  # without this line, ExitCode stays empty
  if (-not $p.WaitForExit($Seconds * 1000)) { taskkill /PID $p.Id /T /F | Out-Null; throw "$Name did not end in $Seconds s. See $log" }
  if ($p.ExitCode) { Get-Content $log, "$log.err" -Tail 25; throw "$Name failed. See $log" }
  Write-Host ("   good, {0:N0} s" -f ((Get-Date) - $t).TotalSeconds)
}

# Android Gradle Plugin 8.7 needs JDK 17 to 23.
$jdk = Get-ChildItem "$env:USERPROFILE\.jdks\jdk-21*" -Directory -ErrorAction Ignore | Select-Object -Last 1
if ($jdk) { $env:JAVA_HOME = $jdk.FullName }

# A second run after a failure does not increase the version again: it compares with the last commit.
$gradle = 'app\build.gradle'; $code = { param($t) [int][regex]::Match($t, 'versionCode (\d+)').Groups[1].Value }
$text = Get-Content $gradle -Raw
if (-not $CheckOnly -and -not $NoBump -and (git status --porcelain -- app) -and (& $code $text) -eq (& $code ((git show HEAD:app/build.gradle) -join "`n"))) {
  $old = [regex]::Match($text, "versionName '(\d+)\.(\d+)'").Groups; $new = "$($old[1].Value).$([int]$old[2].Value + 1)"
  if ($old.Count -ne 3) { throw 'versionName is not in the form 1.2' }
  $text = $text -replace 'versionCode \d+', "versionCode $((& $code $text) + 1)" -replace "versionName '[^']+'", "versionName '$new'"
  [IO.File]::WriteAllText((Resolve-Path $gradle), $text)
  $main = Resolve-Path 'app\src\main\java\app\puddlewink\MainActivity.java'
  [IO.File]::WriteAllText($main, ([IO.File]::ReadAllText($main) -replace 'Puddlewink/[\d.]+ \(Android\)', "Puddlewink/$new (Android)"))
  Write-Host "== Version $new" -ForegroundColor Cyan
}

foreach ($js in Get-ChildItem app\src\main\assets\www\*.js) {
  Get-Content $js -Raw | node --input-type=module --check -
  if ($LASTEXITCODE) { throw "$($js.Name) has a syntax error." }
}
Invoke-Step 'Test' 120 'python' @('tools\page_test.py')
Get-Content "$logs\Test.txt"
Invoke-Step 'Test the games' 240 'python' @('tools\games_test.py')
Get-Content "$logs\Test-the-games.txt"
Invoke-Step 'Lint and build' 900 "$PSScriptRoot\gradlew.bat" @('--no-daemon', '--console=plain', 'lintDebug', 'assembleDebug')
Get-Content app\build\reports\lint-results-debug.txt -Tail 1
$apk = Get-Item app\build\outputs\apk\debug\app-debug.apk
if ($CheckOnly) { Write-Host "Good. APK: $apk"; return }

Write-Host '== Commit' -ForegroundColor Cyan
git add -A; if ($LASTEXITCODE) { throw 'git add failed.' }
$names = @(git diff --cached --name-only)
$secret = $names | Where-Object { $_ -match '(^|/)(\.env|.*\.(jks|keystore|p12|pem|key)|.*(token|secret|credential).*)$' }
if ($secret) { git reset -q; throw "These files can hold secrets, so nothing was committed: $($secret -join ', ')" }
if ($names) { $names | ForEach-Object { "   $_" }; git commit -q -m $Message; if ($LASTEXITCODE) { throw 'git commit failed.' } } else { Write-Host '   no changes' }
$branch = git rev-parse --abbrev-ref HEAD; $hash = git rev-parse --short HEAD
Write-Host "   $hash on $branch"

if (-not $NoPush) {
  Invoke-Step 'Fetch' 60 'git' @('fetch', '--quiet', 'origin')
  if (git ls-remote --heads origin $branch) {
    $behind = [int](git rev-list --count "HEAD..origin/$branch")
    if ($behind) { throw "GitHub has $behind commits that this PC does not have. Pull them first. Nothing was pushed." }
  }
  Invoke-Step 'Push' 90 'git' @('push', '-u', 'origin', $branch)
}

if (-not $NoSend) {
  $version = [regex]::Match((Get-Content $gradle -Raw), "versionName '([^']+)'").Groups[1].Value
  $send = "$env:USERPROFILE\orca-local\send-file.ps1"
  if (Test-Path $send) { & $send -Path $apk.FullName -Name "puddlewink-$version-$hash.apk" -Title "Puddlewink $version, $hash" } else { Write-Host "No send script on this PC. APK: $apk" }
}
Write-Host 'All steps are good.' -ForegroundColor Green
