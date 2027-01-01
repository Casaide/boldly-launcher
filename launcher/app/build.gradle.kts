plugins {
    id("com.android.application")
}

// Boldly: the launcher, as its own app. Android framework only, with two
// exceptions: zxing-cpp, built here from pinned source, which reads and draws
// saved codes (src/main/cpp), and androidx.webkit (pinned, checked in
// gradle/verification-metadata.xml), which gives site plugins a message
// channel only their own site can use (Sites.kt). Every build is signed with the same Boldly key, so each one
// installs over the last. The key never goes in the repo: put its path and
// passwords in ~/.gradle/gradle.properties (boldly.store, boldly.storePassword,
// boldly.alias, boldly.keyPassword). build.sh does this from the project files.
android {
    namespace = "casa.cassidy.boldly"
    // Calls newer than minSdk crash on older phones; CI runs lint for them.
    lint {
        checkOnly += "NewApi"
        abortOnError = true
    }
    compileSdk = 36
    ndkVersion = "30.0.16248370"
    buildFeatures { resValues = true }

    defaultConfig {
        applicationId = "casa.cassidy.boldly"
        minSdk = 30
        targetSdk = 36
        versionCode = providers.gradleProperty("boldly.versionCode").orNull?.toInt() ?: 1
        // Play builds (play.sh, -Pboldly.play=true): no background location, fewer events.
        val play = providers.gradleProperty("boldly.play").orNull == "true"
        resValue("bool", "play", play.toString())
        // Places need location all the time; Play reviews that separately, so
        // the Play build doesn't ask for it (a name Android grants nothing for).
        manifestPlaceholders["backgroundLocation"] = if (play) "casa.cassidy.boldly.permission.NO_BACKGROUND_LOCATION" else "android.permission.ACCESS_BACKGROUND_LOCATION"
        versionName = providers.gradleProperty("boldly.versionName").orNull ?: "0.1"
        // Phones (and Apple-silicon emulators); -Pboldly.abis=arm64-v8a,x86_64 adds other emulators.
        ndk { abiFilters += (providers.gradleProperty("boldly.abis").orNull ?: "arm64-v8a").split(",") }
        externalNativeBuild { cmake { arguments += listOf("-DANDROID_STL=c++_static", "-DCMAKE_BUILD_TYPE=MinSizeRel"); cppFlags += listOf("-Os", "-ffunction-sections", "-fdata-sections") } }
    }

    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "4.1.2" } }

    signingConfigs {
        create("boldly") {
            providers.gradleProperty("boldly.store").orNull?.let { storeFile = file(it) }
            storePassword = providers.gradleProperty("boldly.storePassword").orNull
            keyAlias = providers.gradleProperty("boldly.alias").orNull
            keyPassword = providers.gradleProperty("boldly.keyPassword").orNull
        }
    }

    buildTypes {
        val signed = providers.gradleProperty("boldly.store").isPresent
        debug { if (signed) signingConfig = signingConfigs.getByName("boldly") }
        release {
            isMinifyEnabled = false
            if (signed) signingConfig = signingConfigs.getByName("boldly")
        }
    }

    // Play's own update prompt is only in the Play build (src/play); the build
    // for GitHub has none (src/github) and no Play library.
    val store = if (providers.gradleProperty("boldly.play").orNull == "true") "play" else "github"
    sourceSets.getByName("main") { kotlin.directories.add("src/$store/java") }

    // The code reader is kept compressed in the APK: about 0.6 MB, not 1 MB.
    packaging { jniLibs { useLegacyPackaging = true } }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // Site plugins: addWebMessageListener and addDocumentStartJavaScript, locked to the plugin's site.
    // Its classes never use androidx.core, so that (and the lifecycle, collection
    // and parcel libraries it brings) is left out.
    implementation("androidx.webkit:webkit:1.18.0") { exclude(group = "androidx.core") }
    // Play's in-app updates (Play build only), the same four parts Ekho uses.
    // The androidx libraries Play services' basement asks for are left out:
    // nothing the update prompt runs needs them.
    if (providers.gradleProperty("boldly.play").orNull == "true") {
        implementation("com.google.android.play:app-update:2.1.0") { isTransitive = false }
        implementation("com.google.android.play:core-common:2.0.3") { isTransitive = false }
        implementation("com.google.android.gms:play-services-tasks:18.0.2") { isTransitive = false }
        implementation("com.google.android.gms:play-services-basement:18.1.0") { isTransitive = false }
    }
}
