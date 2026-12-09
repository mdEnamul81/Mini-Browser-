plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.minibrowser.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.minibrowser.app"
        minSdk = 23
        targetSdk = 35
        versionCode = 14
        versionName = "2.4-standard"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin {
    jvmToolchain(17)
}
