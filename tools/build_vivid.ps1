# PowerShell 7. Android NDK 27.2, CMake 3.31, Ninja, Git.
param([Parameter(Mandatory)][string]$CvStatic,[switch]$Compare)
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot
$cache="$root/.inputs"
$libs="$root/app/src/main/jniLibs/arm64-v8a"
$ndk=$env:ANDROID_NDK_HOME
if(!$ndk){throw "Set ANDROID_NDK_HOME"}
$clang="$ndk/toolchains/llvm/prebuilt/windows-x86_64/bin/aarch64-linux-android29-clang++.cmd"
if(!(Test-Path "$cache/jpeg")){
    git clone --depth 1 --branch 3.1.2 https://github.com/libjpeg-turbo/libjpeg-turbo.git "$cache/jpeg"
}
if((git -C "$cache/jpeg" rev-parse HEAD) -ne '4e151a4ad91001b3aa8c2ece2205c15f487ce320'){throw 'Unexpected libjpeg-turbo revision'}
if(!(Test-Path "$cache/cv.aar")){
    Invoke-WebRequest 'https://repo.maven.apache.org/maven2/org/opencv/opencv/4.10.0/opencv-4.10.0.aar' -OutFile "$cache/cv.aar"
}
if((Get-FileHash "$cache/cv.aar").Hash -ne 'EB2BDAE229C761769D459BD42C991BDCECB4DA04F7B54DCB2AA9E2CB1DC68EC0'){throw 'Unexpected OpenCV headers'}
tar -xf "$cache/cv.aar" -C $cache prefab/modules/opencv_java4/include
if($LASTEXITCODE){throw 'Missing OpenCV headers'}
cmake -S "$cache/jpeg" -B "$cache/jpeg-build" -G Ninja "-DCMAKE_TOOLCHAIN_FILE=$ndk/build/cmake/android.toolchain.cmake" -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-29 -DCMAKE_BUILD_TYPE=Release -DENABLE_SHARED=OFF -DWITH_TURBOJPEG=OFF -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON
if($LASTEXITCODE){throw 'JPEG configure failed'}
cmake --build "$cache/jpeg-build" --target jpeg-static --parallel 8
if($LASTEXITCODE){throw 'JPEG build failed'}
$target="$libs/libMiraVivid.so"
$options=@()
if($Compare){$target="$cache/vivid-compare";$options+='-DMIRA_COMPARE'}
# Hide the static JPEG symbols. JTL LibRaw exports a different JPEG ABI.
& $clang -O3 -std=c++17 -fPIE -pie -ffp-contract=off -static-libstdc++ @options `
    "-I$cache/prefab/modules/opencv_java4/include" "-I$cache/jpeg/src" "-I$cache/jpeg-build" `
    "-I$cache/unicorn/include" "-I$root/app/src/main/film" `
    "$root/app/src/main/vivid/main.cpp" "-L$libs" "$cache/jpeg-build/libjpeg.a" "-Wl,--exclude-libs,ALL" `
    -lunicorn -ljtledge -ljtlraw -ljtlrange -ljtlhighlight -lonnxruntime "-L$CvStatic" `
    -lopencv_imgproc -lopencv_core -ltegra_hal -ltbb -littnotify -lcpufeatures -llog -landroid -lz -ldl `
    "-Wl,-z,max-page-size=16384" -s -o $target
if($LASTEXITCODE){throw 'Vivid build failed'}
Copy-Item "$cache/jpeg/LICENSE.md" "$root/app/src/main/assets/libjpeg-vivid-license.md"
