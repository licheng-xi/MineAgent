param(
    [string]$VersionFolder = 'E:\.minecraft\versions\26.3-Fabric 0.20.1',
    [string]$Jdk = "$env:APPDATA\.minecraft\runtime\java-runtime-epsilon"
)
$ErrorActionPreference='Stop'
$folder = (Resolve-Path -LiteralPath $VersionFolder).Path
$name = Split-Path $folder -Leaf
$libs = Join-Path (Split-Path (Split-Path $folder -Parent) -Parent) 'libraries'
$profile = Get-Content -LiteralPath (Join-Path $folder "$name.json") -Raw | ConvertFrom-Json
$api = Join-Path $folder 'mods\fabric-api-0.165.2+26.3.jar'
$compiler=Join-Path $Jdk 'bin\javac.exe'
$java=Join-Path $Jdk 'bin\java.exe'
$jar=Join-Path $Jdk 'bin\jar.exe'
$out=Join-Path ([System.IO.Path]::GetTempPath()) ("MineAgent-"+[guid]::NewGuid().ToString("N").Substring(0,8))
New-Item -Type Directory -Path $out,"$out\classes","$out\tests"|Out-Null
Push-Location $out
try {
    & $jar xf $api META-INF/jars
    if ($LASTEXITCODE) {throw 'Fabric API extraction failed'}
    $deps=@((Join-Path $folder "$name.jar"),(Join-Path $libs 'net\fabricmc\fabric-loader\0.20.1\fabric-loader-0.20.1.jar'),"$out\META-INF\jars\*")
    foreach($lib in $profile.libraries) {
        $artifact=$lib.downloads.artifact.path
        if (!$artifact -and $lib.name -match '^net.fabricmc:sponge-mixin:(.+)$') {
            $artifact="net/fabricmc/sponge-mixin/$($Matches[1])/sponge-mixin-$($Matches[1]).jar"
        }
        if($artifact) {
            $file=Join-Path $libs $artifact
            if(Test-Path -LiteralPath $file) { $deps+=$file }
        }
    }
    $cp=$deps -join ';'
    & $compiler "-J-Duser.language=en" -Xlint:deprecation -encoding UTF-8 --release 25 -cp $cp -d classes -proc:none @(Get-ChildItem "$PSScriptRoot\src\*.java" | ForEach-Object { $_.FullName })
    if ($LASTEXITCODE) {throw 'Compilation failed'}
    & $compiler -encoding UTF-8 --release 25 -cp classes -d tests @(Get-ChildItem "$PSScriptRoot\test\*.java" | ForEach-Object { $_.FullName })
    if ($LASTEXITCODE) {throw 'Test compilation failed'}
    & $java -cp 'classes;tests' local.mineagent.RouteTest
    if ($LASTEXITCODE) {throw 'Tests failed'}
    & $java -Xmx256m -cp 'classes;tests' local.mineagent.MotionTest
    if ($LASTEXITCODE) {throw 'Motion tests failed'}
    Copy-Item -Path "$PSScriptRoot\src\*.json" -Destination classes
    $version=(Get-Content -LiteralPath classes\fabric.mod.json -Raw -Encoding UTF8|ConvertFrom-Json).version
    & $jar --create --file "MineAgent-$version-mc26.3.jar" -C classes .
    if ($LASTEXITCODE) {throw 'Packaging failed'}
    Write-Output "$out\MineAgent-$version-mc26.3.jar"
} finally { Pop-Location }
