import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// The signing key lives outside the repository. Without it (another PC, CI) builds fall back to the local debug key.
val signingDir = rootDir.resolve(providers.gradleProperty("vsmobile.signingDir").getOrElse("../../vocabsieve-mobile-key"))
val signingProps = signingDir.resolve("signing.properties").takeIf { it.isFile }
    ?.let { file -> Properties().apply { file.inputStream().use(::load) } }

// -Pvsmobile.play=true builds for Google Play. Play forbids using a service against its terms, so that build leaves out
// the unofficial address Google Translate is otherwise asked at; its users need a Lingva server or a dictionary.
val forPlay = providers.gradleProperty("vsmobile.play").orNull == "true"

android {
    namespace = "app.vsmobile"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.vsmobile"
        minSdk = 29
        targetSdk = 36
        versionCode = 66
        versionName = "0.17.0"
        val googleTranslateUrl = if (forPlay) "" else "https://translate.googleapis.com/translate_a/single"
        buildConfigField("String", "GOOGLE_TRANSLATE_URL", "\"$googleTranslateUrl\"")
    }

    signingConfigs {
        signingProps?.let { props ->
            create("release") {
                storeFile = signingDir.resolve(props.getProperty("storeFile"))
                storePassword = props.getProperty("password")
                keyAlias = props.getProperty("keyAlias")
                keyPassword = props.getProperty("password")
            }
        }
    }

    buildTypes {
        release {
            // tools/sign-release.sh makes the APK to install; tools/build-play-bundle.sh the bundle for Google Play.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    lint {
        // The AnkiDroid API aar ships AnkiDroid-internal lint rules that would flag our own code.
        disable += "DirectSystemCurrentTimeMillisUsage"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { it.jvmArgs("--enable-native-access=ALL-UNNAMED") }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.documentfile)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.xz)
    implementation(libs.ankidroid.api)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.kotlinx.coroutines.test)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
