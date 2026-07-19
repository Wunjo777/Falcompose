plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.example.runtime_client"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        minSdk = 26

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Reserved for future Native Agent implementation.
        // ndk {
        //     abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
        // }
        // externalNativeBuild {
        //     cmake {
        //         arguments("-DCMAKE_BUILD_TYPE=Release")
        //     }
        // }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    buildFeatures {
        compose = true
    }

    // Reserved for future Native Agent implementation.
    // Uncomment when native C++ JVMTI agent is ready.
    // externalNativeBuild {
    //     cmake {
    //         path("src/main/cpp/CMakeLists.txt")
    //         version = "3.22.1"
    //     }
    // }
}

dependencies {
    // Compose BOM — manages Compose library versions consistently
    implementation(platform(libs.androidx.compose.bom))

    // Compose Runtime — needed for ComposeInvalidator to trigger recomposition
    implementation(libs.androidx.compose.runtime)

    // Coroutines — async patch application & lifecycle
    implementation(libs.kotlinx.coroutines.android)

    // AndroidX Core
    implementation(libs.androidx.core.ktx)

    // Testing
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
}
