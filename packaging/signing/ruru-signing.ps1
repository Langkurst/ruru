# Makes Ruru's update keys and signs a release with them, on the maker's own PC. Ruru installs an update only when the
# release's SHA256SUMS.txt is signed with one of the keys built into it (UpdateSignature.kt).
#
#   ruru-signing.ps1 keys       makes the two keys, once ("Make update keys.cmd" runs this)
#   ruru-signing.ps1 sign       checks the draft release, signs it, and offers to publish it ("Sign a release.cmd")
#   ruru-signing.ps1 selftest   tries the whole thing with throwaway keys; needs no GitHub and changes nothing
#
# The signing itself is OpenSSH's ssh-keygen, which comes with Windows. The private keys and their passphrases never leave
# this PC, and this script never reads either: ssh-keygen asks for the passphrase itself.
param(
    [ValidateSet('keys', 'sign', 'selftest')][string]$Action = 'sign',
    [string]$KeyFolder = (Join-Path $HOME 'Ruru update keys'),
    [string]$Tag,
    [string]$Repo = 'Langkurst/ruru'
)
$ErrorActionPreference = 'Stop'
$Namespace = 'ruru-update'
$Sums = 'SHA256SUMS.txt'
$KeysInApp = 'app/shared/src/desktopMain/kotlin/io/github/langkurst/ruru/app/update/UpdateSignature.kt'

function Stop-Here([string]$why) { throw "STOPPED: $why" }

function Find-Keygen {
    $found = Get-Command ssh-keygen -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($found) { return $found.Source }
    $git = 'C:\Program Files\Git\usr\bin\ssh-keygen.exe'
    if (Test-Path $git) { return $git }
    Stop-Here 'ssh-keygen is missing. In Windows, open Settings > System > Optional features and add OpenSSH Client.'
}

# Runs ssh-keygen in this window, so it can ask its own questions. $inputFile, when given, is fed to it byte for byte.
# On Windows cmd does the feeding: Windows PowerShell's own pipe can put a byte order mark in front, which breaks a signature.
function Invoke-Keygen([string]$arguments, [string]$inputFile, [switch]$Quiet) {
    $start = New-Object System.Diagnostics.ProcessStartInfo
    $start.FileName = $script:Keygen
    $start.Arguments = $arguments
    $start.UseShellExecute = $false
    $viaCmd = $inputFile -and $env:OS -eq 'Windows_NT'
    if ($viaCmd) {
        $start.FileName = $env:ComSpec
        $start.Arguments = "/d /s /c `"`"$($script:Keygen)`" $arguments < `"$inputFile`"`""
    } elseif ($inputFile) { $start.RedirectStandardInput = $true }
    if ($Quiet) { $start.RedirectStandardOutput = $true; $start.RedirectStandardError = $true }
    $process = [System.Diagnostics.Process]::Start($start)
    if ($inputFile -and -not $viaCmd) {
        $bytes = [System.IO.File]::ReadAllBytes($inputFile)
        $pipe = $process.StandardInput.BaseStream
        # ssh-keygen can stop reading early when it already knows the answer is no.
        try { $pipe.Write($bytes, 0, $bytes.Length); $pipe.Close() } catch [System.IO.IOException] { }
    }
    if ($Quiet) { $script:Said = ($process.StandardOutput.ReadToEnd() + $process.StandardError.ReadToEnd()).Trim() }
    $process.WaitForExit()
    return $process.ExitCode
}

# An OpenSSH private key says in its first bytes which cipher locks it; "none" means there is no passphrase.
function Test-Locked([string]$keyFile) {
    $body = ((Get-Content $keyFile) | Where-Object { $_ -notmatch '^-----' }) -join ''
    return -not $body.StartsWith('b3BlbnNzaC1rZXktdjEAAAAABG5vbmU')
}

