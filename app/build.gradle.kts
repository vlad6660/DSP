import java.util.Properties
import java.io.File
plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
// подпись: файл с ключом и паролями — вне проекта (переменная окружения DSP_SIGNING)
val signProps = Properties()
System.getenv("DSP_SIGNING")?.let { f: String -> val fl = File(f); if (fl.exists()) fl.inputStream().use { s: java.io.InputStream -> signProps.load(s) } }

android {
    namespace = "app.carsound"
    compileSdk = 37
    defaultConfig {
        applicationId = "app.carsound"
        minSdk = 29
        targetSdk = 37
        versionCode = 185
        versionName = "1.0.92"
    }
    // Подпись релиза — личный ключ владельца. Ключа и паролей в исходниках нет: путь к файлу с ними задаётся
    // переменной окружения DSP_SIGNING (файл signing.properties: storeFile, storePassword, keyAlias, keyPassword).
    // Без него релиз собирается неподписанным — подписать можно потом своим ключом (apksigner).
    signingConfigs {
        if (signProps.getProperty("storeFile") != null) create("release") {
            storeFile = file(signProps.getProperty("storeFile")); storePassword = signProps.getProperty("storePassword")
            keyAlias = signProps.getProperty("keyAlias"); keyPassword = signProps.getProperty("keyPassword") }
    }
    buildTypes {
        getByName("release") { isMinifyEnabled = false; signingConfig = signingConfigs.findByName("release") }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    testOptions { unitTests.isReturnDefaultValues = true; unitTests.isIncludeAndroidResources = true; unitTests.all { it.systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2/"); it.maxHeapSize = "3g" } }
    androidResources { noCompress += listOf("html","js","json","png","webmanifest","dat") }
}
dependencies {
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core:1.6.1")
}
