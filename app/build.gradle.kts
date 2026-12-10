plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("androidx.baselineprofile")
}

// F-Droid builds (./gradlew assembleRelease -Pfdroid=true) leave updates to F-Droid and make one APK.
val fdroid = project.findProperty("fdroid") == "true"
val appVersion = rootProject.file("VERSION").readText().trim()

android {
    namespace = "io.github.lin8x.fluidcamera"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "io.github.lin8x.fluidcamera"
        // Android 10: scoped storage, MediaStore relative paths and foreground service types.
        minSdk = 29
        targetSdk = 36
        // The version lives in VERSION (scripts/version.sh). 1.2.3 -> 10203.
        val (maj, min, pat) = appVersion.substringBefore("-").split(".").map { it.toInt() }
        versionCode = maj * 10_000 + min * 100 + pat
        versionName = appVersion
        // The official signing certificate (docs/android-signing-certificate.sha256), checked in About.
        val cert = rootProject.file("docs/android-signing-certificate.sha256")
        val official = if (cert.exists()) cert.readText().uppercase().filter { it in "0123456789ABCDEF" } else ""
        buildConfigField("String", "OFFICIAL_CERT_SHA256", "\"$official\"")
        buildConfigField("boolean", "FDROID", fdroid.toString())
        buildConfigField("String", "REPO", "\"Lin8x/FluidCamera\"")
        // English only for now; translations go in res/values-<lang>/strings.xml (docs/translating.md).
        androidResources { localeFilters += listOf("en") }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Release builds are signed with the official keystore when ANDROID_KEYSTORE_PATH is set
    // (CI and scripts/build.sh --official); otherwise with the debug key, so they still install.
    signingConfigs {
        val ks = System.getenv("ANDROID_KEYSTORE_PATH")
        if (ks != null && file(ks).exists()) {
            val pw = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                ?: System.getenv("ANDROID_KEYSTORE_PASSWORD_FILE")?.let { file(it).readText().trim() }
            create("release") {
                storeFile = file(ks)
                storePassword = pw
                keyAlias = System.getenv("ANDROID_KEY_ALIAS") ?: "fluidcamera"
                keyPassword = pw
                storeType = "PKCS12"
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    // One APK per processor type plus a universal one (F-Droid builds: one APK).
    splits {
        abi {
            isEnable = !fdroid
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = true
        }
    }
    // F-Droid rejects the encrypted dependency list AGP adds for Google Play.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
    packaging {
        resources { excludes += listOf("META-INF/*.version", "META-INF/LICENSE*", "META-INF/NOTICE*", "kotlin/**", "DebugProbesKt.bin") }
    }
    // F-Droid builds drop the network and installer permissions (src/fdroid/AndroidManifest.xml).
    if (fdroid) sourceSets.getByName("release").manifest.srcFile("src/fdroid/AndroidManifest.xml")
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
    lint {
        abortOnError = true
        checkReleaseBuilds = false
        disable += listOf("MissingTranslation", "GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi")
    }
}

kotlin {
    jvmToolchain(17)
}

// Debug builds make only the universal APK; release builds make the per-processor ones and the universal one.
androidComponents {
    onVariants(selector().withBuildType("debug")) { variant ->
        variant.outputs.forEach { out ->
            if (out.filters.any { it.filterType == com.android.build.api.variant.FilterConfiguration.FilterType.ABI }) out.enabled.set(false)
        }
    }
}

dependencies {
    val camerax = "1.7.0"
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-video:$camerax")
    implementation("androidx.camera:camera-view:$camerax")
    implementation("androidx.camera:camera-extensions:$camerax")
    implementation("androidx.lifecycle:lifecycle-service:2.11.1")
    implementation("androidx.work:work-runtime:2.12.0")
    implementation("androidx.exifinterface:exifinterface:1.4.2")
    // QR and barcode reading, fully on the phone (no Google Play Services).
    implementation("com.google.zxing:core:3.5.4")
    implementation("androidx.documentfile:documentfile:1.1.0")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    baselineProfile(project(":baselineprofile"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20260814")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
}
