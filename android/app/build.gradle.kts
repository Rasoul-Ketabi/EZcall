plugins {
    id("com.android.application")
}
android {
    namespace = "app.ezcall.android"
    compileSdk = 36
    ndkVersion = "27.2.12479018"
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" } }
    sourceSets["main"].kotlin.srcDir("../shared/src/main/java")
    sourceSets["main"].res.srcDir("../shared/src/main/res")
    sourceSets["androidTest"].kotlin.directories.add("../shared/src/androidTest/java")

    buildFeatures { aidl = true }

    // Match the prior GSM Gateway app_process loader: keep extracted native libraries available.
    packaging { jniLibs { useLegacyPackaging = true } }

    bundle {
        language { enableSplit = false }
    }

    defaultConfig {
        applicationId = "app.ezcall.android"
        minSdk = 26
        targetSdk = 36
        versionCode = 67
        versionName = "0.1.65-j7-alpha1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
dependencies {
    implementation("com.google.android.material:material:1.13.0")
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.github.MuntashirAkon:libadb-android:3.1.1")
    implementation("org.conscrypt:conscrypt-android:2.10.0")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:core:1.7.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
    androidTestImplementation("junit:junit:4.13.2")
    constraints {
        implementation("org.bouncycastle:bcprov-jdk15to18:1.87") {
            because("libadb-android pulls 1.81, which has published advisories")
        }
    }
}
