import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

// ---------------------------------------------------------------- signing ---
// Keys come from the environment or from local.properties. Nothing secret is
// stored in the repository.
val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

fun secret(name: String): String? =
    (localProperties.getProperty(name) ?: System.getenv(name))?.trim()?.takeIf { it.isNotEmpty() }

val releaseStoreFile = secret("RELEASE_STORE_FILE")
    ?.let { path -> rootProject.file(path).takeIf { it.exists() } ?: file(path).takeIf { it.exists() } }
val hasReleaseSigning = releaseStoreFile != null

if (!hasReleaseSigning) {
    logger.warn(
        "[signing] RELEASE_STORE_FILE is not set (env or local.properties). " +
            "assembleRelease will be signed with the debug key."
    )
}

// sing-box is the runtime core. libv2ray.aar is only a compile-time dependency:
// both AARs bundle the gomobile `go` runtime, and packaging both crashes Xray.
val coreAars = listOf("libbox.aar")
    .map { file("libs/$it") }
    .filter { it.exists() }
val xrayAar = file("libs/libv2ray.aar")
if (coreAars.isEmpty()) {
    logger.lifecycle("[core] no AAR in app/libs yet - debug build uses stub engine only.")
}

android {
    namespace = "com.freedpi.proxy"
    compileSdk = 34
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "com.freedpi.proxy"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0-step1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Native cores: libbox / libv2ray / libbyedpi
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }

        externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_STL=none")
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    signingConfigs {
        getByName("debug") {
            // Default debug key from the SDK (~/.android/debug.keystore) is used
            // when the file below is absent, so nothing is configured here.
        }
        create("release") {
            if (hasReleaseSigning) {
                storeFile = releaseStoreFile
                storePassword = secret("RELEASE_STORE_PASSWORD")
                keyAlias = secret("RELEASE_KEY_ALIAS")
                keyPassword = secret("RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            // Fallback keeps assembleRelease working before a keystore exists.
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "META-INF/DEPENDENCIES",
                "META-INF/INDEX.LIST",
            )
        }
        jniLibs {
            useLegacyPackaging = false
        }
    }

    lint {
        abortOnError = false
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-service:2.8.6")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.activity:activity-compose:1.9.2")

    // Compose
    implementation(platform("androidx.compose:compose-bom:2024.09.02"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")

    // Glance app widget
    implementation("androidx.glance:glance-appwidget:1.1.1")

    // Room
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    // WorkManager
    implementation("androidx.work:work-runtime-ktx:2.9.1")

    // Network / async
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Native cores (app/libs/libbox.aar, app/libs/libv2ray.aar).
    // Missing files make the build fail on purpose: the app no longer ships stubs.
    coreAars.forEach { implementation(files(it)) }
    if (xrayAar.exists()) compileOnly(files(xrayAar))

    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