function New-Key([string]$file, [string]$label, [switch]$NoPassphrase) {
    if (Test-Path $file) { Stop-Here "There is already a key at $file. Nothing was changed." }
    $extra = ''
    if ($NoPassphrase) { $extra = ' -q -N ""' }
    $code = Invoke-Keygen "-t ed25519 -a 200 -C `"$label`" -f `"$file`"$extra"
    if ($code -ne 0 -or -not (Test-Path $file)) { Stop-Here 'The key was not made.' }
}

function Sign-List([string]$list, [string]$keyFile) {
    $code = Invoke-Keygen "-Y sign -n $Namespace -f `"$keyFile`" `"$list`""
    if ($code -ne 0 -or -not (Test-Path "$list.sig")) { Stop-Here 'The list was not signed. Was the passphrase right?' }
}

# True when "$list.sig" is a signature of $list by one of $publicKeys.
function Test-Signature([string]$list, [string[]]$publicKeys) {
    $signers = "$list.signers"
    $lines = $publicKeys | ForEach-Object { 'ruru ' + (($_ -split ' ')[0..1] -join ' ') }
    [System.IO.File]::WriteAllText($signers, (($lines -join "`n") + "`n"))
    $code = Invoke-Keygen "-Y verify -f `"$signers`" -I ruru -n $Namespace -s `"$list.sig`"" -inputFile $list -Quiet
    Remove-Item -LiteralPath $signers
    return $code -eq 0
}

# Every file must be in the list with the right SHA-256, and every line of the list must have its file.
function Test-Files([string]$folder, [string]$version) {
    $listed = @{}
    foreach ($line in [System.IO.File]::ReadAllLines((Join-Path $folder $Sums))) {
        if (-not $line.Trim()) { continue }
        if ($line -notmatch '^([0-9a-f]{64}) [ *](\S+)$') { Stop-Here "This line of $Sums can't be read: $line" }
        if ($listed.ContainsKey($Matches[2])) { Stop-Here "$($Matches[2]) is in $Sums twice." }
        $listed[$Matches[2]] = $Matches[1]
    }
    $files = Get-ChildItem -LiteralPath $folder -File | Where-Object { $_.Name -notlike "$Sums*" }
    foreach ($file in $files) {
        if (-not $listed.ContainsKey($file.Name)) { Stop-Here "$($file.Name) is not in $Sums." }
        if ((Get-FileHash -LiteralPath $file.FullName -Algorithm SHA256).Hash -ne $listed[$file.Name]) { Stop-Here "$($file.Name) is not the file $Sums describes." }
        if (-not $file.Name.Contains($version)) { Stop-Here "$($file.Name) is not for version $version." }
        $listed.Remove($file.Name)
    }
    if ($listed.Count) { Stop-Here "Missing from the release: $($listed.Keys -join ', ')." }
    foreach ($kind in 'exe', 'msi', 'dmg', 'deb', 'rpm', 'apk', 'ipa') {
        if (-not ($files | Where-Object { $_.Extension -eq ".$kind" })) { Stop-Here "The release has no .$kind file yet. The iPhone file comes last; wait for the build to finish." }
    }
    return $files
}

function New-Scratch {
    $folder = Join-Path ([System.IO.Path]::GetTempPath()) ('ruru-signing-' + [guid]::NewGuid().ToString('N'))
    return (New-Item -ItemType Directory -Path $folder).FullName
}

function Invoke-Gh {
    $out = & gh @args
    if ($LASTEXITCODE -ne 0) { Stop-Here "GitHub's gh tool failed: gh $($args -join ' ')" }
    return $out
}

function Make-Keys {
    if (-not (Test-Path $KeyFolder)) { New-Item -ItemType Directory -Path $KeyFolder | Out-Null }
    $made = @()
    foreach ($name in 'ruru-update-main', 'ruru-update-spare') {
        $file = Join-Path $KeyFolder $name
        Write-Host ''
        Write-Host "Making $name. Type a long passphrase you'll remember, then type it again. Nothing shows while you type."
        New-Key $file $name
        if (-not (Test-Locked $file)) {
            Remove-Item -LiteralPath $file, "$file.pub"
            Stop-Here "$name had no passphrase, so it was thrown away. Run this again and type one."
        }
        $made += (Get-Content "$file.pub" -Raw).Trim()
    }
    [System.IO.File]::WriteAllText((Join-Path $KeyFolder 'SEND THESE.txt'), (($made -join "`r`n") + "`r`n"))
    Write-Host ''
    Write-Host 'Done. These two lines are public and safe to send. They are also saved in SEND THESE.txt:'
    Write-Host ''
    $made | ForEach-Object { Write-Host $_ }
    Write-Host ''
    Write-Host "Now copy ruru-update-spare to a USB stick, then delete it from $KeyFolder."
    Write-Host 'Send only what is in SEND THESE.txt. Never send anything else from that folder: the private keys are in it.'
}

