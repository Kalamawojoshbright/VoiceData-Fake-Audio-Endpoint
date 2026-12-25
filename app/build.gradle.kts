plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "ug.voicedata.fakeaudio"
    compileSdk = 35
    defaultConfig {
        applicationId = "ug.voicedata.fakeaudio"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1"
    }
}
