plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}
kotlin { jvmToolchain(21) }
android {
    namespace = "org.pyfold.yolobuds"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "org.pyfold.yolobuds"
        minSdk = 30
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
    }
    val keystore = System.getenv("YOLOBUDS_KEYSTORE")
    if (!keystore.isNullOrEmpty()) {
        signingConfigs {
            create("release") {
                storeFile = file(keystore)
                storePassword = System.getenv("YOLOBUDS_KEYSTORE_PASSWORD")
                keyAlias = "yolobuds"
                keyPassword = System.getenv("YOLOBUDS_KEYSTORE_PASSWORD")
            }
        }
    }
    buildTypes {
        debug { signingConfigs.findByName("release")?.let { signingConfig = it } }
        release {
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging.resources.excludes += "META-INF/**.version"
    dependenciesInfo { includeInApk = false }
}
dependencies {
    implementation(project(":design"))
    implementation(libs.activity)
    implementation(libs.core)
    implementation(libs.lifecycle)
    implementation(libs.coroutines)
    testImplementation(libs.junit)
}
