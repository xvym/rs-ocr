param(
    [string]$Image, [string]$Directory,
    [ValidateSet('auto','native','gba-5x','ngc-capture')][string]$Profile = 'auto',
    [string]$JavaHome,
    [switch]$Check,
    [switch]$BuildIfMissing
)
$ErrorActionPreference = 'Stop'
if ($Image -and $Directory) { throw '请只指定图片或目录中的一个。' }
$jar = Join-Path $PSScriptRoot 'desktop/target/rs-ocr-desktop-0.1.0.jar'
if (-not $BuildIfMissing -and -not (Test-Path -LiteralPath $jar)) { throw '请先运行 build-desktop.ps1。' }
function Get-JavaMajor([string]$Executable) {
    $info = New-Object System.Diagnostics.ProcessStartInfo
    $info.FileName = $Executable
    $info.Arguments = '-version'
    $info.UseShellExecute = $false
    $info.CreateNoWindow = $true
    $info.RedirectStandardError = $true
    $info.RedirectStandardOutput = $true
    $process = $null
    try {
        $process = [System.Diagnostics.Process]::Start($info)
        $version = $process.StandardError.ReadToEnd() + $process.StandardOutput.ReadToEnd()
        $process.WaitForExit()
        if ($process.ExitCode -eq 0 -and $version -match 'version "(\d+)(?:\.(\d+))?') {
            if ($Matches[1] -eq '1') { return [int]$Matches[2] }
            return [int]$Matches[1]
        }
    } catch { return 0 } finally { if ($process) { $process.Dispose() } }
    return 0
}
$candidates = @()
if ($JavaHome) {
    $candidates += Join-Path $JavaHome 'bin/java.exe'
} else {
    if ($env:JAVA_HOME) { $candidates += Join-Path $env:JAVA_HOME 'bin/java.exe' }
    # Prefer project-local runtimes, then reuse the existing sibling development toolchain.
    foreach ($tools in @((Join-Path $PSScriptRoot '.tools'), (Join-Path $PSScriptRoot '../g1-ocr/.tools'))) {
        $candidates += Get-ChildItem -LiteralPath $tools -Directory -Filter 'jdk*' -ErrorAction SilentlyContinue |
            Sort-Object Name -Descending | ForEach-Object { Join-Path $_.FullName 'bin/java.exe' }
    }
    $onPath = Get-Command java.exe -ErrorAction SilentlyContinue
    if ($onPath) { $candidates += $onPath.Source }
    $candidates += 'D:/Code/Tool/openjdk-21+35_windows-x64_bin/jdk-21/bin/java.exe'
}
$java = $null
$needsJdk = $BuildIfMissing -and -not (Test-Path -LiteralPath $jar)
foreach ($candidate in ($candidates | Select-Object -Unique)) {
    $javaBin = Split-Path -Parent $candidate
    if ($needsJdk -and -not (Test-Path -LiteralPath (Join-Path $javaBin 'javac.exe'))) { continue }
    $gui = Join-Path $javaBin 'javaw.exe'
    if ((Test-Path -LiteralPath $candidate) -and (Test-Path -LiteralPath $gui) -and (Get-JavaMajor $candidate) -ge 21) {
        $java = (Resolve-Path -LiteralPath $gui).Path
        break
    }
}
if (-not $java) {
    if ($needsJdk) { throw '首次启动需要 JDK 21 或更新版本。请设置 JAVA_HOME，或使用 -JavaHome 指定 JDK。' }
    throw '没有找到 Java 21 或更新版本。请安装后设置 JAVA_HOME，或使用 -JavaHome 指定目录。'
}
if ($BuildIfMissing) {
    $localTools = Join-Path $PSScriptRoot '.tools'
    $null = New-Item -ItemType Directory -Path $localTools -Force
    $lockPath = Join-Path $localTools 'desktop-start.lock'
    try {
        $buildLock = [IO.File]::Open($lockPath, 'OpenOrCreate', 'Write', 'None')
    } catch [IO.IOException] {
        throw '另一个启动器正在准备桌面程序，请稍后再试。'
    }
    try {
        if (-not (Test-Path -LiteralPath $jar)) {
            $jdk = Split-Path -Parent (Split-Path -Parent $java)
            $maven = Get-Command mvn.cmd -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
            if (-not $maven) { throw '首次启动需要 Maven。请将 Maven 的 bin 目录加入 PATH。' }
            $node = Get-Command node.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
            $nodePath = if ($node) { $node.Source } else { 'D:/Code/Tool/nodejs/node.exe' }
            if (-not (Test-Path -LiteralPath $nodePath)) { throw '首次启动需要 Node.js。请将 Node.js 加入 PATH。' }

            $buildOptions = @{ JavaHome = $jdk; Maven = $maven.Source; SkipTests = $true }
            $cachedRepository = Join-Path $PSScriptRoot '../g1-ocr/.tools/m2'
            if (Test-Path -LiteralPath $cachedRepository) {
                $buildOptions.MavenRepository = (Resolve-Path -LiteralPath $cachedRepository).Path
                $buildOptions.Offline = $true
            }
            $engineJar = Join-Path $PSScriptRoot 'target/rs-ocr-0.1.0.jar'
            Write-Host '首次启动正在构建桌面程序，请稍候……'
            if (-not (Test-Path -LiteralPath $engineJar)) {
                try { & (Join-Path $PSScriptRoot 'build.ps1') @buildOptions }
                catch {
                    if (Test-Path -LiteralPath $engineJar) { Remove-Item -LiteralPath $engineJar -Force }
                    throw
                }
            }
            try { & (Join-Path $PSScriptRoot 'build-desktop.ps1') @buildOptions -Node $nodePath }
            catch {
                if (Test-Path -LiteralPath $jar) { Remove-Item -LiteralPath $jar -Force }
                throw
            }
        }
    } finally { $buildLock.Dispose() }
}
# The running JVM lazily reads classes from its JAR. Never let a rebuild replace it.
. (Join-Path $PSScriptRoot 'tools/desktop_snapshot.ps1')
$jar = Get-DesktopSnapshot -SourceJar $jar -CacheRoot (Join-Path $PSScriptRoot '.tools/desktop-cache')
$cache = Join-Path $PSScriptRoot '.tools/javafx-cache'
$arguments = @("-Djavafx.cachedir=$cache", '-jar', $jar, '--profile', $Profile)
if ($Image) { $arguments += @('--image', $Image) }
if ($Directory) { $arguments += @('--directory', $Directory) }
if ($Check) {
    Write-Output "Java: $java"
    Write-Output "Application: $jar"
    return
}
$null = New-Item -ItemType Directory -Path $cache -Force
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss-fff'
$errorLog = Join-Path $PSScriptRoot ".tools/desktop-$stamp-stderr.log"
$outputLog = Join-Path $PSScriptRoot ".tools/desktop-$stamp-stdout.log"
$arguments = @("-Drsocr.project.root=$PSScriptRoot", "-Drsocr.log.stdout=$outputLog", "-Drsocr.log.stderr=$errorLog") + $arguments
# Start-Process joins arguments on Windows: quote paths, including trailing backslashes.
$quoted = $arguments | ForEach-Object { '"' + ($_ -replace '(\\+)$', '$1$1') + '"' }
$process = Start-Process -FilePath $java -ArgumentList $quoted -WorkingDirectory $PSScriptRoot -WindowStyle Normal -RedirectStandardError $errorLog -RedirectStandardOutput $outputLog -PassThru
if ($process.WaitForExit(1500) -and $process.ExitCode -ne 0) {
    throw "窗口启动失败，错误记录：$errorLog"
}
