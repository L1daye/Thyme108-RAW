import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.io.File

plugins {
    alias(libs.plugins.android.application)
    // AGP 9.x built-in Kotlin replaces org.jetbrains.kotlin.android (do not apply it).
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "app.thyme108.compose"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "app.thyme108.compose"
        minSdk = 29
        targetSdk = 33
        versionCode = 14
        versionName = "0.5.6-compose"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    sourceSets {
        getByName("main") {
            // Phase 2: libthyme_sof3.so is built from source by buildThymeSof3 into this dir.
            jniLibs.directories.add(layout.buildDirectory.dir("generated/jniLibs").get().asFile.path)
        }
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    debugImplementation(libs.androidx.compose.ui.tooling)
}

// Phase 2: build libthyme_sof3.so from the checked-in C sources at build time.
// The NDK is located through ANDROID_NDK_HOME only — no machine-specific path lives here.
val thymeJniSourceDir = layout.projectDirectory.dir("src/main/jni")
val thymeSof3OutDir = layout.buildDirectory.dir("generated/jniLibs/arm64-v8a")
val buildThymeSof3 = tasks.register<Exec>("buildThymeSof3") {
    group = "build"
    description = "Compile libthyme_sof3.so from JNI sources with NDK aarch64-linux-android29-clang"
    inputs.dir(thymeJniSourceDir)
    outputs.file(thymeSof3OutDir.map { it.file("libthyme_sof3.so") })
    doFirst {
        val ndkHome = System.getenv("ANDROID_NDK_HOME")
        if (ndkHome.isNullOrBlank()) {
            throw GradleException("ANDROID_NDK_HOME is not set; Phase 2 needs the Android NDK r28+ to build libthyme_sof3.so")
        }
        val clang = File(ndkHome, "toolchains/llvm/prebuilt/windows-x86_64/bin/aarch64-linux-android29-clang.cmd")
        val clangUnix = File(ndkHome, "toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android29-clang")
        val compiler = when {
            clang.isFile -> clang
            clangUnix.isFile -> clangUnix
            else -> throw GradleException("NDK clang not found under ANDROID_NDK_HOME: $ndkHome")
        }
        val outDir = thymeSof3OutDir.get().asFile
        outDir.mkdirs()
        commandLine(
            compiler.absolutePath,
            "--target=aarch64-linux-android29",
            "-shared", "-fPIC", "-O3", "-pthread",
            "-I", thymeJniSourceDir.asFile.absolutePath,
            "-Wl,-soname,libthyme_sof3.so",
            "-Wl,-z,max-page-size=16384",
            "-o", File(outDir, "libthyme_sof3.so").absolutePath,
            File(thymeJniSourceDir.asFile, "sof3_jni.c").absolutePath,
            File(thymeJniSourceDir.asFile, "linear_raw_jni.c").absolutePath,
            "-llog",
        )
    }
}
tasks.configureEach {
    if (name == "mergeDebugJniLibFolders" || name == "mergeReleaseJniLibFolders") {
        dependsOn(buildThymeSof3)
    }
}
