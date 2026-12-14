import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.isFile) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}

android {
    namespace = "com.krushi.systemd"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.krushi.systemd"
        minSdk = 29
        targetSdk = 37
        versionCode = 2
        versionName = "1.0.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        val localStorePath = keystoreProperties.getProperty("storeFile")?.trim()
        val envStorePath = System.getenv("KEYSTORE_FILE")?.trim()
        val releaseConfig = when {
            !localStorePath.isNullOrEmpty() && file(localStorePath).isFile -> {
                Triple(
                    file(localStorePath),
                    keystoreProperties.getProperty("storePassword"),
                    keystoreProperties.getProperty("keyAlias") to keystoreProperties.getProperty("keyPassword")
                )
            }

            !envStorePath.isNullOrEmpty() && file(envStorePath).isFile -> {
                Triple(
                    file(envStorePath),
                    System.getenv("KEYSTORE_PASSWORD"),
                    System.getenv("KEY_ALIAS")?.trim() to System.getenv("KEY_PASSWORD")
                )
            }

            else -> null
        }

        if (releaseConfig != null &&
            !releaseConfig.second.isNullOrEmpty() &&
            !releaseConfig.third.first.isNullOrEmpty() &&
            !releaseConfig.third.second.isNullOrEmpty()
        ) {
            create("release") {
                storeFile = releaseConfig.first
                storePassword = releaseConfig.second
                keyAlias = releaseConfig.third.first
                keyPassword = releaseConfig.third.second
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            optimization {
                enable = true
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.generateKotlin", "true")
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.mlkit.text.recognition)
    ksp(libs.androidx.room.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.room.testing)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
