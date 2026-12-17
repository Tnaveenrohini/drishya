import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Firebase (Crashlytics, Remote Config, App Check) switches on only when google-services.json is present
// (CI writes it from the FIREBASE_GOOGLE_SERVICES secret). Without it the app builds and runs as before.
val hasFirebase = file("google-services.json").exists()
if (hasFirebase) {
    apply(plugin = "com.google.gms.google-services")
    apply(plugin = "com.google.firebase.crashlytics")
}

android {
    namespace = "com.drishya.player"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.nexwavestudio.nexplay"
        minSdk = 26
        targetSdk = 36
        // AI Subtitles native lib: 64-bit phones kosam matrame build
        externalNativeBuild {
            cmake {
                abiFilters += listOf("arm64-v8a")
                arguments += listOf("-DCMAKE_BUILD_TYPE=Release", "-DANDROID_STL=c++_static")
            }
        }
        buildConfigField("boolean", "HAS_FIREBASE", hasFirebase.toString())
        versionCode = 101
        versionName = "2.25.49"
    }

    // Signing: GitHub Secrets lo unna private release key matrame (repo lo key ledu).
    val ksPath = System.getenv("FLIKK_KEYSTORE_FILE")
    val ksPass = System.getenv("FLIKK_KEY_PASSWORD")
    val hasKey = !ksPath.isNullOrBlank() && !ksPass.isNullOrBlank()
    signingConfigs {
        if (hasKey) {
            create("flikk") {
                storeFile = file(ksPath!!)
                storePassword = ksPass
                keyAlias = "flikkplay"
                keyPassword = ksPass
            }
        }
    }

    buildTypes {
        debug {
            // Phones are ARM: leave out x86 / x86_64 (emulators, Chromebooks) to keep the app small.
            // (Split APK builds already pick these two types; both settings at once are not allowed.)
            if (!project.hasProperty("splitApks")) ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
            if (hasKey) signingConfig = signingConfigs.getByName("flikk")
            // Screenshot run can test the shrunk code: ./gradlew assembleDebug -PminifyTest
            if (project.hasProperty("minifyTest")) {
                isMinifyEnabled = true
                proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            }
        }
        release {
            // R8: shrinks, optimises and renames the code so the APK is smaller and harder to copy.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Phones are ARM: leave out x86 / x86_64 (emulators, Chromebooks) to keep the app small.
            // (Split APK builds already pick these two types; both settings at once are not allowed.)
            if (!project.hasProperty("splitApks")) ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
            if (hasKey) signingConfig = signingConfigs.getByName("flikk")
            else logger.warn("FLIKK_KEYSTORE / FLIKK_KEY_PASSWORD secrets levu: release APK sign avvadu")
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    // Direct-install APKs, one per phone type (only when CI asks with -PsplitApks; Play uses the AAB).
    splits {
        abi {
            isEnable = project.hasProperty("splitApks")
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = false
        }
    }

    packaging {
        resources {
            excludes += listOf(
                "org/bouncycastle/pqc/**", // post-quantum data files; the SMB client never uses them
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/INDEX.LIST",
            )
        }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

val media3 = "1.9.0"

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.documentfile:documentfile:1.0.1")
    // Torrent engine (libtorrent) — phones kosam arm64 + arm32 matrame
    val lt4j = "2.1.0-39"
    implementation("org.libtorrent4j:libtorrent4j:$lt4j")
    implementation("org.libtorrent4j:libtorrent4j-android-arm64:$lt4j")
    implementation("org.libtorrent4j:libtorrent4j-android-arm:$lt4j")
    // Emulator smoke test kosam matrame (release APK lo raadu)
    if (project.hasProperty("smokeTest")) debugImplementation("org.libtorrent4j:libtorrent4j-android-x86_64:$lt4j")
    implementation("com.google.android.gms:play-services-cast-framework:22.1.0")
    implementation("androidx.mediarouter:mediarouter:1.7.0")

    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-ui:$media3")
    implementation("androidx.media3:media3-session:$media3")
    // Network streams (VLC laga): HLS (.m3u8) + DASH (.mpd)
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-exoplayer-dash:$media3")
    // Trim (video clip cut chesi save)
    implementation("androidx.media3:media3-transformer:$media3")
    implementation("com.google.mlkit:translate:17.0.3") // subtitle translate, on the phone
    implementation("androidx.media3:media3-effect:$media3") // 480p resize for "Make smaller for WhatsApp"
    // AC3 / E-AC3 / DTS / TrueHD audio (MKV movies lo common) — FFmpeg decoder, GPL-3.0
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:$media3+1")

    implementation("com.github.bumptech.glide:glide:4.16.0")

    // PC / NAS shared folders (SMB, Windows "Share" folder) — Wi-Fi lo stream
    implementation("com.hierynomus:smbj:0.13.0")

    // Firebase: crash reports, switches without an update, and Play Integrity (App Check)
    implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
    implementation("com.google.firebase:firebase-crashlytics")
    implementation("com.google.firebase:firebase-config")
    implementation("com.google.firebase:firebase-appcheck-playintegrity")
}
