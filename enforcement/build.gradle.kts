plugins {
    alias(libs.plugins.android.library)

}

android {
    namespace = "com.screentracker.enforcement"
    compileSdk = 36

    defaultConfig {
        minSdk = 29
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":core-policy"))
    implementation(libs.androidx.core.ktx)
}
