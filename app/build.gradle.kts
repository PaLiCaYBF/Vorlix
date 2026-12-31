plugins { id("com.android.application"); kotlin("android"); id("org.jetbrains.kotlin.plugin.compose") }
kotlin { jvmToolchain(17) }
android {
    namespace = "vorlix.app"
    compileSdk = 35
    defaultConfig { applicationId = "vorlix.app"; minSdk = 28; targetSdk = 35; versionCode = 6; versionName = "0.6.0" }
    val store = System.getenv("KEYSTORE_FILE")
    if (store != null) {
        val key = signingConfigs.create("vorlix") {
            storeFile = file(store); storeType = "PKCS12"; keyAlias = "vorlix"
            storePassword = System.getenv("KEYSTORE_PASSWORD"); keyPassword = storePassword
        }
        buildTypes.getByName("release").signingConfig = key
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    packaging { resources { excludes += "META-INF/versions/**" } }
}
dependencies {
    implementation(project(":core"))
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
}
