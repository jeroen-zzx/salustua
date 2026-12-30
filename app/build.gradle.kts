plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Release signing comes from the environment, so no key ever sits in the repository.
val keystorePath = providers.environmentVariable("SALUSTUA_KEYSTORE").orNull?.takeIf(String::isNotBlank)

android {
    namespace = "io.github.jeroenzzx.salustua"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "io.github.jeroenzzx.salustua"
        minSdk = 34 // Health Connect is part of Android from here on.
        targetSdk = 36
        versionCode = 14
        versionName = "0.10.0"
    }

    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("SALUSTUA_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("SALUSTUA_KEY_ALIAS")
                keyPassword = System.getenv("SALUSTUA_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
        // As fast as a release, but installs over the debug app: for trying a version on a phone.
        create("preview") {
            initWith(getByName("release"))
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-test"
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    lint {
        // Mistakes that open a door. Lint only warns about most of these by itself.
        error += listOf(
            "AddJavascriptInterface", "AllowAllHostnameVerifier", "BadHostnameVerifier", "CustomX509TrustManager",
            "ExportedContentProvider", "ExportedReceiver", "ExportedService", "HardcodedDebugMode",
            "InsecureBaseConfiguration", "IntentFilterExportedReceiver", "PackagedPrivateKey", "SetJavaScriptEnabled",
            "TrustAllX509TrustManager", "UnprotectedSMSBroadcastReceiver", "UnsafeDynamicallyLoadedCode",
            "UnspecifiedImmutableFlag", "UnspecifiedRegisterReceiverFlag", "WorldReadableFiles", "WorldWriteableFiles",
        )
    }

    androidResources {
        localeFilters += listOf("en", "nl")
    }
}

// Every library in the app, with its version, is written down in gradle.lockfile. One that is new or changed, also when
// another library brings it along, stops the build until that file is updated:
// ./gradlew :app:dependencies --configuration releaseRuntimeClasspath --write-locks
dependencyLocking { lockMode = LockMode.STRICT }
configurations.matching { it.name == "releaseRuntimeClasspath" }.configureEach {
    resolutionStrategy.activateDependencyLocking()
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.health.connect:connect-client:1.1.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("dev.chrisbanes.haze:haze:2.3.0")
    implementation("dev.chrisbanes.haze:haze-blur:2.3.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")

    constraints {
        implementation("com.google.guava:guava:33.8.0-android") {
            because("Health Connect brings an older one with a known flaw, GHSA-xxph-c9ww-hj94")
        }
    }

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20261213")
}
