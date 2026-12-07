plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "io.github.tamnv2.familycontrol"
    compileSdk = 35
    defaultConfig {
        applicationId = "io.github.tamnv2.familycontrol"
        minSdk = 29
        targetSdk = 35
        versionCode = 10003
        versionName = "1.0.0-rc.4"
    }
    buildTypes {
        debug { applicationIdSuffix = ".dev"; versionNameSuffix = "-debug" }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    sourceSets.getByName("main").java.srcDir("../core/src")
}
