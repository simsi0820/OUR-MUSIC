plugins { id("com.android.library"); id("org.jetbrains.kotlin.multiplatform") }
kotlin {
    androidTarget()
    jvm()
    jvmToolchain(17)
    sourceSets { commonMain.dependencies { implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0") } }
}
android {
    namespace = "com.ourmusic.foundation.shared"
    compileSdk = 35
    defaultConfig { minSdk = 26 }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
