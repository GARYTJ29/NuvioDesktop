# Downloads the NVIDIA files Nuvio's frame generation needs, straight from NVIDIA:
#
#   VFG   5 DLLs, about 190 MB, from NVIDIA's nvidia-vfx package on pypi.nvidia.com
#   DLSS  nvngx_dlssg.dll, about 10 MB, from github.com/NVIDIA/DLSS
#
# They are NVIDIA's files under NVIDIA's licences (saved beside them: read them),
# so Nuvio neither contains nor redistributes them. Without them the player simply
# has no frame generation.
#
# Get-NVIDIA-FrameGen.cmd runs this. In the source folder the files go to vendor\,
# where scripts\build.bat picks them up. Next to NuvioDesktop.exe they go right
# there, and are used from the next start.
param(
    # Only one of the two.
    [ValidateSet('All', 'VFG', 'DLSS')][string]$Only = 'All',
    # Download again even if the files are there.
    [switch]$Force
)
$ErrorActionPreference = 'Stop'
[Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12

# Keep DLSS in step with the SDK nuvio_fg.dll was built against (MPVKit/Windows/FrameGen).
$dlssTag = 'v310.9.16'
$vfgPackage = 'https://pypi.nvidia.com/nvidia-vfx/nvidia_vfx-0.2.0.0-cp311-cp311-win_amd64.whl'
$vfgDlls = 'cudart64_12.dll', 'NVCVImage.dll', 'nvngxruntime.dll', 'NVVideoEffects.dll', 'nvVFXVideoFrameGeneration.dll'

$app = $PSScriptRoot
if ((Test-Path (Join-Path $app 'NuvioDesktop.exe')) -or (Test-Path (Join-Path $app 'Nuvio.exe'))) {
    $vfgDir = Join-Path $app 'nvidia-vfg'
    $dlssDll = Join-Path $app 'nvngx_dlssg.dll'
    $dlssLicense = Join-Path $app 'nvngx_dlssg.LICENSE.txt'
    $next = 'Restart Nuvio to use them.'
} else {
    $vendor = Join-Path (Split-Path $PSScriptRoot) 'vendor'
    $vfgDir = Join-Path $vendor 'nvidia-vfg'
    $dlssDll = Join-Path $vendor 'dlss-sdk\lib\Windows_x86_64\rel\nvngx_dlssg.dll'
    $dlssLicense = Join-Path $vendor 'dlss-sdk\LICENSE.txt'
    $next = 'Run scripts\build.bat to put them into dist\NuvioDesktop.'
}

function Get-File([string]$Url, [string]$To, [string]$Range = '', [switch]$Quiet) {
    New-Item -ItemType Directory -Force (Split-Path $To) | Out-Null
    $curl = @('--location', '--fail', '--show-error', '--retry', '3', '--output', $To)
    if ($Range) { $curl += '--range', $Range }
    if ($Quiet) { $curl += '--silent' } else { $curl += '--progress-bar' }
    & curl.exe @curl $Url
    if ($LASTEXITCODE -ne 0) { throw "could not download $Url (curl error $LASTEXITCODE)" }
}

# Bytes $First..$Last of a file on a server.
function Get-Bytes([string]$Url, [long]$First, [long]$Last) {
    $temp = [IO.Path]::GetTempFileName()
    try {
        Get-File $Url $temp "$First-$Last" -Quiet
        $bytes = [IO.File]::ReadAllBytes($temp)
        if ($bytes.Length -ne $Last - $First + 1) { throw "$Url does not serve parts of the file" }
        , $bytes
    } finally { Remove-Item $temp -Force -ErrorAction SilentlyContinue }
}

# These DLLs are loaded into the player, so each must carry a valid signature
# from NVIDIA. That also proves the download is complete and unchanged.
function Assert-NvidiaSigned([string]$File, [string]$Name) {
    $signature = Get-AuthenticodeSignature -LiteralPath $File
    $signer = if ($signature.SignerCertificate) { $signature.SignerCertificate.Subject } else { 'nobody' }
    if ($signature.Status -ne 'Valid' -or $signer -notmatch 'O=NVIDIA Corporation') {
        throw "$Name is not validly signed by NVIDIA ($($signature.Status), signed by $signer). Nothing was installed from it."
    }
}

# The package is a 436 MB zip with much more in it. Its directory, at the end,
# tells where each file is, so only the wanted ones are downloaded.
function Get-Vfg {
    $head = (& curl.exe --silent --show-error --location --fail --head $vfgPackage) -join "`n"
    if ($LASTEXITCODE -ne 0) { throw "could not reach $vfgPackage" }
    [long]$length = ([regex]::Matches($head, '(?im)^content-length:\s*(\d+)') | Select-Object -Last 1).Groups[1].Value
    $tailLength = [Math]::Min($length, 1MB)
    $tail = Get-Bytes $vfgPackage ($length - $tailLength) ($length - 1)
    $end = -1
    for ($i = $tail.Length - 22; $i -ge 0; $i--) {
        if ($tail[$i] -eq 0x50 -and $tail[$i + 1] -eq 0x4b -and $tail[$i + 2] -eq 5 -and $tail[$i + 3] -eq 6) { $end = $i; break }
    }
    if ($end -lt 0) { throw 'the package has no zip directory' }
    [long]$directorySize = [BitConverter]::ToUInt32($tail, $end + 12)
    [long]$directoryAt = [BitConverter]::ToUInt32($tail, $end + 16)
    $directory = Get-Bytes $vfgPackage $directoryAt ($directoryAt + $directorySize - 1)

    $files = @()
    $at = 0
    while ($at + 46 -le $directory.Length -and [BitConverter]::ToUInt32($directory, $at) -eq 0x02014b50) {
        $nameLength = [BitConverter]::ToUInt16($directory, $at + 28)
        $path = [Text.Encoding]::UTF8.GetString($directory, $at + 46, $nameLength)
        $name = $path.Split('/')[-1]
        $isDll = $path -match '^nvvfx/libs/[^/]+$' -and $vfgDlls -contains $name
        $isLicense = $path -match '\.dist-info/licenses/.*[^/]$'
        if ($isDll -or $isLicense) {
            $files += [pscustomobject]@{
                Name = if ($isDll) { $name } else { Join-Path 'licenses' ($path -replace '^.*?/licenses/', '' -replace '/', '\') }
                IsDll = $isDll
                Method = [BitConverter]::ToUInt16($directory, $at + 10)
                Packed = [long][BitConverter]::ToUInt32($directory, $at + 20)
                Size = [long][BitConverter]::ToUInt32($directory, $at + 24)
                HeaderAt = [long][BitConverter]::ToUInt32($directory, $at + 42)
            }
        }
        $at += 46 + $nameLength + [BitConverter]::ToUInt16($directory, $at + 30) + [BitConverter]::ToUInt16($directory, $at + 32)
    }
    $absent = @($vfgDlls | Where-Object { $files.Name -notcontains $_ })
    if ($absent) { throw "the package has no $($absent -join ', ')" }

    # Everything lands in a side folder first, so a broken download never
    # leaves half a runtime behind.
    $side = "$vfgDir.part"
    Remove-Item $side -Recurse -Force -ErrorAction SilentlyContinue
    try {
        foreach ($file in $files) {
            if ($file.IsDll) { Write-Host ("  {0} ({1:N0} MB)" -f $file.Name, ($file.Packed / 1MB)) }
            $header = Get-Bytes $vfgPackage $file.HeaderAt ($file.HeaderAt + 29)
            if ([BitConverter]::ToUInt32($header, 0) -ne 0x04034b50) { throw "no zip entry for $($file.Name)" }
            $dataAt = $file.HeaderAt + 30 + [BitConverter]::ToUInt16($header, 26) + [BitConverter]::ToUInt16($header, 28)
            $target = Join-Path $side $file.Name
            $packed = "$target.packed"
            Get-File $vfgPackage $packed "$dataAt-$($dataAt + $file.Packed - 1)" -Quiet:($file.Packed -lt 5MB)
            if ($file.Method -eq 0) {
                Move-Item $packed $target -Force
            } elseif ($file.Method -eq 8) {
                $in = [IO.File]::OpenRead($packed)
                $out = [IO.File]::Create($target)
                try {
                    $inflate = New-Object IO.Compression.DeflateStream($in, [IO.Compression.CompressionMode]::Decompress)
                    $inflate.CopyTo($out)
                } finally { $out.Close(); $in.Close() }
                Remove-Item $packed -Force
            } else { throw "$($file.Name) is packed in an unknown way ($($file.Method))" }
            if ((Get-Item -LiteralPath $target).Length -ne $file.Size) { throw "$($file.Name) is incomplete" }
            if ($file.IsDll) { Assert-NvidiaSigned $target $file.Name }
        }
        New-Item -ItemType Directory -Force $vfgDir | Out-Null
        Copy-Item (Join-Path $side '*') $vfgDir -Recurse -Force
    } finally { Remove-Item $side -Recurse -Force -ErrorAction SilentlyContinue }
}

function Get-Dlss {
    $source = "https://raw.githubusercontent.com/NVIDIA/DLSS/$dlssTag"
    $part = "$dlssDll.part"
    try {
        Get-File "$source/lib/Windows_x86_64/rel/nvngx_dlssg.dll" $part
        Assert-NvidiaSigned $part 'nvngx_dlssg.dll'
        Get-File "$source/LICENSE.txt" $dlssLicense -Quiet
        Move-Item $part $dlssDll -Force
    } finally { Remove-Item $part -Force -ErrorAction SilentlyContinue }
}

try {
    if (-not (Get-Command curl.exe -ErrorAction SilentlyContinue)) { throw 'curl.exe is missing (it is part of Windows 10 and 11)' }
    if ($Only -ne 'DLSS') {
        Write-Host 'NVIDIA VFG (recommended for video, about 190 MB):'
        if (-not $Force -and -not ($vfgDlls | Where-Object { -not (Test-Path (Join-Path $vfgDir $_)) })) {
            Write-Host '  already there'
        } else { Get-Vfg; Write-Host "  saved to $vfgDir" }
    }
    if ($Only -ne 'VFG') {
        Write-Host 'NVIDIA DLSS frame generation (about 10 MB):'
        if (-not $Force -and (Test-Path $dlssDll)) {
            Write-Host '  already there'
        } else { Get-Dlss; Write-Host "  saved to $dlssDll" }
    }
    Write-Host ''
    Write-Host "Done. $next"
    Write-Host 'NVIDIA''s licences are saved beside the files.'
    exit 0
} catch {
    Write-Host ''
    Write-Host "Failed: $($_.Exception.Message)" -ForegroundColor Red
    if ($_.Exception -is [UnauthorizedAccessException]) {
        Write-Host 'This folder is protected: close Nuvio, then right-click Get-NVIDIA-FrameGen.cmd and choose "Run as administrator".'
    }
    exit 1
}
