import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest


plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.secrets)
}


/**
 * The preview eye-focus detector loads this model from Android assets at runtime.
 * Keep it generated under build/ so the APK always includes the real model without
 * requiring a network connection on the device. The pinned SHA-256 prevents silently
 * packaging an incompatible or changed upstream model.
 */
val eyeFocusAssetDirectory = layout.buildDirectory.dir("generated/eyeFocusAssets")
val eyeFocusModelFile = eyeFocusAssetDirectory.map { it.file("blaze_face_full_range.tflite") }
val eyeFocusModelUrl =
    "https://huggingface.co/litert-community/MediaPipe-FaceDetector-BlazeFace-Full-Range/resolve/main/blaze_face_full_range.tflite"
val eyeFocusModelSha256 = "3698b18f063835bc609069ef052228fbe86d9c9a6dc8dcb7c7c2d69aed2b181b"

/**
 * Cinematic depth engines are bundled as APK assets so first launch works offline.
 * Both downloads are pinned by SHA-256 and the exact model I/O contracts are
 * implemented in DepthEstimator. Files are written under build/ and never stored
 * in app-private storage on the device.
 */
val cinematicAssetDirectory = layout.buildDirectory.dir("generated/cinematicAssets")
data class CinematicModelAsset(
    val assetName: String,
    val url: String,
    val sha256: String,
    val expectedSize: Long,
)
val cinematicModelAssets = listOf(
    CinematicModelAsset(
        assetName = "depth_models/depth_anything_v2_small.tflite",
        url = "https://huggingface.co/litert-community/depth-anything-v2-small/resolve/main/tflite/depth_anything_v2_small_wi8_afp32.tflite",
        sha256 = "f74509422e4a9270a354b249a9193abdd4903354be63701262238a7f4b869611",
        expectedSize = 27_733_680L,
    ),
    CinematicModelAsset(
        assetName = "depth_models/midas_small.tflite",
        url = "https://huggingface.co/litert-community/MiDaS-small/resolve/main/midas_small_256_fp16.tflite",
        sha256 = "bec9bce704789e504ec306196fcb0aabe90fd25c2b9d7db382339741950890ca",
        expectedSize = 33_507_904L,
    ),
    CinematicModelAsset(
        assetName = "tracking_models/efficientdet_lite0_int8.tflite",
        url = "https://huggingface.co/litert-community/MediaPipe-ObjectDetector-EfficientDet-Lite0/resolve/main/efficientdet_lite0_int8.tflite",
        sha256 = "0720bf247bd76e6594ea28fa9c6f7c5242be774818997dbbeffc4da460c723bb",
        expectedSize = 4_602_795L,
    ),
    CinematicModelAsset(
        assetName = "segmentation_models/selfie_segmenter.tflite",
        url = "https://huggingface.co/litert-community/MediaPipe-ImageSegmenter-Selfie-Square/resolve/main/selfie_segmenter.tflite",
        sha256 = "191ac9529ae506ee0beefa6b2c945a172dab9d07d1e802a290a4e4038226658b",
        expectedSize = 249_537L,
    ),
)
val downloadCinematicModels by tasks.registering {
    inputs.property("modelUrls", cinematicModelAssets.joinToString("|") { it.url })
    inputs.property("modelSha256", cinematicModelAssets.joinToString("|") { it.sha256 })
    outputs.dir(cinematicAssetDirectory)

    doLast {
        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            return digest.digest().joinToString("") { byte ->
                (byte.toInt() and 0xff).toString(16).padStart(2, '0')
            }
        }

        val root = cinematicAssetDirectory.get().asFile
        for (model in cinematicModelAssets) {
            val outputFile = File(root, model.assetName)
            if (outputFile.isFile &&
                outputFile.length() == model.expectedSize &&
                sha256(outputFile) == model.sha256
            ) {
                logger.lifecycle("Bundled cinematic model verified: ${model.assetName}")
                continue
            }

            outputFile.parentFile.mkdirs()
            val tempFile = File(outputFile.parentFile, "${outputFile.name}.download")
            val connection = URL(model.url).openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = true
                connection.connectTimeout = 30_000
                connection.readTimeout = 300_000
                connection.setRequestProperty("User-Agent", "CameraPro-Android-build")
                connection.inputStream.use { input ->
                    tempFile.outputStream().use { output -> input.copyTo(output) }
                }

                if (tempFile.length() != model.expectedSize) {
                    throw GradleException(
                        "Cinematic model size mismatch for ${model.assetName}: " +
                            "expected ${model.expectedSize}, got ${tempFile.length()}"
                    )
                }
                val actualSha256 = sha256(tempFile)
                if (actualSha256 != model.sha256) {
                    throw GradleException(
                        "Cinematic model checksum mismatch for ${model.assetName}: " +
                            "expected ${model.sha256}, got $actualSha256"
                    )
                }
                if (!tempFile.renameTo(outputFile)) {
                    tempFile.copyTo(outputFile, overwrite = true)
                }
                logger.lifecycle("Bundled cinematic model: ${model.assetName}")
            } finally {
                connection.disconnect()
                tempFile.delete()
            }
        }
    }
}


