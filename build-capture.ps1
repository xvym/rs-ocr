param(
    [string]$JavaHome = $env:JAVA_HOME,
    [string]$ToolsRoot = (Join-Path $PSScriptRoot '../g1-ocr/.tools/native')
)
$ErrorActionPreference = 'Stop'
if (-not $JavaHome -or -not (Test-Path -LiteralPath "$JavaHome/include/jni.h")) {
    throw '请用 -JavaHome 指定 JDK 21。'
}
$compilerRoot = Join-Path $ToolsRoot 'vs/VC/Tools/MSVC/14.44.35207'
$sdkRoot = Join-Path $ToolsRoot 'microsoft.windows.sdk.cpp/c'
$sdkLibraries = Join-Path $ToolsRoot 'microsoft.windows.sdk.cpp.x64/c'
$cmakeRoot = Join-Path $ToolsRoot 'vs/Common7/IDE/CommonExtensions/Microsoft/CMake'
$oldEnvironment = @{}
foreach ($name in @('JAVA_HOME','PATH','INCLUDE','LIB')) { $oldEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, 'Process') }
Push-Location $PSScriptRoot
try {
    $env:JAVA_HOME = $JavaHome
    $cmake = Join-Path $cmakeRoot 'CMake/bin/cmake.exe'
    if (Test-Path -LiteralPath $cmake) {
        $env:PATH = "$compilerRoot/bin/Hostx64/x64;$sdkRoot/bin/10.0.26100.0/x64;$cmakeRoot/Ninja;$env:PATH"
        $env:INCLUDE = "$compilerRoot/include;$sdkRoot/Include/10.0.26100.0/ucrt;$sdkRoot/Include/10.0.26100.0/shared;$sdkRoot/Include/10.0.26100.0/um;$sdkRoot/Include/10.0.26100.0/winrt;$sdkRoot/Include/10.0.26100.0/cppwinrt"
        $env:LIB = "$compilerRoot/lib/x64;$compilerRoot/lib/onecore/x64;$sdkLibraries/um/x64;$sdkLibraries/ucrt/x64"
        $buildDirectory = '.tools/capture'
        $generatorOptions = @('-G', 'Ninja Multi-Config', '-DCMAKE_CXX_COMPILER=cl')
    } else {
        $onPath = Get-Command cmake.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($onPath) {
            $cmake = $onPath.Source
        } else {
            $vswhere = Join-Path ${env:ProgramFiles(x86)} 'Microsoft Visual Studio/Installer/vswhere.exe'
            $cmake = if (Test-Path -LiteralPath $vswhere) {
                & $vswhere -latest -products '*' -version '[17.0,18.0)' -find 'Common7/IDE/CommonExtensions/Microsoft/CMake/CMake/bin/cmake.exe' |
                    Select-Object -First 1
            }
            if (-not $cmake) { throw '未找到 CMake。请安装 Visual Studio 2022 的 C++ CMake 工具，或将 CMake 加入 PATH。' }
        }
        $buildDirectory = '.tools/capture-vs'
        $generatorOptions = @('-G', 'Visual Studio 17 2022', '-A', 'x64')
    }
    & $cmake -S native/capture -B $buildDirectory @generatorOptions
    if ($LASTEXITCODE -ne 0) { throw '捕获组件配置失败。' }
    & $cmake --build $buildDirectory --config Release
    if ($LASTEXITCODE -ne 0) { throw '捕获组件构建失败。' }
    $destination = 'desktop/target/generated-resources/native/windows-x64'
    New-Item -ItemType Directory -Path $destination -Force | Out-Null
    Copy-Item -LiteralPath "$buildDirectory/Release/rscapture.dll" -Destination "$destination/rscapture.dll"
} finally {
    Pop-Location
    foreach ($name in $oldEnvironment.Keys) { [Environment]::SetEnvironmentVariable($name, $oldEnvironment[$name], 'Process') }
}
