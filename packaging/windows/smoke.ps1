param([Parameter(Mandatory=$true)][string]$Package)
$ErrorActionPreference = 'Stop'
$msi = (Resolve-Path $Package).Path
$registry = 'HKCU:\Software\Classes\Applications\Android XML Viewer.exe'
$temporary = Join-Path ([System.IO.Path]::GetTempPath()) ([System.Guid]::NewGuid().ToString())
$java = Join-Path $env:JAVA_HOME 'bin\java.exe'
$verification = (Resolve-Path 'packaging\VerifyPng.java').Path
$layout = (Resolve-Path 'samples\demo\res\layout\hello.xml').Path
$msiexec = Join-Path $env:SystemRoot 'System32\msiexec.exe'
New-Item -ItemType Directory $temporary | Out-Null
try {
    $install = Start-Process -FilePath $msiexec -ArgumentList @('/i', ('"{0}"' -f $msi), '/qn', '/norestart') -Wait -PassThru
    if ($install.ExitCode -ne 0) { throw "MSI install failed with exit code $($install.ExitCode)" }
    $command = (Get-Item "$registry\shell\open\command").GetValue('')
    $launcher = [regex]::Match($command, '^"([^"]+)" "%1"$').Groups[1].Value
    if (!$launcher -or !(Test-Path $launcher -PathType Leaf)) { throw "Open With launcher registration is missing" }
    $types = (Get-Item "$registry\SupportedTypes").GetValueNames()
    if ('.xml' -notin $types -or '.svg' -notin $types) { throw "Open With document types are missing" }
    $app = Split-Path $launcher
    if (!(Test-Path "$app\runtime\lib\modules")) { throw "Bundled JVM modules are missing" }
    $bundle = "$app\app\resources\layout-engine"
    foreach ($file in @('layoutlib\runtime\build.prop', 'layoutlib\runtime\data\fonts\fonts.xml', 'layoutlib\framework\res\values\attrs.xml')) {
        if (!(Test-Path "$bundle\$file")) { throw "Missing runtime payload $file" }
    }
    if (!(Get-ChildItem "$bundle\lib\paparazzi-*.jar")) { throw 'Missing Paparazzi' }
    $png = Join-Path $temporary 'render.png'
    $env:JAVA_HOME = $null
    $env:ANDROID_HOME = $null
    $env:ANDROID_SDK_ROOT = $null
    $env:Path = Join-Path $env:SystemRoot 'System32'
    $smoke = Start-Process -FilePath $launcher -ArgumentList @('--smoke-render', ('"{0}"' -f $layout), ('"{0}"' -f $png)) -Wait -PassThru
    if ($smoke.ExitCode -ne 0) { throw "MSI launcher failed with exit code $($smoke.ExitCode)" }
    & $java $verification $png
    if ($LASTEXITCODE -ne 0) { throw 'MSI launcher image verification failed' }
} finally {
    $uninstall = Start-Process -FilePath $msiexec -ArgumentList @('/x', ('"{0}"' -f $msi), '/qn', '/norestart') -Wait -PassThru
    Remove-Item -Path $temporary -Recurse -Force
    if ($uninstall.ExitCode -ne 0 -or (Test-Path $registry)) { throw 'MSI uninstall did not remove its Open With entries' }
}