/**
 * SamsungLabs Time-Aware AWB checkpoint exporter.
 * Local builds without Python/PyTorch retain native Camera2 AWB; CI installs the pinned
 * CPU PyTorch wheel so the pretrained model is included in the APK.
 */
val timeAwareAwbAssetDirectory = layout.buildDirectory.dir("generated/timeAwareAwbAssets")
val timeAwareAwbModelFile = timeAwareAwbAssetDirectory.map { it.file("time_aware_awb.bin") }
val timeAwareAwbCheckpoint = file("src/main/assets/time_aware_awb/model-awb.pt")
val exportTimeAwareAwbModel by tasks.registering {
    inputs.file(timeAwareAwbCheckpoint)
    outputs.file(timeAwareAwbModelFile)
    doLast {
        val output = timeAwareAwbModelFile.get().asFile
        if (output.isFile && output.length() == 4898L * 4L) return@doLast
        output.parentFile.mkdirs()
        val python = providers.gradleProperty("pythonExecutable").orElse("python3").get()
        try {
            val process = ProcessBuilder(
                python,
                rootProject.file("tools/export_time_aware_awb.py").absolutePath,
                timeAwareAwbCheckpoint.absolutePath,
                output.absolutePath
            ).redirectErrorStream(true).start()
            val log = process.inputStream.bufferedReader().use { it.readText() }
            val exitCode = process.waitFor()
            if (log.isNotBlank()) logger.lifecycle(log.trim())
            if (exitCode != 0 || !output.isFile || output.length() != 4898L * 4L) {
                output.delete()
                logger.warn("Time-Aware AWB weights were not exported; Camera2 native AWB fallback will be used. Install Python 3 + PyTorch to package the model.")
            }
        } catch (error: Exception) {
            output.delete()
            logger.warn("Time-Aware AWB exporter unavailable (${error.message}); native Camera2 AWB fallback remains active.")

        }
    }
}

val downloadEyeFocusModel by tasks.registering {
    inputs.property("modelUrl", eyeFocusModelUrl)
    inputs.property("modelSha256", eyeFocusModelSha256)
    outputs.file(eyeFocusModelFile)

    doLast {
        val outputFile = eyeFocusModelFile.get().asFile

        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            return digest.digest().joinToString("") { byte ->
                (byte.toInt() and 0xff).toString(16).padStart(2, '0')
            }
        }

        if (outputFile.isFile && sha256(outputFile) == eyeFocusModelSha256) {
            return@doLast
        }

        outputFile.parentFile.mkdirs()
        val tempFile = File(outputFile.parentFile, "${outputFile.name}.download")
        val connection = URL(eyeFocusModelUrl).openConnection()
            as HttpURLConnection
        try {
            connection.instanceFollowRedirects = true
            connection.connectTimeout = 30_000
            connection.readTimeout = 120_000
            connection.setRequestProperty("User-Agent", "CameraPro-Android-build")
            connection.inputStream.use { input ->
                tempFile.outputStream().use { output -> input.copyTo(output) }
            }

            val actualSha256 = sha256(tempFile)
            if (actualSha256 != eyeFocusModelSha256) {
                throw GradleException(
                    "Eye-focus model checksum mismatch: expected $eyeFocusModelSha256, got $actualSha256"
                )
            }
            if (!tempFile.renameTo(outputFile)) {
                tempFile.copyTo(outputFile, overwrite = true)
            }
        } finally {
            connection.disconnect()
            tempFile.delete()
        }
    }
}

fun String.toBuildConfigString(): String =
    "\"${replace("\\", "\\\\").replace("\"", "\\\"")}\""

