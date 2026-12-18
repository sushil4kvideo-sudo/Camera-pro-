import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream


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


/**
 * Cinematic AI models are generated into the APK assets during the build. The installed
 * application never downloads models: both files are SHA-256 pinned and packaged uncompressed.
 */
val cinematicAiAssetDirectory = layout.buildDirectory.dir("generated/cinematicAiAssets")
val depthAnythingV2AssetFile = cinematicAiAssetDirectory.map {
    it.file("depth_anything_v2/depth_anything_v2.tflite")
}
val u2NetpAssetFile = cinematicAiAssetDirectory.map { it.file("u2netp/u2netp.tflite") }
val hairSegmenterAssetFile = cinematicAiAssetDirectory.map { it.file("cinematic_ai/hair_segmenter.tflite") }
val depthAnythingV2Sha256 =
    "69302c7b94a2ebe6f31d5caa78cb72d7e15f5ba72804d0423e699787368a255f"
val depthAnythingV2SizeBytes = 98_920_480L
val u2NetpSha256 =
    "558136589a47e97f53944ac3f65ba56f4efb5f6bae8e92b573e7c463d20fdb58"
val u2NetpSizeBytes = 4_575_464L
val hairSegmenterSha256 = "2628cf3ce5f695f604cbea2841e00befcaa3624bf80caf3664bef2656d59bf84"
val hairSegmenterSizeBytes = 781_618L

val downloadCinematicAiModels by tasks.registering {
    outputs.files(depthAnythingV2AssetFile, u2NetpAssetFile, hairSegmenterAssetFile)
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
            return digest.digest().joinToString("") {
                (it.toInt() and 0xff).toString(16).padStart(2, '0')
            }
        }

        fun download(url: String, target: File) {
            target.parentFile.mkdirs()
            val temporary = File(target.parentFile, "${target.name}.download")
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = true
                connection.connectTimeout = 30_000
                connection.readTimeout = 300_000
                connection.setRequestProperty("User-Agent", "CameraPro-Android-build")
                connection.inputStream.use { input ->
                    temporary.outputStream().use { output -> input.copyTo(output) }
                }
                if (!temporary.renameTo(target)) {
                    temporary.copyTo(target, overwrite = true)
                }
            } finally {
                connection.disconnect()
                temporary.delete()
            }
        }

        val depthFile = depthAnythingV2AssetFile.get().asFile
        if (!depthFile.isFile || depthFile.length() != depthAnythingV2SizeBytes ||
            sha256(depthFile) != depthAnythingV2Sha256
        ) {
            val archive = File(depthFile.parentFile.parentFile, "depth_anything_v2-tflite-float.zip")
            val extracted = File(depthFile.parentFile, "${depthFile.name}.part")
            download(
                "https://qaihub-public-assets.s3.us-west-2.amazonaws.com/qai-hub-models/models/depth_anything_v2/releases/v0.59.0/depth_anything_v2-tflite-float.zip",
                archive,
            )
            depthFile.parentFile.mkdirs()
            var found = false
            ZipInputStream(archive.inputStream().buffered()).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && entry.name.substringAfterLast('/') == depthFile.name) {
                        extracted.outputStream().use { output -> zip.copyTo(output) }
                        found = true
                        zip.closeEntry()
                        break
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
            archive.delete()
            if (!found || extracted.length() != depthAnythingV2SizeBytes ||
                sha256(extracted) != depthAnythingV2Sha256
            ) {
                extracted.delete()
                throw GradleException("Depth Anything V2 Small asset failed size/SHA-256 verification")
            }
            depthFile.parentFile.mkdirs()
            if (!extracted.renameTo(depthFile)) extracted.copyTo(depthFile, overwrite = true)
            extracted.delete()
        }

        val segmentationFile = u2NetpAssetFile.get().asFile
        if (!segmentationFile.isFile || segmentationFile.length() != u2NetpSizeBytes ||
            sha256(segmentationFile) != u2NetpSha256
        ) {
            download(
                "https://huggingface.co/wasi-master/u2netp-tflite/resolve/main/u2netp.tflite",
                segmentationFile,
            )
            if (segmentationFile.length() != u2NetpSizeBytes ||
                sha256(segmentationFile) != u2NetpSha256
            ) {
                segmentationFile.delete()
                throw GradleException("U2-NetP segmentation asset failed size/SHA-256 verification")
            }
        }

        val hairFile = hairSegmenterAssetFile.get().asFile
        if (!hairFile.isFile || hairFile.length() != hairSegmenterSizeBytes ||
            sha256(hairFile) != hairSegmenterSha256
        ) {
            download(
                "https://huggingface.co/litert-community/MediaPipe-ImageSegmenter-Hair/resolve/main/hair_segmenter.tflite",
                hairFile,
            )
            if (hairFile.length() != hairSegmenterSizeBytes ||
                sha256(hairFile) != hairSegmenterSha256
            ) {
                hairFile.delete()
                throw GradleException("MediaPipe Hair Segmenter asset failed size/SHA-256 verification")
            }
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
android.sourceSets.getByName("main").assets.srcDir(cinematicAiAssetDirectory)

tasks.configureEach {
    if (name.startsWith("merge") && name.endsWith("Assets")) {
        dependsOn(downloadEyeFocusModel, exportTimeAwareAwbModel, downloadCinematicAiModels)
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
