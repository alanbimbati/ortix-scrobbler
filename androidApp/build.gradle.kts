import com.android.build.gradle.internal.cxx.configure.gradleLocalProperties
import com.mikepenz.aboutlibraries.plugin.DuplicateMode
import com.mikepenz.aboutlibraries.plugin.StrictMode

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.aboutlibraries)
    alias(libs.plugins.baselineprofile)
}

val APP_ID = rootProject.extra["APP_ID"] as String
val NAMESPACE = rootProject.extra["NAMESPACE"] as String
val VER_CODE = rootProject.extra["VER_CODE"] as Int
val VER_NAME = rootProject.extra["VER_NAME"] as String
val APP_NAME = rootProject.extra["APP_NAME"] as String
val APP_NAME_NO_SPACES = rootProject.extra["APP_NAME_NO_SPACES"] as String

kotlin {
    jvmToolchain(25)
}

android {
//    buildToolsVersion = "37.0.0"

    compileSdk {
        version = release(libs.versions.targetSdk.get().toInt()) {
            minorApiLevel = libs.versions.sdkMinor.get().toInt()
        }
    }

    defaultConfig {
        applicationId = APP_ID
        namespace = "$NAMESPACE.androidApp"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = VER_CODE
        versionName = VER_NAME
        base.archivesName = APP_NAME_NO_SPACES
    }

    compileOptions {
        // java.time exists only from API 26, minSdk is lower
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures {
        aidl = false
        resValues = false
        shaders = false
    }

    buildTypes {
        getByName("release") {
            isShrinkResources = true
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }

        getByName("debug") {
            versionNameSuffix = " DEBUG"
        }

        create("releaseGithub") {
            initWith(getByName("release"))
        }
    }

    packaging {
        resources {
            excludes.add("/META-INF/**/*.txt")
            excludes.add("/META-INF/native-image/**")
            excludes.add("DebugProbesKt.bin")
        }

        jniLibs {
            useLegacyPackaging = false
            // remove the need for heavyweight ndk
            keepDebugSymbols.add("**/*.so")
        }

        bundle {
            language {
                enableSplit = false
            }
        }

        dex {
            useLegacyPackaging = false
        }
    }

    lint {
        toolchain {
            languageVersion = JavaLanguageVersion.of(25)
        }
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = true
    }

    signingConfigs {
        val localProperties = gradleLocalProperties(rootDir, project.providers)

        val releaseKeystorePath = localProperties.getProperty("release.keystorePath")
        val releaseStorePassword = localProperties.getProperty("release.storePassword")
        val releaseAlias = localProperties.getProperty("release.alias")
        val releasePassword = localProperties.getProperty("release.password")

        if (
            releaseKeystorePath != null &&
            releaseStorePassword != null &&
            releaseAlias != null &&
            releasePassword != null
        ) {
            register("release") {
                storeFile = file(releaseKeystorePath)
                storePassword = releaseStorePassword
                keyAlias = releaseAlias
                keyPassword = releasePassword
            }
        }

        val releaseGithubKeystorePath = localProperties.getProperty("releaseGithub.keystorePath")
        val releaseGithubStorePassword = localProperties.getProperty("releaseGithub.storePassword")
        val releaseGithubAlias = localProperties.getProperty("releaseGithub.alias")
        val releaseGithubPassword = localProperties.getProperty("releaseGithub.password")

        if (
            releaseGithubKeystorePath != null &&
            releaseGithubStorePassword != null &&
            releaseGithubAlias != null &&
            releaseGithubPassword != null
        ) {
            register("releaseGithub") {
                storeFile = file(releaseGithubKeystorePath)
                storePassword = releaseGithubStorePassword
                keyAlias = releaseGithubAlias
                keyPassword = releaseGithubPassword
            }
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.findByName("releaseGithub")
//            signingConfig = signingConfigs.findByName("release")
        }

        getByName("release") {
            signingConfig = signingConfigs.findByName("release")
        }

        getByName("releaseGithub") {
            signingConfig = signingConfigs.findByName("releaseGithub")
        }
    }
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    implementation(projects.composeApp)
//        "baselineProfile"(project(mapOf("path" to ":baselineprofile")))

    androidTestImplementation(libs.test.uiautomator)
    androidTestImplementation(libs.test.runner)
    androidTestImplementation(libs.test.espresso.core)
    androidTestImplementation(libs.test.junit)
}

baselineProfile {
    dexLayoutOptimization = true
}

aboutLibraries {
    offlineMode = true

    collect {
        configPath = File("../aboutLibsConfig")
        fetchRemoteLicense = false
        fetchRemoteFunding = false
        license.strictMode = StrictMode.WARN
        library.duplicationMode = DuplicateMode.MERGE
    }

    export {
        excludeFields = listOf(
            "developers",
            "funding",
            "description",
            "organization",
            "content",
            "connection",
            "developerConnection"
        )

        outputFile =
            file("../composeApp/src/androidMain/composeResources/files/aboutlibraries.json")
    }
}

tasks.register<Copy>("copyGithubReleaseApk") {
    from("build/outputs/apk/releaseGithub")
    into("../dist")
    include("*-releaseGithub.apk")
    rename(
        "(.*)-releaseGithub.apk",
        "$APP_NAME_NO_SPACES-android-universal.apk"
    )
}

tasks.configureEach {
    when (name) {
        "packageReleaseGithub" -> {
            finalizedBy("copyGithubReleaseApk")
        }

        "exportLibraryDefinitions" -> {
            finalizedBy(":composeApp:copyNonXmlValueResourcesForAndroidMain")
        }

        "packageReleaseGithubResources", "packageReleaseResources" -> {
            finalizedBy("exportLibraryDefinitions")
        }

    }
}