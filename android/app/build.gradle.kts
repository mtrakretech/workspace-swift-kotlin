import groovy.json.JsonSlurper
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
        resValues = true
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
            test.maxParallelForks = 3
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

// Push needs the Firebase file, which is not in this repository. Without it, or without this app's name in it, the app
// works and gets no alerts. These are the four values the app needs, under the names Firebase looks for.
val firebase = file("google-services.json").takeIf { it.exists() }?.let { JsonSlurper().parse(it) as Map<*, *> }

// The free font Outfit lies in this repository once, with the iPhone app. Android wants small letters in the names of its files.
abstract class OutfitFont : DefaultTask() {
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val from: DirectoryProperty
    @get:OutputDirectory abstract val res: DirectoryProperty
    @get:OutputDirectory abstract val assets: DirectoryProperty

    @TaskAction fun copy() {
        val fonts = res.get().dir("font").asFile.apply { deleteRecursively(); mkdirs() }
        for (font in from.get().asFile.listFiles { file -> file.extension == "ttf" }!!) font.copyTo(fonts.resolve(font.name.lowercase().replace('-', '_')))
        from.get().file("OFL.txt").asFile.copyTo(assets.get().file("outfit-licence.txt").asFile, overwrite = true)
    }
}

androidComponents.onVariants { variant ->
    val outfit = tasks.register<OutfitFont>("outfitFont${variant.name.replaceFirstChar { it.uppercase() }}") { from = rootDir.resolve("../ios/Workspace/Look/Outfit") }
    variant.sources.res?.addGeneratedSourceDirectory(outfit, OutfitFont::res)
    variant.sources.assets?.addGeneratedSourceDirectory(outfit, OutfitFont::assets)
}

androidComponents.onVariants { variant ->
    val name = variant.applicationId.get()
    val client = (firebase?.get("client") as? List<*>).orEmpty().map { it as Map<*, *> }.firstOrNull { client ->
        val info = client["client_info"] as Map<*, *>
        (info["android_client_info"] as? Map<*, *>)?.get("package_name") == name
    } ?: return@onVariants
    val project = firebase!!["project_info"] as Map<*, *>
    mapOf(
        "google_app_id" to (client["client_info"] as Map<*, *>)["mobilesdk_app_id"],
        "gcm_defaultSenderId" to project["project_number"],
        "google_api_key" to ((client["api_key"] as List<*>).first() as Map<*, *>)["current_key"],
        "project_id" to project["project_id"],
    ).forEach { (key, value) -> variant.resValues.put(variant.makeResValueKey("string", key), com.android.build.api.variant.ResValue(value.toString())) }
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
    implementation(libs.media3.session)
    // Draws one's own stickers into a film before it is sent.
    implementation(libs.media3.transformer)
    implementation(libs.media3.effect)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.video)
    implementation(libs.camera.compose)
    // Loads new stories before the app is opened, also when the push message came without a connection.
    implementation(libs.androidx.work)
    implementation(libs.document.scanner)
    implementation(libs.firebase.messaging)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test)
    debugImplementation(libs.compose.ui.test.manifest)
}
