plugins { id("com.android.application") }

android {
    namespace = "ch.plum.rustler"
    compileSdk = 35
    ndkVersion = "27.3.13750724"
    buildToolsVersion = "35.0.0"
    defaultConfig {
        applicationId = "ch.plum.rustler"
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        ndk { abiFilters += "arm64-v8a" }
        val libMain = file("src/main/jniLibs/arm64-v8a/libmain.so")
        val isLazy = System.getenv("W64_LAZY_JIT") == "1" ||
            (System.getenv("W64_LAZY_JIT") != "0" && libMain.exists() && libMain.length() < 45_000_000L)
        buildConfigField("boolean", "LAZY_JIT", isLazy.toString())
    }
    buildFeatures { buildConfig = true }
    packaging { jniLibs { useLegacyPackaging = true } }
    val ks = System.getenv("RL_KEYSTORE") ?: System.getenv("HP_KEYSTORE")
    signingConfigs {
        if (ks != null) create("own") {
            storeFile = file(ks)
            storePassword = System.getenv("RL_KEYSTORE_PASSWORD") ?: System.getenv("HP_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("RL_KEY_ALIAS") ?: System.getenv("HP_KEY_ALIAS")
            keyPassword = System.getenv("RL_KEY_PASSWORD") ?: System.getenv("HP_KEY_PASSWORD")
            enableV2Signing = true
            enableV3Signing = true
            enableV4Signing = false
        }
    }
    buildTypes {
        getByName("debug") { isDebuggable = true }
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName(if (ks != null) "own" else "debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
