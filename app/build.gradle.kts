plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.mirear.xpengwidget"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.mirear.xpengwidget"
        minSdk = 31
        targetSdk = 35
        versionCode = 10
        versionName = "1.1.2-dev"
    }

    // Optional, isolated device check. It never replaces a user's installed application.
    if (providers.gradleProperty("rearProbe").orNull == "true") {
        sourceSets.getByName("debug").apply {
            manifest.srcFile("src/probe/AndroidManifest.xml")
            java.srcDir("src/probe/java")
        }
        buildTypes.getByName("debug").applicationIdSuffix = ".probe"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        aidl = true
        viewBinding = true
        buildConfig = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("androidx.lifecycle:lifecycle-runtime:2.8.6")
    testImplementation("junit:junit:4.13.2")

    // Shizuku (免 Root 调用系统多屏/Activity启动能力)
    val shizukuVersion = "13.1.5"
    implementation("dev.rikka.shizuku:api:$shizukuVersion")
    implementation("dev.rikka.shizuku:provider:$shizukuVersion")
}
