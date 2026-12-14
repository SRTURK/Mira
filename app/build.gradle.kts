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
        versionCode = 8
        versionName = "1.7"
    }

    androidResources { noCompress += listOf("tflite", "bin") }
    packaging.jniLibs {
        useLegacyPackaging = true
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
    inputs.files(libs.resolve("libJCamJsrMatch.so"), libs.resolve("libJCamDarktableAE.so"))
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
        "-s", "align.cpp", "render.cpp", "noise.cpp", "dng.cpp", "-L$libs", "-lJCamJsrMatch",
        "-lJCamDarktableAE", "-o", output)
    doFirst { output.parentFile.mkdirs() }
}
android.sourceSets.getByName("main").jniLibs.directories.add(nativeOut.get().asFile.path)
tasks.named("preBuild") { dependsOn(compileAlignment) }

dependencies {
    implementation(fileTree("libs") { include("*.jar") })
    testImplementation("junit:junit:4.13.2")
}

