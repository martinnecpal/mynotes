import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// App key pre Dropbox: v CI z -PdropboxAppKey (Secret), lokálne z local.properties (dropbox.appKey=…).
// Nie je to tajný kľúč, ale do gitu nepatrí. Bez neho je synchronizácia vypnutá.
val dropboxAppKey: String = (findProperty("dropboxAppKey") as String? ?: Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}.getProperty("dropbox.appKey", "")).trim()

android {
    namespace = "sk.peropoznamky"
    compileSdk = 36

    defaultConfig {
        applicationId = "sk.peropoznamky"
        minSdk = 29
        targetSdk = 36
        // GitHub Actions dosadí rastúce číslo (-PversionCode), aby sa každé zostavenie
        // dalo nainštalovať cez predchádzajúce. Lokálne zostavenia majú 2.
        versionCode = (project.findProperty("versionCode") as String?)?.toInt() ?: 2
        versionName = "0.11.1"
        buildConfigField("String", "DROPBOX_APP_KEY", "\"$dropboxAppKey\"")
        // Priečinok v Dropboxe; prázdny = koreň priečinka aplikácie.
        buildConfigField("String", "DROPBOX_FOLDER", "\"\"")
    }

    // Podpisový kľúč: súbor keystore.properties v koreni projektu (nie je v gite).
    // Bez neho sa release podpíše debug kľúčom.
    val keyProps = Properties().apply {
        val f = rootProject.file("keystore.properties")
        if (f.exists()) f.inputStream().use { load(it) }
    }
    signingConfigs {
        if (keyProps.containsKey("storeFile")) {
            create("release") {
                storeFile = file(keyProps.getProperty("storeFile"))
                storePassword = keyProps.getProperty("storePassword")
                keyAlias = keyProps.getProperty("keyAlias")
                keyPassword = keyProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        // Testovacia verzia na vývoj: iné ID balíka, takže sa v tablete nainštaluje
        // VEDĽA ostrej aplikácie (vlastné poznámky, vlastná ikona s nápisom DEBUG).
        // Podpisuje sa lokálnym debug kľúčom – ostrú aplikáciu nikdy neprepíše.
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            buildConfigField("String", "DROPBOX_FOLDER", "\"/debug\"") // testovacie poznámky oddelene od skutočných
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions { unitTests.isReturnDefaultValues = true }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    val ink = "1.0.0"
    implementation("androidx.ink:ink-authoring:$ink")
    implementation("androidx.ink:ink-brush:$ink")
    implementation("androidx.ink:ink-geometry:$ink")
    implementation("androidx.ink:ink-rendering:$ink")
    implementation("androidx.ink:ink-strokes:$ink")

    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation(platform("androidx.compose:compose-bom:2025.12.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517") // v Androide je vstavaný, v JVM testoch iba prázdna náhrada
}
