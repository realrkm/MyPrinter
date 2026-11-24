import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

val localKeystoreProps = Properties().apply {
    val propFile = rootProject.file("keystore.properties")
    if (propFile.isFile) {
        propFile.inputStream().use { load(it) }
    }
}

android {
    namespace = "com.myprinter.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.myprinter.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    val releaseStoreFile = (providers.environmentVariable("MYPRINTER_RELEASE_STORE_FILE").orNull
        ?: localKeystoreProps.getProperty("storeFile")
        ?: localKeystoreProps.getProperty("\uFEFFstoreFile"))?.trim()
    val releaseStorePassword = (providers.environmentVariable("MYPRINTER_RELEASE_STORE_PASSWORD").orNull
        ?: localKeystoreProps.getProperty("storePassword"))?.trim()
    val releaseKeyAlias = (providers.environmentVariable("MYPRINTER_RELEASE_KEY_ALIAS").orNull
        ?: localKeystoreProps.getProperty("keyAlias"))?.trim()
    val releaseKeyPassword = (providers.environmentVariable("MYPRINTER_RELEASE_KEY_PASSWORD").orNull
        ?: localKeystoreProps.getProperty("keyPassword"))?.trim()

    val resolvedReleaseKeystore = releaseStoreFile?.takeIf { it.isNotEmpty() }?.let { path ->
        val raw = File(path)
        when {
            raw.isAbsolute -> raw
            rootProject.file(path).exists() -> rootProject.file(path)
            else -> file(path)
        }
    }

    val releaseSigningConfig = if (
        resolvedReleaseKeystore != null &&
        resolvedReleaseKeystore.exists() &&
        !releaseStorePassword.isNullOrEmpty() &&
        !releaseKeyAlias.isNullOrEmpty() &&
        !releaseKeyPassword.isNullOrEmpty()
    ) {
        signingConfigs.create("release") {
            storeFile = resolvedReleaseKeystore
            storePassword = releaseStorePassword
            keyAlias = releaseKeyAlias
            keyPassword = releaseKeyPassword
        }
    } else {
        null
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (releaseSigningConfig != null) {
                signingConfig = releaseSigningConfig
            }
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
        compose = true
    }

    lint {
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.mlkit.text.recognition)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)

    testImplementation(libs.junit)
    debugImplementation(libs.androidx.ui.tooling)
}
