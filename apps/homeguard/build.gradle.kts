plugins { id("com.android.application") }

android {
    namespace = "dev.firetv.homeguard"
    compileSdk = 37
    defaultConfig {
        applicationId = "dev.firetv.homeguard"
        minSdk = 28
        targetSdk = 28 // Fire OS 7 is API 28; keep runtime behaviour identical to the device
        versionCode = 1
        versionName = "0.1"
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    lint { disable += "ExpiredTargetSdkVersion" } // sideloaded only, never published to a store
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
