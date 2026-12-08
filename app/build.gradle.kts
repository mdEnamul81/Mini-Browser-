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
        versionCode = 2
        versionName = "1.2-proxy-beta"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin {
    jvmToolchain(17)
}