function Sign-Release {
    if (-not (Get-Command gh -ErrorAction SilentlyContinue)) { Stop-Here "GitHub's gh tool is missing. Install it with: winget install GitHub.cli   then sign in with: gh auth login" }
    $key = Join-Path $KeyFolder 'ruru-update-main'
    if (-not (Test-Path $key)) { $key = Join-Path $KeyFolder 'ruru-update-spare' }
    if (-not (Test-Path $key)) { Stop-Here "No key in $KeyFolder." }

    if (-not $Tag) {
        $drafts = @(Invoke-Gh api "repos/$Repo/releases?per_page=30" --jq '.[] | select(.draft) | .tag_name')
        if ($drafts.Count -eq 0) { Stop-Here 'There is no draft release to sign.' }
        if ($drafts.Count -gt 1) { Stop-Here "There is more than one draft: $($drafts -join ', '). Delete the old ones, or name one with -Tag." }
        $Tag = $drafts[0]
    }
    if ($Tag -notmatch '^v\d+(\.\d+)+$') { Stop-Here "$Tag is not a version tag." }
    $version = $Tag.Substring(1)
    $place = Invoke-Gh api "repos/$Repo/compare/main...$Tag" --jq .status
    if ($place -notin 'identical', 'behind') { Stop-Here "$Tag was not made from the main branch." }

    $folder = New-Scratch
    try {
        Write-Host "Downloading the files of $Tag to check them. This can take a few minutes."
        Invoke-Gh release download $Tag -R $Repo -D $folder | Out-Null
        $list = Join-Path $folder $Sums
        if (-not (Test-Path $list)) { Stop-Here "The release has no $Sums." }
        if (Test-Path "$list.sig") { Remove-Item -LiteralPath "$list.sig" }
        $files = Test-Files $folder $version

        # The keys the released app itself trusts, read from the code the tag points at.
        $code = (Invoke-Gh api "repos/$Repo/contents/$($KeysInApp)?ref=$Tag" -H 'Accept: application/vnd.github.raw') -join "`n"
        $trusted = @([regex]::Matches($code, '"(ssh-ed25519 [A-Za-z0-9+/=]+)[^"]*"') | ForEach-Object { $_.Groups[1].Value })
        if ($trusted.Count -eq 0) { Stop-Here "$Tag has no update keys built in." }

        Write-Host ''
        Write-Host "Ruru $version, $($files.Count) files, all matching $Sums`:"
        $files | ForEach-Object { Write-Host "  $($_.Name)" }
        Write-Host ''
        Write-Host 'Only sign a release you started yourself. If this one is a surprise, close this window.'
        if ((Read-Host "Type $version to sign it") -ne $version) { Stop-Here 'Nothing was signed.' }

        Sign-List $list $key
        if (-not (Test-Signature $list $trusted)) { Stop-Here "That key isn't one $Tag trusts, so Ruru would refuse the update. Nothing was uploaded. ssh-keygen said: $($script:Said)" }
        Invoke-Gh release upload $Tag "$list.sig" -R $Repo --clobber | Out-Null

        # What people will download must be exactly what was signed.
        $back = New-Scratch
        try {
            Invoke-Gh release download $Tag -R $Repo -D $back -p "$Sums*" | Out-Null
            $same = (Get-FileHash (Join-Path $back $Sums)).Hash -eq (Get-FileHash $list).Hash
            if (-not $same -or -not (Test-Signature (Join-Path $back $Sums) $trusted)) { Stop-Here 'The release changed while it was being signed. Do not publish it.' }
        } finally { Remove-Item -LiteralPath $back -Recurse }

        Write-Host ''
        Write-Host "Signed. Ruru $version is still a draft."
        if ((Read-Host 'Type publish to put it live now, or press Enter to leave it as a draft') -eq 'publish') {
            Invoke-Gh release edit $Tag -R $Repo --draft=false | Out-Null
            Write-Host "Ruru $version is live."
        }
    } finally { Remove-Item -LiteralPath $folder -Recurse }
}

