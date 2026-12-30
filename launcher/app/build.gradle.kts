plugins {
    id("com.android.application")
}

// Boldly: the launcher, as its own app. Android framework only,
// no libraries. Every build is signed with the same Boldly key, so each one
// installs over the last. The key never goes in the repo: put its path and
// passwords in ~/.gradle/gradle.properties (boldly.store, boldly.storePassword,
// boldly.alias, boldly.keyPassword). build.sh does this from the project files.
android {
    namespace = "casa.cassidy.boldly"
    compileSdk = 36
    buildFeatures { resValues = true }

    defaultConfig {
        applicationId = "casa.cassidy.boldly"
        minSdk = 29
        targetSdk = 36
        versionCode = providers.gradleProperty("boldly.versionCode").orNull?.toInt() ?: 1
        // Play builds (play.sh, -Pboldly.play=true): testing tools start off.
        val play = providers.gradleProperty("boldly.play").orNull == "true"
        resValue("bool", "play", play.toString())
        // Places need location all the time; Play reviews that separately, so
        // the Play build doesn't ask for it (a name Android grants nothing for).
        manifestPlaceholders["backgroundLocation"] = if (play) "casa.cassidy.boldly.permission.NO_BACKGROUND_LOCATION" else "android.permission.ACCESS_BACKGROUND_LOCATION"
        versionName = providers.gradleProperty("boldly.versionName").orNull ?: "0.1"
    }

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

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
