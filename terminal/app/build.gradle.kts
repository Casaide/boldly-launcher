plugins {
    id("com.android.application")
}

// Boldly Terminal: its own app, released on its own, signed with the Boldly
// key so it can talk to the launcher. Android framework only, no libraries.
// The terminal core (libboldlyterm.so) is Go, built by build.sh from
// Casaide/boldly's term package into src/main/jniLibs (not committed).
android {
    namespace = "casa.cassidy.boldly.term"
    compileSdk = 36

    defaultConfig {
        applicationId = "casa.cassidy.boldly.term"
        minSdk = 29
        targetSdk = 36
        versionCode = providers.gradleProperty("boldly.versionCode").orNull?.toInt() ?: 1
        versionName = providers.gradleProperty("boldly.versionName").orNull ?: "0.1"
        // Play builds (play.sh, -Pboldly.play=true): no All files access, which
        // Play only allows for file managers and the like. Phone files becomes a
        // shared Terminal folder instead (a name Android grants nothing for).
        val play = providers.gradleProperty("boldly.play").orNull == "true"
        manifestPlaceholders["allFiles"] = if (play) "casa.cassidy.boldly.term.permission.NO_ALL_FILES" else "android.permission.MANAGE_EXTERNAL_STORAGE"
        ndk { abiFilters += (providers.gradleProperty("boldly.abis").orNull ?: "arm64-v8a,x86_64").split(",") }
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

    packaging { jniLibs { useLegacyPackaging = true } }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
