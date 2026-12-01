import java.io.File
import java.io.ByteArrayOutputStream
import java.net.URL
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val signingStoreFile = providers.environmentVariable("HYPERCAT_KEYSTORE_PATH").orNull
    ?: error("Missing HYPERCAT_KEYSTORE_PATH. Configure the stable HyperCat AI signing secrets.")
val signingStorePassword = providers.environmentVariable("HYPERCAT_KEYSTORE_PASSWORD").orNull
    ?: error("Missing HYPERCAT_KEYSTORE_PASSWORD.")
val signingKeyAlias = providers.environmentVariable("HYPERCAT_KEY_ALIAS").orNull
    ?: error("Missing HYPERCAT_KEY_ALIAS.")
val signingKeyPassword = providers.environmentVariable("HYPERCAT_KEY_PASSWORD").orNull
    ?: error("Missing HYPERCAT_KEY_PASSWORD.")


val mihomoVersion = "0.3.1"
val mihomoSha256 = "cd3dfb461d2ae46666260b38048b77a272aa58cae33db22a374b57308bab69ef"
val mihomoRawAar = layout.buildDirectory.file("libs/libmihomo-android-v$mihomoVersion.raw.aar")
val mihomoAar = layout.buildDirectory.file("libs/libmihomo-android-v$mihomoVersion.aar")
val downloadMihomo by tasks.registering {
    inputs.property("mihomoVersion", mihomoVersion)
    inputs.property("mihomoSha256", mihomoSha256)
    outputs.file(mihomoRawAar)
    doLast {
        val target = mihomoRawAar.get().asFile
        if (!target.isFile || MessageDigest.getInstance("SHA-256").digest(target.readBytes())
                .joinToString("") { "%02x".format(it) } != mihomoSha256) {
            target.delete()
            target.parentFile.mkdirs()
            val url = URL("https://github.com/oviron/libmihomo-android/releases/download/v$mihomoVersion/libmihomo-android-v$mihomoVersion.aar")
            url.openConnection().apply {
                connectTimeout = 30_000
                readTimeout = 180_000
            }.getInputStream().use { input ->
                target.outputStream().buffered().use { output -> input.copyTo(output) }
            }
        }
        val actual = MessageDigest.getInstance("SHA-256").digest(target.readBytes())
            .joinToString("") { "%02x".format(it) }
        check(actual == mihomoSha256) {
            "libmihomo-android AAR SHA-256 mismatch: expected $mihomoSha256, got $actual"
        }
    }
}


/*
 * Kotlin 2.0 cannot read Kotlin 2.2 module metadata shipped in this AAR.
 * The app calls the library exclusively through MihomoNativeBridge.java.
 * Remove only compiler module-index files; keep JVM classes and native
 * binaries unchanged.
 */
val prepareMihomoAar by tasks.registering {
    inputs.file(mihomoRawAar)
    outputs.file(mihomoAar)
    dependsOn(downloadMihomo)
    doLast {
        fun stripModuleMetadata(bytes: ByteArray): ByteArray {
            val buffer = ByteArrayOutputStream()
            ZipInputStream(bytes.inputStream()).use { input ->
                ZipOutputStream(buffer).use { output ->
                    while (true) {
                        val entry = input.nextEntry ?: break
                        if (entry.name.endsWith(".kotlin_module")) continue
                        output.putNextEntry(ZipEntry(entry.name))
                        input.copyTo(output)
                        output.closeEntry()
                    }
                }
            }
            return buffer.toByteArray()
        }
        val source = mihomoRawAar.get().asFile
        val target = mihomoAar.get().asFile
        target.parentFile.mkdirs()
        ZipFile(source).use { aar ->
            ZipOutputStream(target.outputStream().buffered()).use { output ->
                val entries = aar.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.name.endsWith(".kotlin_module")) continue
                    val bytes = aar.getInputStream(entry).use { it.readBytes() }
                    val content = if (entry.name == "classes.jar") stripModuleMetadata(bytes) else bytes
                    output.putNextEntry(ZipEntry(entry.name))
                    output.write(content)
                    output.closeEntry()
                }
            }
        }
        check(target.length() > 0L) { "Prepared mihomo AAR is empty" }
    }
}

val verifyMihomoNativePayload by tasks.registering {
    dependsOn(prepareMihomoAar)
    inputs.file(mihomoAar)
    doLast {
        val requiredAbis = listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        ZipFile(mihomoAar.get().asFile).use { aar ->
            for (abi in requiredAbis) {
                for (library in listOf("libclash.so", "libmihomo-jni.so")) {
                    check(aar.getEntry("jni/$abi/$library") != null) {
                        "libmihomo-android AAR is missing jni/$abi/$library"
                    }
                }
            }
        }
    }
}

