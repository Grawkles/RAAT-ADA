param([Parameter(Mandatory = $true)][string]$Sdk)
$ErrorActionPreference = 'Stop'
$Sdk = [IO.Path]::GetFullPath($Sdk)
$toolsDir = Join-Path $Sdk 'cmdline-tools'
$manager = Get-ChildItem -Path "$toolsDir\*\bin\sdkmanager.bat" -ErrorAction SilentlyContinue |
    Select-Object -First 1 -ExpandProperty FullName

if (-not $manager) {
    # Archivo y huella del indice oficial repository2-3.xml de Google.
    $archive = 'commandlinetools-win-16111833_latest.zip'
    $expectedHash = '57d04f2d75eb8e8fffc5000a987e5de4b5a63e9d'
    $tempRoot = [IO.Path]::GetFullPath([IO.Path]::GetTempPath())
    $stage = Join-Path $tempRoot ("raat-sdk-" + [Guid]::NewGuid().ToString('N'))
    New-Item -ItemType Directory -Path $stage | Out-Null
    try {
        $zip = Join-Path $stage $archive
        Write-Host 'Descargando las herramientas de Android desde Google...'
        Invoke-WebRequest -UseBasicParsing -Uri "https://dl.google.com/android/repository/$archive" -OutFile $zip
        $sha1 = [Security.Cryptography.SHA1]::Create()
        try {
            $stream = [IO.File]::OpenRead($zip)
            try {
                $actualHash = [BitConverter]::ToString($sha1.ComputeHash($stream)).Replace('-', '')
            } finally {
                $stream.Dispose()
            }
        } finally {
            $sha1.Dispose()
        }
        if ($actualHash -ne $expectedHash) {
            throw 'El archivo descargado no coincide con el publicado por Google.'
        }
        Add-Type -AssemblyName System.IO.Compression.FileSystem
        [IO.Compression.ZipFile]::ExtractToDirectory($zip, $stage)
        $source = [IO.Path]::GetFullPath((Join-Path $stage 'cmdline-tools'))
        $destination = [IO.Path]::GetFullPath((Join-Path $toolsDir '16111833'))
        if ([IO.Path]::GetDirectoryName($source) -ne $stage -or
            [IO.Path]::GetDirectoryName($destination) -ne $toolsDir -or
            (Test-Path -LiteralPath $destination) -or
            -not (Test-Path -LiteralPath (Join-Path $source 'bin\sdkmanager.bat'))) {
            throw 'Revisa la carpeta cmdline-tools del SDK antes de continuar.'
        }
        New-Item -ItemType Directory -Force -Path $toolsDir | Out-Null
        Move-Item -LiteralPath $source -Destination $destination
        $manager = Join-Path $destination 'bin\sdkmanager.bat'
    } finally {
        $resolvedStage = [IO.Path]::GetFullPath($stage)
        if ([IO.Path]::GetDirectoryName($resolvedStage) -eq $tempRoot.TrimEnd('\') -and
            [IO.Path]::GetFileName($resolvedStage) -match '^raat-sdk-[0-9a-f]{32}$') {
            Remove-Item -LiteralPath $resolvedStage -Recurse -Force
        }
    }
}

Write-Host 'Instalando Android SDK Platform 35. Si Google muestra la licencia, revisala en esta ventana.'
$androidCli = Join-Path (Split-Path -Parent $manager) 'android.exe'
if (Test-Path -LiteralPath $androidCli -PathType Leaf) {
    & $androidCli "--sdk=$Sdk" sdk install 'platforms/android-35'
} else {
    # sdkmanager clasico usa punto y coma. El archivo evita que cmd.exe separe el nombre.
    $packageFile = [IO.Path]::GetTempFileName()
    try {
        [IO.File]::WriteAllText($packageFile, 'platforms;android-35', [Text.Encoding]::ASCII)
        & $manager "--sdk_root=$Sdk" "--package_file=$packageFile"
    } finally {
        [IO.File]::Delete($packageFile)
    }
}
if ($LASTEXITCODE -ne 0 -or -not (Test-Path -LiteralPath (Join-Path $Sdk 'platforms\android-35\android.jar'))) {
    throw 'Android SDK Platform 35 no quedo instalado.'
}
