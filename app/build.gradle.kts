plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.feoda.tancles"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.feoda.tancles"
        minSdk = 24
        targetSdk = 36
        versionCode = 2
        versionName = "1.0.1"
    }

    signingConfigs {
        create("release") {
            val storePath = findProperty("FEODA_STORE_FILE") as String?
            if (storePath != null) {
                storeFile = file(storePath)
                storePassword = findProperty("FEODA_STORE_PASSWORD") as String
                keyAlias = findProperty("FEODA_KEY_ALIAS") as String
                keyPassword = findProperty("FEODA_KEY_PASSWORD") as String
                storeType = "PKCS12"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isDebuggable = false
            if (findProperty("FEODA_STORE_FILE") != null) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    buildFeatures {
        viewBinding = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.constraintlayout)

    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}