android {
    namespace = "com.hinnka.mycamera"
    compileSdk = 36
    ndkVersion = "29.0.14206865"

    defaultConfig {
        applicationId = "com.hinnka.mycamera"
        minSdk = 30
        targetSdk = 36
        versionCode = 162
        versionName = "1.28.4"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        
        ndk {
            abiFilters += listOf("arm64-v8a")
        }

        externalNativeBuild {
            cmake {
                arguments += "-DCMAKE_SHARED_LINKER_FLAGS=-Wl,-z,max-page-size=16384"
                // Build the JNI library and its dependencies, excluding libjpeg tools/tests.
                targets += "my-native-lib"
            }
        }

        buildConfigField(
            "String",
            "BUILT_IN_API_URL",
            "https://camera-api.hinnka.me/v1".toBuildConfigString()
        )
        buildConfigField(
            "String",
            "FLAVOR",
            "\"default\""
        )
    }

    secrets {
        propertiesFileName = ".env"
        defaultPropertiesFileName = ".env.example"
    }

    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        create("release") {
            val storeFileProp = project.findProperty("RELEASE_STORE_FILE") as? String
            if (storeFileProp != null) {
                storeFile = file(storeFileProp)
                storePassword = project.findProperty("RELEASE_STORE_PASSWORD") as? String
                keyAlias = project.findProperty("RELEASE_KEY_ALIAS") as? String
                keyPassword = project.findProperty("RELEASE_KEY_PASSWORD") as? String
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            // Run the same R8 code shrinking and resource shrinking in CI's
            // debug APK so the artifact published by GitHub Actions is minified.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
    }

    lint {
        // Keep fatal lint analysis off the Release packaging path.
        checkReleaseBuilds = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources {
        noCompress += "tflite"
    }



    sourceSets {
        getByName("main") {
            java {
                srcDir("src/default/java")
            }
        }
    }
    
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
}

// Package the generated MediaPipe model as a normal Android asset.
android.sourceSets.getByName("main").assets.srcDir(eyeFocusAssetDirectory)
android.sourceSets.getByName("main").assets.srcDir(timeAwareAwbAssetDirectory)
android.sourceSets.getByName("main").assets.srcDir(cinematicAssetDirectory)

tasks.configureEach {
    if (name.startsWith("merge") && name.endsWith("Assets")) {
        dependsOn(downloadEyeFocusModel, exportTimeAwareAwbModel, downloadCinematicModels)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.appcompat)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(project(":Prismal"))
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.recyclerview)
    
    // ViewModel Compose
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    
    // Material Icons Core
    implementation(libs.androidx.material.icons.core)
    
    // Coil for image loading
    implementation(libs.coil.compose)

    // Telephoto for large image viewing with zoom support
    implementation("me.saket.telephoto:zoomable-image-coil:0.18.0")
    
    // Navigation Compose
    implementation(libs.androidx.navigation.compose)
    
    // ExifInterface for writing EXIF metadata
    implementation(libs.androidx.exifinterface)

    // HEIC export through the platform image encoder
    implementation(libs.androidx.heifwriter)
    
    // DataStore for user preferences
    implementation("androidx.datastore:datastore-preferences:1.0.0")
    implementation(libs.androidx.animation.core)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.okhttp)
    implementation(libs.gson)

    // MediaPipe Face Detector for human eye autofocus
    implementation("com.google.mediapipe:tasks-vision:1.0.0")

    // Same bundled ML Kit Object Detection backend as OppoCam AI Subject Tracking.
    implementation("com.google.mlkit:object-detection:17.0.2")


    // Bugly crash reporting
    implementation(libs.bugly.crashreport)

    // Reorderable for drag-and-drop list reordering
    implementation("sh.calvin.reorderable:reorderable:2.4.3")

    // Media3 for video playback and export
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui)
    implementation(libs.media3.effect)
    implementation(libs.media3.transformer)

    testImplementation(libs.junit)
    // Use a real org.json implementation in local JVM tests instead of Android SDK stubs.
    testImplementation("org.json:json:20240303")
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)

    // TensorFlow Lite for Depth Estimator
    implementation("org.tensorflow:tensorflow-lite:2.17.0")
    implementation("org.tensorflow:tensorflow-lite-gpu:2.17.0")
    implementation("org.tensorflow:tensorflow-lite-gpu-api:2.17.0")
    implementation("org.tensorflow:tensorflow-lite-support:0.5.0")
}
