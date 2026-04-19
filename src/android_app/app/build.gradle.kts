import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.google.gms.google.services)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.sleepalfa.sleepalfa"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.sleepalfa.sleepalfa"
        minSdk = 30
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        debug {
            buildConfigField("String", "BACKEND_URL", "\"https://dass-sleepalfa.vercel.app\"")
            buildConfigField("boolean", "ENABLE_SAMPLE_INSIGHTS", "false")
        }
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            buildConfigField("String", "BACKEND_URL", "\"https://dass-sleepalfa.vercel.app\"")
            buildConfigField("boolean", "ENABLE_SAMPLE_INSIGHTS", "false")
        }
    }
    sourceSets {
        getByName("main") {
            // Load native .so libraries from libs/ (matches demo app config)
            jniLibs.srcDirs("libs")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_11)
    }
}


dependencies {
    // ── YCBT SDK + all required dependencies (matching demo app) ──
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.aar"))))
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.jar"))))

    // Gson – used to serialise ring data to JSON for sharing
    implementation(libs.gson)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth.ktx)
    implementation(libs.firebase.firestore.ktx)
    implementation("com.google.firebase:firebase-appcheck-playintegrity")
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.livedata.ktx)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.fragment.ktx)

    // Navigation Component
    implementation(libs.androidx.navigation.fragment.ktx)
    implementation(libs.androidx.navigation.ui.ktx)

    // Encrypted SharedPreferences for secure credential storage
    implementation(libs.security.crypto)

    // Coroutines (used by extraction layer)
    implementation(libs.kotlinx.coroutines.android)

    // SwipeRefreshLayout for pull-to-refresh
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")

    // MQTT – required transitively by AliAgent AAR (SDK IoT module)
    implementation("org.eclipse.paho:org.eclipse.paho.client.mqttv3:1.1.0")

    // OkHttp3 – required transitively by SDK networking
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // Room – local cache for health records
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    // Splash screen (compat for API < 31, native API on 31+)
    implementation(libs.androidx.core.splashscreen)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}
