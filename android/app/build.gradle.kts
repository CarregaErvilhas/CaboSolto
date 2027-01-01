plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// The one number to change for a release. The tag is android-v<this>.
val appVersion = "0.9.0"

android {
    namespace = "com.ocarroeletrico.cabosolto"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    defaultConfig {
        applicationId = "com.ocarroeletrico.cabosolto"
        minSdk = 29
        targetSdk = 37
        // 1.2.3 is 10203: Android only installs an update with a higher number.
        versionCode = appVersion.split(".").map(String::toInt).let { (major, minor, patch) -> major * 10_000 + minor * 100 + patch }
        versionName = appVersion
        buildConfigField("String", "SITE", "\"https://olhaoposto.ocarroeletrico.com\"")
        manifestPlaceholders["cleartext"] = "false"
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
        debug { applicationIdSuffix = ".debug" }
        // What testers install: small like the release, but signed with this machine's debug
        // key and under its own id, so it never blocks the real app's install.
        create("prototipo") {
            initWith(getByName("release"))
            applicationIdSuffix = ".prototipo"
            versionNameSuffix = "-prototipo"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
            // To try sending without touching the real site: -Psite=http://localhost:8787, a Worker on
            // this computer, after `adb reverse`. The release has no such thing.
            providers.gradleProperty("site").orNull?.let {
                buildConfigField("String", "SITE", "\"$it\"")
                manifestPlaceholders["cleartext"] = "${it.startsWith("http://localhost:")}"
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    // Compressed inside the APK: it comes from GitHub, where no store makes the download smaller.
    packaging {
        jniLibs.useLegacyPackaging = true
        // Phones have ARM processors. On x86 the app still installs, because Compose brings a small
        // library for it (Android only refuses an APK with none for its processor), and the person
        // looks for the faces and number plates.
        jniLibs.excludes += listOf("lib/x86/libtensorflowlite_jni.so", "lib/x86_64/libtensorflowlite_jni.so")
    }
}

dependencies {
    implementation(project(":core"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    implementation(libs.lifecycle.compose)
    // Runs the face and number plate models on the phone, with nothing of Google Play Services.
    implementation(libs.litert)
}
