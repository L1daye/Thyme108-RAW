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
        versionCode = 23
        versionName = "1.4.0-beta"
    }

    // Official release signing is supplied only by ephemeral process environment variables.
    // No path, alias or password is checked in or read from a tracked properties file.
    val officialStoreFile = System.getenv("THYME_KEYSTORE_PATH")?.takeIf { it.isNotBlank() }
    val officialStorePassword = System.getenv("THYME_KEYSTORE_PASS")?.takeIf { it.isNotBlank() }
    val officialKeyAlias = System.getenv("THYME_KEY_ALIAS")?.takeIf { it.isNotBlank() }
    val officialKeyPassword = System.getenv("THYME_KEY_PASS")?.takeIf { it.isNotBlank() }
    val hasOfficialReleaseSigning = officialStoreFile != null && officialStorePassword != null &&
        officialKeyAlias != null && officialKeyPassword != null

    // Release validation may still use a local, throwaway key injected from outside the repository.
    // A plain release build stays unsigned if neither complete signing configuration is supplied.
    val releaseTestStoreFile = providers.gradleProperty("thyme.releaseTest.storeFile").orNull
        ?: System.getenv("THYME_RELEASE_TEST_STORE_FILE")
    signingConfigs {
        if (hasOfficialReleaseSigning) {
            create("officialRelease") {
                storeFile = file(officialStoreFile!!)
                storePassword = officialStorePassword
                keyAlias = officialKeyAlias
                keyPassword = officialKeyPassword
                // Official local delivery requires both APK Signature Scheme v2 and v3.
                // v1/JAR is unnecessary for minSdk 29; v4 is a separate sidecar, not requested.
                enableV2Signing = true
                enableV3Signing = true
            }
        }
        if (!releaseTestStoreFile.isNullOrBlank()) {
            create("releaseTest") {
                storeFile = file(releaseTestStoreFile)
                storePassword = providers.gradleProperty("thyme.releaseTest.storePassword").orNull
                    ?: System.getenv("THYME_RELEASE_TEST_STORE_PASSWORD")
                keyAlias = providers.gradleProperty("thyme.releaseTest.keyAlias").orNull
                    ?: System.getenv("THYME_RELEASE_TEST_KEY_ALIAS")
                keyPassword = providers.gradleProperty("thyme.releaseTest.keyPassword").orNull
                    ?: System.getenv("THYME_RELEASE_TEST_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            when {
                hasOfficialReleaseSigning -> signingConfig = signingConfigs.getByName("officialRelease")
                !releaseTestStoreFile.isNullOrBlank() -> signingConfig = signingConfigs.getByName("releaseTest")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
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
// v1.2.0 mono108 streaming synthesis and one-channel SOF3 live in linear_raw_jni.c and are
// compiled into this same -O3 library; no prebuilt native binary is checked in.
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
            File(thymeJniSourceDir.asFile, "look_bake_jni.c").absolutePath,
            "-llog", "-lm",
        )
    }
}
tasks.configureEach {
    if (name == "mergeDebugJniLibFolders" || name == "mergeReleaseJniLibFolders") {
        dependsOn(buildThymeSof3)
    }
}
