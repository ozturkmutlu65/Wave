/**
 * Compile-time stand-in for the device's qcom.fmradio library
 * (/system/framework/qcom.fmradio.jar). The app only compiles against it
 * (compileOnly) and uses the real one at runtime through <uses-library>.
 */
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "qcom.fmradio.stub"
    compileSdk = 36

    defaultConfig {
        minSdk = 30
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
