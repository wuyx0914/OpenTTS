import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinSerialization)
}

android {
    namespace = "dev.wuyx.opentts"
    compileSdk = libs.versions.android.compileSdk.get().toInt()

    defaultConfig {
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        applicationId = "dev.wuyx.opentts"
        versionCode = 10
        versionName = "0.7.0"
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    // Release APKs carry the project's release key. CI reads it from the OPENTTS_KEYSTORE_* environment
    // variables (repo secrets); a local build reads the same four values from the gitignored local.properties
    // (opentts.storeFile / storePassword / keyAlias / keyPassword). With neither the APK gets the debug key,
    // which is fine for a dev install but is not an official build.
    val localProps = rootProject.file("local.properties").takeIf { it.isFile }?.let { f -> Properties().apply { f.inputStream().use { load(it) } } }
    fun signingValue(env: String, prop: String): String? = System.getenv(env) ?: localProps?.getProperty(prop)
    val releaseKeystore = signingValue("OPENTTS_KEYSTORE_FILE", "opentts.storeFile")?.let(::file)?.takeIf { it.isFile }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = releaseKeystore
                storePassword = signingValue("OPENTTS_KEYSTORE_PASSWORD", "opentts.storePassword")
                keyAlias = signingValue("OPENTTS_KEY_ALIAS", "opentts.keyAlias")
                keyPassword = signingValue("OPENTTS_KEY_PASSWORD", "opentts.keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName(if (releaseKeystore != null) "release" else "debug")
        }
    }

    buildFeatures {
        compose = true
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.toVersion(libs.versions.android.jvm.get().toInt())
        targetCompatibility = JavaVersion.toVersion(libs.versions.android.jvm.get().toInt())
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(JvmTarget.fromTarget(libs.versions.android.jvm.get()))
        }
    }

    packaging {
        // The sherpa-onnx JNI library (26 MB) is compiled against but NOT packaged: it is downloaded
        // on first use by RuntimeLoader, which keeps the APK small. Only compileOnly above.
        jniLibs.excludes += setOf("**/libsherpa-onnx-jni.so")
        jniLibs.useLegacyPackaging = false
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/LICENSE*", "META-INF/DEPENDENCIES")
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.nanohttpd)
    implementation(libs.okhttp)
    implementation(libs.commons.compress)
    // Packages the sherpa-onnx Kotlin API (≈260 KB) but not its 26 MB JNI library — see packaging.jniLibs.excludes.
    implementation(files("libs/sherpa-onnx.aar"))
    debugImplementation(libs.androidx.compose.ui.tooling)
}
