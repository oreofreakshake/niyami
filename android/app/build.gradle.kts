plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "me.yazak.niyami"
    compileSdk = 37

    defaultConfig {
        applicationId = "me.yazak.niyami"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
        // Every phone since about 2012, and emulators. The RTL map has native code.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
        testInstrumentationRunner = "me.yazak.niyami.rtl.SafeRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { compose = true }

    // Tables for ciphers that no ticket document uses, brought by the PDF reader.
    packaging { resources.excludes += "org/bouncycastle/pqc/**" }

    sourceSets {
        getByName("test").kotlin.directories.add("src/sharedTest/java")
        getByName("androidTest").kotlin.directories.add("src/sharedTest/java")
    }
}

dependencies {
    implementation(project(":design"))
    implementation(project(":pay"))
    implementation(project(":rtl"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    implementation(libs.activity.compose)
    implementation(libs.coroutines.android)
    implementation(libs.okhttp)

    testImplementation(libs.junit)
    testImplementation(libs.json)
    debugImplementation(libs.compose.ui.test.manifest)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    // The one that Compose brings can't run on Android 16 and later.
    androidTestImplementation(libs.espresso)
    androidTestImplementation(project(":rtl:data"))
    androidTestImplementation(project(":taxi"))
    androidTestImplementation(libs.pdfbox)
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.mockwebserver)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
