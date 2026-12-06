import java.util.Base64
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

import java.util.Properties
import java.io.FileInputStream

val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) load(FileInputStream(f))
}

android {
    namespace = "com.media.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.devbangs.media"
        minSdk = 24
        targetSdk = 36
        versionCode = 42
        versionName = "8.1.0"

        // The online levels' Supabase project (Online.kt): its URL and its
        // publishable key, from the environment (the repository's secrets in
        // CI). The publishable key only reads what the project makes public,
        // so it can be in the app; a secret key must never be. Without them
        // the build has no online levels.
        val supabaseUrl = (System.getenv("SUPABASE_URL") ?: "").trim().trimEnd('/')
        val supabaseKey = (System.getenv("SUPABASE_PUBLISHABLE_KEY") ?: "").trim()
        if (supabaseKey.startsWith("sb_secret_")) throw GradleException("SUPABASE_PUBLISHABLE_KEY holds a secret key: it must be the publishable one (sb_publishable_...)")
        if (supabaseKey.startsWith("eyJ") && supabaseKey.split('.').getOrNull(1)?.let { String(Base64.getUrlDecoder().decode(it.padEnd((it.length + 3) / 4 * 4, '='))) }?.contains("service_role") == true)
            throw GradleException("SUPABASE_PUBLISHABLE_KEY is the service_role key: it must be the publishable (or anon) one")
        val urlOk = Regex("^https://[a-z0-9-]+\\.supabase\\.co$").matches(supabaseUrl)
        val keyOk = Regex("^[A-Za-z0-9_.-]+$").matches(supabaseKey)
        buildConfigField("String", "SUPABASE_URL", "\"${if (urlOk && keyOk) supabaseUrl else ""}\"")
        buildConfigField("String", "SUPABASE_KEY", "\"${if (urlOk && keyOk) supabaseKey else ""}\"")
    }

    signingConfigs {
        create("release") {
            if (keystoreProps.getProperty("storeFile") != null) {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
            // The Living Worlds screenshot workflow runs an x86_64 emulator:
            // -Pvia.extraAbi=x86_64 adds that one split. Never set for Play.
            (project.findProperty("via.extraAbi") as String?)?.let { include(it) }
            isUniversalApk = false
        }
    }
    // Every language ships in the base APK. Play otherwise installs only the
    // phone's own languages from the bundle, and a language picked in
    // Settings > Language would have no strings on the device to switch to.
    bundle {
        language {
            enableSplit = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    // The screens render on the JVM (Robolectric, real Skia) so their look can
    // be checked without a phone: ./gradlew :app:testDebugUnitTest -Pvia.shots
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.systemProperty("via.shots", project.findProperty("via.shots")?.toString() ?: "")
                it.systemProperty("robolectric.graphicsMode", "NATIVE")
                it.maxHeapSize = "3g"
            }
        }
    }
    buildFeatures {
        compose = true
        // BuildConfig.VERSION_NAME — Settings and About both hardcoded "1.0"
        // while the build was on 1.3.
        buildConfig = true
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.09.03"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.10.1")
    // Pulled in transitively at 1.1.0, which Play flags as outdated. We use no
    // Fragments; this just pins it forward.
    implementation("androidx.fragment:fragment:1.8.6")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    // androidx.lifecycle.compose.LocalLifecycleOwner: a run pauses when the app leaves.
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    // The song, and the clock the notes are judged against.
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-common:1.4.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
