# make_release_key.ps1 - create Wayfinder's RELEASE signing key, once, OUTSIDE the repo.
# You type the password here (twice); it reaches keytool through an environment variable
# (keytool's -storepass:env), never its command line, which other programs can read. It is
# stored only in %USERPROFILE%\.wayfinder\release.properties, which the Gradle build reads.
#
# LOSING THIS KEY = NO UPDATES FOR EXISTING INSTALLS, EVER. After running it, back up the
# whole %USERPROFILE%\.wayfinder folder in TWO places (e.g. an encrypted USB key + your
# password manager's file vault). Never commit it, never put it in cloud storage unencrypted.
$ErrorActionPreference = "Stop"
$dir = if ($env:WAYFINDER_KEY_DIR) { $env:WAYFINDER_KEY_DIR } else { Join-Path $env:USERPROFILE ".wayfinder" }
$ks = Join-Path $dir "wayfinder-release.jks"
if (Test-Path $ks) { Write-Host "A release key already exists: $ks - not overwriting it."; exit 1 }
$keytool = "C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe"
$sp = Read-Host "Choose the keystore password (min 8 characters)" -AsSecureString
$sp2 = Read-Host "Type it again" -AsSecureString
$b1 = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($sp)
$b2 = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($sp2)
try {
    $plain = [Runtime.InteropServices.Marshal]::PtrToStringAuto($b1)
    $again = [Runtime.InteropServices.Marshal]::PtrToStringAuto($b2)
    if ($plain -cne $again) { Write-Host "The two passwords differ."; exit 1 }
    if ($plain.Length -lt 8) { Write-Host "Too short."; exit 1 }
    # release.properties is read by Gradle as java.util.Properties: a backslash is an escape, spaces
    # at the start are dropped, and the ascii file turns any other character into '?'. Such a
    # password would make a key the build can never open, so refuse it before keytool runs.
    if ($plain -cnotmatch '^[\x21-\x7E]([\x20-\x7E]*[\x21-\x7E])?$' -or $plain.Contains('\')) {
        Write-Host "Use plain keyboard characters only (A-Z, a-z, 0-9, symbols), no backslash and no space at the start or end."; exit 1
    }
    New-Item -ItemType Directory -Force $dir | Out-Null
    $env:WF_KS_PASS = $plain
    & $keytool -genkeypair -v -keystore $ks -alias wayfinder -keyalg RSA -keysize 4096 -validity 36500 `
        '-storepass:env' WF_KS_PASS '-keypass:env' WF_KS_PASS -dname "CN=Wayfinder, O=Wayfinder"
    if ($LASTEXITCODE -ne 0) { Write-Host "keytool failed ($LASTEXITCODE): no key made."; exit 1 }
@"
storeFile=$($ks -replace '\\','/')
storePassword=$plain
keyAlias=wayfinder
keyPassword=$plain
"@ | Set-Content -Encoding ascii (Join-Path $dir "release.properties")
    # Read the password back from the file and open the keystore with it, the way the build will.
    $line = Get-Content -Encoding ascii (Join-Path $dir "release.properties") | Where-Object { $_.StartsWith("storePassword=") } | Select-Object -First 1
    $env:WF_KS_CHECK = if ($line) { $line.Substring("storePassword=".Length) } else { "" }
    & $keytool -list -keystore $ks '-storepass:env' WF_KS_CHECK | Out-Null
    if ($LASTEXITCODE -ne 0 -or $env:WF_KS_CHECK -cne $plain) {
        Write-Host "release.properties does not open the new key. Delete $dir and run this again."; exit 1
    }
    Write-Host ""
    Write-Host "Done: $ks"
    Write-Host "Certificate fingerprint (publish this with every release):"
    & $keytool -list -v -keystore $ks '-storepass:env' WF_KS_PASS | Select-String "SHA ?256:"   # "SHA 256:" in a French keytool
    Write-Host ""
    Write-Host "NOW back up $dir in two places."
} finally {
    Remove-Item Env:WF_KS_PASS -ErrorAction SilentlyContinue
    Remove-Item Env:WF_KS_CHECK -ErrorAction SilentlyContinue
    $plain = $null; $again = $null
    [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($b1)
    [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($b2)
}
