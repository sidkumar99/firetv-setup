plugins { id("com.android.application") }

android {
    namespace = "com.matinee.tv"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.matinee.tv"
        minSdk = 28
        targetSdk = 34
        versionCode = 5
        versionName = "0.5.0"
    }
    // Local household assets stay out of the public repository.
    buildTypes { getByName("debug") { applicationIdSuffix = ".dev" } }
    sourceSets.getByName("main").assets.srcDir("private-assets")
}
