# Run from a PowerShell 7 shell with Git, Node, CMake, Ninja and the Android NDK.
param([Parameter(Mandatory)][string]$Jtl)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$cache = Join-Path $root '.inputs'
$assets = Join-Path $root 'app/src/main/assets'
$libs = Join-Path $root 'app/src/main/jniLibs/arm64-v8a'
$uc = Join-Path $cache 'unicorn'
$build = Join-Path $cache 'uc-build'
$ndk = $env:ANDROID_NDK_HOME
if (!$ndk) { throw 'Set ANDROID_NDK_HOME' }
if ((git -C $Jtl rev-parse HEAD) -ne '1f1541dd6b8abda0b05c9e96d9f05bc06cb866f7') { throw 'Expected JTL 1.3.4 at 1f1541d' }
if (!(Test-Path $uc)) {
    git clone --depth 1 --branch 2.1.4 https://github.com/unicorn-engine/unicorn.git $uc
}
if ((git -C $uc rev-parse HEAD) -ne '8028ec436f2d9376525352dd38ed9ed6b9f6be10') { throw 'Expected Unicorn 2.1.4' }
$oldPath = $env:Path
try {
    if ($IsWindows) {
        $gitRoot = Split-Path (Split-Path (Get-Command git.exe).Source)
        $env:Path = "$gitRoot/usr/bin;$oldPath"
    }
    # Keep local source paths out of native diagnostic strings.
    $sourceRoot = (Resolve-Path $uc).Path.Replace('\','/')
    $map = "-ffile-prefix-map=`"$sourceRoot`"=unicorn"
    cmake -S $uc -B $build -G Ninja "-DCMAKE_C_FLAGS=$map" "-DCMAKE_CXX_FLAGS=$map" "-DCMAKE_TOOLCHAIN_FILE=$ndk/build/cmake/android.toolchain.cmake" -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-29 -DCMAKE_BUILD_TYPE=Release -DUNICORN_ARCH=arm -DUNICORN_BUILD_TESTS=OFF -DUNICORN_INSTALL=OFF -DBUILD_SHARED_LIBS=ON -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON
    if ($LASTEXITCODE -ne 0) { throw 'Unicorn configure failed' }
    cmake --build $build --target unicorn --parallel 8
    if ($LASTEXITCODE -ne 0) { throw 'Unicorn build failed' }
} finally { $env:Path = $oldPath }
Copy-Item "$build/libunicorn.so" $libs
$strip = Get-ChildItem "$ndk/toolchains/llvm/prebuilt/*/bin/llvm-strip*" | Select-Object -First 1
& $strip.FullName "$libs/libunicorn.so"
if ($LASTEXITCODE -ne 0) { throw 'llvm-strip failed' }
foreach ($file in @('m9/observer','m10r/M10R_cc','m10r/M10R_color')) {
    [IO.Compression.ZipFile]::ExtractToDirectory((Resolve-Path "$Jtl/assets/$file.npz").Path,"$cache/npy",$true)
}
node "$PSScriptRoot/spectral.mjs" $Jtl
if ($LASTEXITCODE -ne 0) { throw 'Spectral calibration failed' }
Copy-Item "$Jtl/LICENSE.md" "$assets/jtl-license.md"
Copy-Item "$Jtl/notices/Unicorn-COPYING.txt","$Jtl/notices/Spectral-components.txt" $assets

# Exact CPU graphs from JTL 1.3.4, including the original three-channel BayerNet output.
$models = @{
    'bayer.onnx' = '0cb885f67d8d1fac3dc1ccc93b748275a7962ef22cd95259c6207a98b9e09e2f'
    'vivid/tile.onnx' = '587ec20865d15228a674a53998db9c4fa2264af32fe56436a8f8a6d691c0fe0b'
}
foreach ($name in $models.Keys) {
    if ((Get-FileHash "$Jtl/assets/$name").Hash -ne $models[$name]) { throw "Unexpected JTL 1.3.4 model $name" }
    Copy-Item "$Jtl/assets/$name" "$assets/vivid/"
}
