# Merilis versi baru Firch ke GitHub Releases, supaya HP bisa memperbarui lewat tombol "Cek pembaruan".
#
# Pemakaian (dari folder firch):
#   .\release.ps1 "catatan pembaruan"
#
# Yang dilakukan: menaikkan versi (0.2 -> 0.3), build APK, commit + push kode,
# lalu membuat rilis GitHub dengan Firch.apk terlampir.
# Butuh: GitHub CLI (gh) yang sudah login, dan folder ini sudah terhubung ke repo GitHub.

param([string]$Notes = "")
# "Continue": Gradle dan git menulis peringatan ke stderr; hasilnya dicek lewat $LASTEXITCODE.
$ErrorActionPreference = "Continue"
Set-Location $PSScriptRoot

if (-not (Get-Command gh -ErrorAction SilentlyContinue) -and (Test-Path "C:\Program Files\GitHub CLI\gh.exe")) {
    $env:Path = "C:\Program Files\GitHub CLI;" + $env:Path
}
if (-not (Get-Command gh -ErrorAction SilentlyContinue)) {
    throw "GitHub CLI (gh) belum terpasang. Pasang dengan: winget install GitHub.cli, lalu jalankan: gh auth login"
}

# Repo GitHub yang akan dicek oleh aplikasi.
$repo = gh repo view --json nameWithOwner -q .nameWithOwner
if ($LASTEXITCODE -ne 0 -or -not $repo) { throw "Folder ini belum terhubung ke repo GitHub." }

# Tulis repo ke gradle.properties supaya ikut tertanam di APK.
$propsPath = "gradle.properties"
$props = Get-Content $propsPath | Where-Object { $_ -notmatch '^firch\.updateRepo=' }
$props += "firch.updateRepo=$repo"
[IO.File]::WriteAllLines((Resolve-Path $propsPath), $props)

# Tes pemahaman kalimat dulu: kalau ada yang rusak, jangan dirilis.
.\gradlew.bat testReleaseUnitTest
if ($LASTEXITCODE -ne 0) { throw "Tes gagal, rilis dibatalkan. Lihat app\build\reports\tests\testReleaseUnitTest\index.html" }

if (-not (Test-Path "keystore.properties")) {
    Write-Host "Peringatan: keystore.properties tidak ada, APK ditandatangani dengan kunci debug." -ForegroundColor Yellow
}

# Naikkan versi.
$gradlePath = Resolve-Path "app\build.gradle.kts"
$gradle = [IO.File]::ReadAllText($gradlePath)
$code = [int]([regex]::Match($gradle, 'versionCode = (\d+)').Groups[1].Value) + 1
$oldName = [regex]::Match($gradle, 'versionName = "([^"]+)"').Groups[1].Value
$parts = $oldName.Split('.')
$parts[-1] = [string]([int]$parts[-1] + 1)
$name = $parts -join '.'
$gradle = $gradle -replace 'versionCode = \d+', "versionCode = $code"
$gradle = $gradle -replace 'versionName = "[^"]+"', "versionName = `"$name`""
[IO.File]::WriteAllText($gradlePath, $gradle)
Write-Host "Versi: $oldName -> $name" -ForegroundColor Cyan

# Build.
.\gradlew.bat assembleRelease
if ($LASTEXITCODE -ne 0) { throw "Build gagal." }
Copy-Item "app\build\outputs\apk\release\app-release.apk" "Firch.apk" -Force

# Simpan kode ke GitHub, lalu buat rilis.
git add -A
git commit -m "Firch $name" | Out-Null
git push -u origin HEAD
if ($LASTEXITCODE -ne 0) { throw "git push gagal." }

if (-not $Notes) { $Notes = "Firch versi $name" }
gh release create "v$name" "Firch.apk" --title "Firch $name" --notes $Notes
if ($LASTEXITCODE -ne 0) { throw "Gagal membuat rilis GitHub." }

Write-Host "Selesai: Firch $name sudah dirilis. Di HP, buka Firch dan tekan 'Perbarui ke v$name'." -ForegroundColor Green