function Test-Everything {
    function Must([bool]$ok, [string]$what) { if (-not $ok) { Stop-Here "Self-test failed: $what. ssh-keygen last said: $($script:Said)" }; Write-Host "  ok  $what" }
    function Must-Stop([scriptblock]$run, [string]$what) {
        $stopped = $false
        try { & $run | Out-Null } catch { $stopped = "$_" -like 'STOPPED:*' }
        Must $stopped $what
    }
    $folder = New-Scratch
    try {
        $one = Join-Path $folder 'one'; $two = Join-Path $folder 'two'
        New-Key $one 'test' -NoPassphrase
        New-Key $two 'test' -NoPassphrase
        Must (-not (Test-Locked $one)) 'a key with no passphrase is noticed'
        Must-Stop { New-Key $one 'test' -NoPassphrase } 'an existing key is never replaced'
        $public1 = (Get-Content "$one.pub" -Raw).Trim(); $public2 = (Get-Content "$two.pub" -Raw).Trim()

        $release = (New-Item -ItemType Directory -Path (Join-Path $folder 'release')).FullName
        $lines = foreach ($name in 'Ruru-9.8.7-setup.exe', 'Ruru-9.8.7.msi', 'Ruru-9.8.7-macos-arm64.dmg', 'ruru_9.8.7_amd64.deb', 'ruru-9.8.7-1.x86_64.rpm', 'ruru-9.8.7.apk', 'Ruru-9.8.7.ipa') {
            $file = Join-Path $release $name
            [System.IO.File]::WriteAllText($file, "pretend $name")
            (Get-FileHash $file -Algorithm SHA256).Hash.ToLower() + "  $name"
        }
        $list = Join-Path $release $Sums
        [System.IO.File]::WriteAllText($list, (($lines -join "`n") + "`n"))
        Must (@(Test-Files $release '9.8.7').Count -eq 7) 'a complete release passes'
        Must-Stop { Test-Files $release '9.8.8' } 'files for another version are refused'

        Sign-List $list $one
        Must (Test-Signature $list @($public1, $public2)) 'the signature is good'
        Must (-not (Test-Signature $list @($public2))) 'a key that is not trusted is refused'
        [System.IO.File]::AppendAllText($list, 'x')
        Must (-not (Test-Signature $list @($public1))) 'a changed list is refused'
        [System.IO.File]::WriteAllText($list, (($lines -join "`n") + "`n"))

        $ipa = Join-Path $release 'Ruru-9.8.7.ipa'
        [System.IO.File]::WriteAllText($ipa, 'swapped')
        Must-Stop { Test-Files $release '9.8.7' } 'a swapped file is refused'
        Remove-Item -LiteralPath $ipa
        Must-Stop { Test-Files $release '9.8.7' } 'a missing file is refused'
        [System.IO.File]::WriteAllText($list, ((($lines | Select-Object -First 6) -join "`n") + "`n"))
        Must-Stop { Test-Files $release '9.8.7' } 'a release without the iPhone file is refused'
        Write-Host 'Self-test passed.'
    } finally { Remove-Item -LiteralPath $folder -Recurse }
}

try {
    $script:Keygen = Find-Keygen
    switch ($Action) {
        'keys' { Make-Keys }
        'sign' { Sign-Release }
        'selftest' { Test-Everything }
    }
} catch {
    Write-Host ''
    Write-Host "$_" -ForegroundColor Red
    exit 1
}
