import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.roborazzi)
}

// The apps in use today end at build 18, and a phone refuses a lower number.
val build = 100 + providers.gradleProperty("buildNumber").orElse("0").get().toInt()

android {
    namespace = "com.violakrd.workspace"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "com.violakrd.workspace"
        minSdk = 24
        targetSdk = 36
        versionCode = build
        versionName = "2.0.0"
        buildConfigField("String", "SITE", "\"https://workspace.violakrd.com/\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // Sits beside the app people use now, so it can be tried without touching it and without its key.
        create("preview") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            applicationIdSuffix = ".next"
            versionNameSuffix = "-preview"
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions.unitTests {
        isIncludeAndroidResources = true
        all { test ->
            test.maxHeapSize = "3g"
            test.systemProperty("fixtures", rootDir.resolve("../contract/fixtures").absolutePath)
            test.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
        }
    }

    packaging.resources.excludes += setOf("META-INF/{AL2.0,LGPL2.1}", "META-INF/versions/**", "DebugProbesKt.bin")
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
        optIn.addAll(
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
            "androidx.compose.foundation.ExperimentalFoundationApi",
            "androidx.compose.foundation.layout.ExperimentalLayoutApi",
        )
    }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.kotlinx.coroutines.android)
    coreLibraryDesugaring(libs.desugar)

    implementation(libs.androidx.core)
    implementation(libs.androidx.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.browser)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.animation)
    implementation(libs.compose.material3)

    implementation(libs.coil.compose)
    implementation(libs.coil.okhttp)
    implementation(libs.coil.svg)
    implementation(libs.haze)
    // Reads the words of the team schedule. Its other half, for signed and locked files, stays out.
    implementation(libs.pdfbox) { exclude(group = "org.bouncycastle") }
    implementation(libs.haze.blur)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.okhttp)
    implementation(libs.media3.compose)
    implementation(libs.document.scanner)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test)
    debugImplementation(libs.compose.ui.test.manifest)
}
