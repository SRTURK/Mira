import java.io.DataOutputStream
import java.security.MessageDigest

plugins {
    id("com.android.application")
}

android {
    namespace = "com.mira.capture"
    compileSdk = 36
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "com.mira.capture"
        minSdk = 29
        targetSdk = 36
        versionCode = 26
        versionName = "2.7"
    }

    androidResources { noCompress += listOf("tflite") }
    packaging.jniLibs {
        useLegacyPackaging = true
        excludes += "**/libmbraw.so"
        keepDebugSymbols += "**/*.so"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// The original N7 job waits on a worker process while preparing the inference backend.
// Package a PIE in nativeLibraryDir so it can run without copying executable code.
val nativeOut = layout.buildDirectory.dir("generated/alignment")
val ndkRoot = androidComponents.sdkComponents.ndkDirectory
val compileAlignment by tasks.registering(Exec::class) {
    val output = nativeOut.get().file("arm64-v8a/libMiraAlign.so").asFile
    val cpp = file("src/main/cpp")
    val libs = file("src/main/jniLibs/arm64-v8a")
    inputs.dir(cpp)
    inputs.files(libs.resolve("libJCamDis.so"), libs.resolve("libJCamDarktableAE.so"))
    inputs.property("ndk", android.ndkVersion!!)
    outputs.file(output)
    val os = System.getProperty("os.name")
    val host = when {
        os.startsWith("Windows") -> "windows-x86_64"
        os.startsWith("Mac") -> "darwin-x86_64"
        else -> "linux-x86_64"
    }
    val compiler = if (os.startsWith("Windows")) "clang++.exe" else "clang++"
    workingDir(cpp)
    executable(ndkRoot.get().file("toolchains/llvm/prebuilt/$host/bin/$compiler").asFile)
    args("--target=aarch64-linux-android29", "-std=c++17", "-O3", "-fPIE", "-pie",
        "-ffp-contract=off", "-Wall", "-Wextra", "-Wl,-z,max-page-size=16384", "-Wl,-rpath,\$ORIGIN",
        "-s", "align.cpp", "render.cpp", "noise.cpp", "dng.cpp", "-L$libs", "-lJCamDis",
        "-lJCamDarktableAE", "-o", output)
    doFirst { output.parentFile.mkdirs() }
}
val compileAdjust by tasks.registering(Exec::class) {
    val output = nativeOut.get().file("arm64-v8a/libMiraAdjust.so").asFile
    val cpp = file("src/main/adjust")
    inputs.dir(cpp)
    inputs.property("ndk", android.ndkVersion!!)
    outputs.file(output)
    val os = System.getProperty("os.name")
    val host = when {
        os.startsWith("Windows") -> "windows-x86_64"
        os.startsWith("Mac") -> "darwin-x86_64"
        else -> "linux-x86_64"
    }
    val compiler = if (os.startsWith("Windows")) "clang++.exe" else "clang++"
    workingDir(cpp)
    executable(ndkRoot.get().file("toolchains/llvm/prebuilt/$host/bin/$compiler").asFile)
    args("--target=aarch64-linux-android29", "-std=c++17", "-O3", "-fPIC", "-shared",
        "-static-libstdc++", "-Wall", "-Wextra", "-Wl,-z,max-page-size=16384",
        "-s", "adjust.cpp", "-ljnigraphics", "-o", output)
    doFirst { output.parentFile.mkdirs() }
}
android.sourceSets.getByName("main").jniLibs.directories.add(nativeOut.get().asFile.path)
// Group the four byte positions of each float before APK deflation.
// Keep the imported files untouched so a rebuild needs no external tools.
val modelAssets = layout.projectDirectory.dir("src/main/assets")
val packedAssets = layout.buildDirectory.dir("generated/packedAssets")
val modelPaths = listOf("vivid/paired.bin", "n7v5/prior.tflite")
val packModels by tasks.registering(Sync::class) {
    from(modelAssets) {
        exclude(modelPaths)
        exclude("secret.txt", "profile.bin", "codec.bin")
    }
    into(packedAssets)
    inputs.files(modelPaths.map { modelAssets.file(it) })
    doLast {
        val block = ByteArray(1024*1024)
        val planes = ByteArray(block.size)
        for (path in modelPaths) {
            val model = modelAssets.file(path).asFile
            val size = model.length()
            require(size in 4..Int.MAX_VALUE.toLong() && size % 4 == 0L)
            val digest = MessageDigest.getInstance("SHA-256")
            val dst = packedAssets.get().file(path+".planes").asFile
            dst.parentFile.mkdirs()
            DataOutputStream(dst.outputStream().buffered()).use { output ->
                output.writeInt(0x4D525731)
                output.writeInt(size.toInt())
                model.inputStream().use { input ->
                    while (true) {
                        val bytes = input.readNBytes(block, 0, block.size)
                        if (bytes == 0) break
                        digest.update(block, 0, bytes)
                        val stride = bytes/4
                        for (i in 0 until stride) {
                            planes[i] = block[i*4]
                            planes[i+stride] = block[i*4+1]
                            planes[i+2*stride] = block[i*4+2]
                            planes[i+3*stride] = block[i*4+3]
                        }
                        output.write(planes, 0, bytes)
                    }
                }
                val hash = digest.digest()
                output.write(hash)
                packedAssets.get().file(path+".sha256").asFile.writeBytes(hash)
            }
        }
    }
}
android.sourceSets.getByName("main").assets.setSrcDirs(listOf(packedAssets))
tasks.named("preBuild") { dependsOn(compileAlignment,compileAdjust,packModels) }

dependencies {
    implementation(fileTree("libs") { include("*.jar") })
    testImplementation("junit:junit:4.13.2")
}
