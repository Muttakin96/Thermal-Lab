plugins {
    id("com.android.application")
}

android {
    namespace = "com.revivelabs.volumebuttons"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.revivelabs.volumebuttons"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }

    flavorDimensions += "action"
    productFlavors {
        create("plus") {
            dimension = "action"
            applicationIdSuffix = ".plus"
            buildConfigField("int", "VOLUME_DIRECTION", "1")
            manifestPlaceholders["appLabel"] = "Volume +"
            manifestPlaceholders["appIcon"] = "@mipmap/ic_launcher_plus"
        }
        create("minus") {
            dimension = "action"
            applicationIdSuffix = ".minus"
            buildConfigField("int", "VOLUME_DIRECTION", "-1")
            manifestPlaceholders["appLabel"] = "Volume −"
            manifestPlaceholders["appIcon"] = "@mipmap/ic_launcher_minus"
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