val builtInAvatarAssets = layout.buildDirectory.dir("generated/builtinAvatarAssets")
val downloadBuiltInAvatar by tasks.registering {
    val sampleCommit = "b1de66b0b1f1cb881d95fb6158622aeb6a2827bd"
    inputs.property("live2dSampleCommit", sampleCommit)
    outputs.dir(builtInAvatarAssets)
    doLast {
        val outputRoot = builtInAvatarAssets.get().asFile
        val sampleCommit = "b1de66b0b1f1cb881d95fb6158622aeb6a2827bd"
        val models = listOf("Hiyori", "Mao")
        val retained = models.map { it.lowercase() }.toSet()
        outputRoot.resolve("avatar").listFiles()?.filter { it.name !in retained }?.forEach { it.deleteRecursively() }
        val missing = models.filter { name ->
            val folder = outputRoot.resolve("avatar/${name.lowercase()}")
            !folder.resolve("$name.model3.json").isFile || !folder.resolve("$name.moc3").isFile
        }
        if (missing.isNotEmpty()) {
            val archive = temporaryDir.resolve("cubism-web-samples.zip")
            val archiveUrl = URL("https://codeload.github.com/Live2D/CubismWebSamples/zip/$sampleCommit")
            archiveUrl.openConnection().apply {
                connectTimeout = 30_000
                readTimeout = 120_000
            }.getInputStream().use { input ->
                archive.outputStream().buffered().use { output -> input.copyTo(output) }
            }
            ZipFile(archive).use { zip ->
                for (name in missing) {
                    val avatarDir = outputRoot.resolve("avatar/${name.lowercase()}")
                    val prefix = "CubismWebSamples-$sampleCommit/Samples/Resources/$name/"
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        if (!entry.name.startsWith(prefix)) continue
                        val relative = entry.name.removePrefix(prefix)
                        if (relative.isBlank()) continue
                        val target = avatarDir.resolve(relative)
                        require(target.canonicalPath.startsWith(avatarDir.canonicalPath + File.separator)) {
                            "Unsafe path in official Live2D sample archive: ${entry.name}"
                        }
                        if (entry.isDirectory) {
                            target.mkdirs()
                        } else {
                            target.parentFile?.mkdirs()
                            zip.getInputStream(entry).use { input ->
                                target.outputStream().buffered().use { output -> input.copyTo(output) }
                            }
                        }
                    }
                }
            }
        }
        for (name in models) {
            val avatarDir = outputRoot.resolve("avatar/${name.lowercase()}")
            check(avatarDir.resolve("$name.model3.json").isFile && avatarDir.resolve("$name.moc3").isFile) {
                "Official Live2D $name model download is incomplete"
            }
        }
    }
}

android {
    namespace = "com.hypercat.ai"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.hypercat.ai"
        minSdk = 26
        targetSdk = 35
        versionCode = 190
        versionName = "0.9.171"
    }
    signingConfigs {
        create("stable") {
            storeFile = file(signingStoreFile)
            storePassword = signingStorePassword
            keyAlias = signingKeyAlias
            keyPassword = signingKeyPassword
        }
    }
    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("stable")
        }
        getByName("release") {
            signingConfig = signingConfigs.getByName("stable")
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    sourceSets.getByName("main").assets.srcDir("../rearscreen")
    sourceSets.getByName("main").assets.srcDir(builtInAvatarAssets)
    buildFeatures { compose = true; aidl = true }
    // libmihomo-android loads libclash.so by absolute path from nativeLibraryDir.
    // Extract JNI libraries on install so Clash.load(nativeLibraryDir) can find them.
    packaging { jniLibs { useLegacyPackaging = true } }
}
tasks.named("preBuild").configure { dependsOn(downloadBuiltInAvatar, verifyMihomoNativePayload) }

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.core:core-splashscreen:1.2.0")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation(files(mihomoAar).builtBy(prepareMihomoAar))
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    implementation("com.google.mlkit:text-recognition-chinese:16.0.1")
    implementation("com.google.mediapipe:tasks-text:1.1.1")
    implementation("androidx.camera:camera-camera2:1.4.1")
    implementation("androidx.camera:camera-lifecycle:1.4.1")
    implementation("androidx.camera:camera-view:1.4.1")
    testImplementation("junit:junit:4.13.2")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
