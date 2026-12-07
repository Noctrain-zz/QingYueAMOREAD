import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

fun loadOptionalProperties(fileName: String): Properties {
    val props = Properties()
    val file = rootProject.file(fileName)
    if (file.isFile) {
        file.inputStream().use { props.load(it) }
    }
    return props
}

fun resolveConfig(envKey: String, props: Properties, propKey: String): String {
    val envValue = System.getenv(envKey)?.trim().orEmpty()
    if (envValue.isNotEmpty()) return envValue
    return props.getProperty(propKey)?.trim().orEmpty()
}

fun buildConfigString(value: String): String {
    val escaped = value.replace("\\", "\\\\").replace("\"", "\\\"")
    return "\"$escaped\""
}

val keystoreProps = loadOptionalProperties("keystore.properties")
val sourceProps = loadOptionalProperties("source.properties")

val primaryBaseUrl = resolveConfig("QINGYUE_PRIMARY_BASE_URL", sourceProps, "primaryBaseUrl")
val defaultBaseUrl = resolveConfig("QINGYUE_DEFAULT_BASE_URL", sourceProps, "defaultBaseUrl")
val releasePageUrl = resolveConfig("QINGYUE_RELEASE_PAGE_URL", sourceProps, "releasePageUrl")
val defaultMirrors = resolveConfig("QINGYUE_DEFAULT_MIRRORS", sourceProps, "defaultMirrors")
val deprecatedUrls = resolveConfig("QINGYUE_DEPRECATED_URLS", sourceProps, "deprecatedUrls")

val releaseStoreFilePath = resolveConfig("QINGYUE_STORE_FILE", keystoreProps, "storeFile")
val releaseStorePwd = resolveConfig("QINGYUE_STORE_PWD", keystoreProps, "storePassword")
val releaseKeyAlias = resolveConfig("QINGYUE_KEY_ALIAS", keystoreProps, "keyAlias")
val releaseKeyPwd = resolveConfig("QINGYUE_KEY_PWD", keystoreProps, "keyPassword")
val resolvedReleaseStoreFile = releaseStoreFilePath
    .takeIf { it.isNotEmpty() }
    ?.let { rootProject.file(it) }
val hasReleaseSigning = resolvedReleaseStoreFile != null &&
    resolvedReleaseStoreFile.isFile &&
    releaseStorePwd.isNotEmpty() &&
    releaseKeyAlias.isNotEmpty() &&
    releaseKeyPwd.isNotEmpty()

val resolvedVersionCode = providers.gradleProperty("appVersionCode")
    .map { it.trim().toInt() }
    .orElse(30)
    .get()
val resolvedVersionName = providers.gradleProperty("appVersionName")
    .map { it.trim() }
    .filter { it.isNotEmpty() }
    .orElse("2.0.10")
    .get()

android {
    namespace = "com.qingyue.reader"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.qingyue.reader"
        minSdk = 26
        targetSdk = 35
        versionCode = resolvedVersionCode
        versionName = resolvedVersionName

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "PRIMARY_BASE_URL", buildConfigString(primaryBaseUrl))
        buildConfigField("String", "DEFAULT_BASE_URL", buildConfigString(defaultBaseUrl))
        buildConfigField("String", "RELEASE_PAGE_URL", buildConfigString(releasePageUrl))
        buildConfigField("String", "DEFAULT_MIRRORS", buildConfigString(defaultMirrors))
        buildConfigField("String", "DEPRECATED_URLS", buildConfigString(deprecatedUrls))
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = resolvedReleaseStoreFile
                storePassword = releaseStorePwd
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPwd
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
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
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

tasks.matching { it.name == "kspReleaseKotlin" }.configureEach {
    mustRunAfter("kspDebugKotlin")
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.foundation:foundation")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.navigation:navigation-compose:2.8.5")

    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jsoup:jsoup:1.18.3")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    testImplementation("junit:junit:4.13.2")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
