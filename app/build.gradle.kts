import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val defaultsFile = rootProject.file("config/defaults.properties")
val defaults = Properties().apply {
    if (defaultsFile.isFile) {
        defaultsFile.inputStream().use { input -> load(input) }
    }
}

fun prop(name: String, default: String): String =
    project.findProperty(name)?.toString()?.trim()?.takeIf { value -> value.isNotEmpty() }
        ?: defaults.getProperty(name)?.trim()?.takeIf { value -> value.isNotEmpty() }
        ?: default

fun booleanProp(name: String, default: Boolean): String {
    val raw = project.findProperty(name)?.toString()?.trim()?.lowercase()
    return when (raw) {
        null, "" -> default.toString()
        "true", "1", "yes", "y", "on" -> "true"
        "false", "0", "no", "n", "off" -> "false"
        else -> error("Invalid boolean value for $name: '$raw'. Use true/false, yes/no, on/off, or 1/0.")
    }
}

fun javaStringLiteral(value: String): String = buildString {
    append('"')
    value.forEach { ch ->
        when (ch) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            '\b' -> append("\\b")
            '\u000C' -> append("\\f")
            else -> append(ch)
        }
    }
    append('"')
}

val applicationIdValue = prop("PACKAGE_NAME", "com.example.websitetopk").also {
    require(Regex("[a-zA-Z_][a-zA-Z0-9_]*(\\.[a-zA-Z_][a-zA-Z0-9_]*)+").matches(it)) {
        "Invalid PACKAGE_NAME '$it'. Use a Java-style application id such as com.example.myapp."
    }
}

val minSdkValue = prop("MIN_SDK", "24").toIntOrNull()
    ?: error("MIN_SDK must be an integer")
val targetSdkValue = prop("TARGET_SDK", "35").toIntOrNull()
    ?: error("TARGET_SDK must be an integer")
val versionCodeValue = prop("VERSION_CODE", "1").toIntOrNull()
    ?: error("VERSION_CODE must be an integer")
require(minSdkValue >= 21) { "MIN_SDK must be at least 21" }
require(targetSdkValue >= minSdkValue) { "TARGET_SDK must be >= MIN_SDK" }
require(versionCodeValue > 0) { "VERSION_CODE must be > 0" }

val orientationValue = prop("ORIENTATION", "unspecified").lowercase()
val validOrientations = setOf(
    "unspecified", "behind", "landscape", "portrait", "reverse_landscape",
    "reverse_portrait", "sensor_landscape", "sensor_portrait", "user_landscape",
    "user_portrait", "full_sensor", "locked", "nosensor", "user"
)
require(orientationValue in validOrientations) {
    "Invalid ORIENTATION '$orientationValue'. Allowed values: ${validOrientations.joinToString()}."
}

// Files placed in `custom/` are optional and are intended for manual customization.
// They are generated into Android's build directories so the source tree stays clean.
val customDir = rootProject.file("custom")
val customScriptsDir = customDir.resolve("scripts")
val generatedCustomResDir = layout.buildDirectory.dir("generated/web2apk/res")
val generatedCustomAssetsDir = layout.buildDirectory.dir("generated/web2apk/assets")

// Optional comma-separated JS file list. Paths are relative to `custom/`.
// Example: CUSTOM_JS_FILES=app.js,foo/bar.js,lib/generated.js
// If empty, every *.js under custom/scripts/ is included for backward compatibility.
val customJsFilesValue = prop("CUSTOM_JS_FILES", "")

val syncWeb2ApkCustomResources = tasks.register("syncWeb2ApkCustomResources") {
    outputs.dirs(generatedCustomResDir, generatedCustomAssetsDir)

    doLast {
        val generatedRes = generatedCustomResDir.get().asFile
        val generatedAssets = generatedCustomAssetsDir.get().asFile

        project.delete(generatedRes, generatedAssets)
        generatedRes.mkdirs()
        generatedAssets.mkdirs()

        // Optional launcher icon:
        // custom/icon.png (or .jpg/.jpeg/.webp) -> @drawable/web2apk_icon
        val icon = listOf("icon.png", "icon.webp", "icon.jpg", "icon.jpeg")
            .map(customDir::resolve)
            .firstOrNull { it.isFile }

        val drawableDir = generatedRes.resolve("drawable").apply { mkdirs() }
        if (icon != null) {
            project.copy {
                from(icon)
                into(drawableDir)
                rename { "web2apk_icon.${icon.extension.lowercase()}" }
            }
        } else {
            drawableDir.resolve("web2apk_icon.xml").writeText("""
                <?xml version="1.0" encoding="utf-8"?>
                <vector xmlns:android="http://schemas.android.com/apk/res/android"
                    android:width="108dp"
                    android:height="108dp"
                    android:viewportWidth="108"
                    android:viewportHeight="108">
                    <path
                        android:fillColor="#FFFFFF"
                        android:pathData="M0,0h108v108h-108z" />
                    <path
                        android:fillColor="#3F51B5"
                        android:pathData="M24,20h60c2.2,0 4,1.8 4,4v60c0,2.2 -1.8,4 -4,4h-60c-2.2,0 -4,-1.8 -4,-4v-60c0,-2.2 1.8,-4 4,-4z" />
                    <path
                        android:fillColor="#FFFFFF"
                        android:pathData="M34,36h40v6h-40zM34,51h40v6h-40zM34,66h26v6h-26z" />
                </vector>
            """.trimIndent())
        }

        // Custom WebView JavaScript files.
        // CUSTOM_JS_FILES may explicitly name one or more JS files relative to
        // custom/, e.g. CUSTOM_JS_FILES=01.js,generated/app.js.
        // If CUSTOM_JS_FILES is empty, every *.js under custom/scripts/ is used.
        val requestedJsFiles = customJsFilesValue
            .split(',', '\n', '\r')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val scripts = if (requestedJsFiles.isNotEmpty()) {
            requestedJsFiles.map { relativePath ->
                val normalized = relativePath.replace('\\', '/').removePrefix("./")
                require(!normalized.split('/').any { it == ".." }) {
                    "CUSTOM_JS_FILES contains a path outside custom/: '$relativePath'"
                }
                val file = customDir.resolve(normalized).canonicalFile
                require(file.toPath().startsWith(customDir.canonicalFile.toPath())) {
                    "CUSTOM_JS_FILES contains a path outside custom/: '$relativePath'"
                }
                require(file.isFile) {
                    "CUSTOM_JS_FILES file not found: custom/$normalized"
                }
                require(file.extension.equals("js", ignoreCase = true)) {
                    "CUSTOM_JS_FILES entry must be a .js file: '$relativePath'"
                }
                file
            }
        } else if (customScriptsDir.isDirectory) {
            customScriptsDir.walkTopDown()
                .filter { it.isFile && it.extension.equals("js", ignoreCase = true) }
                .sortedBy { it.relativeTo(customScriptsDir).path }
                .toList()
        } else {
            emptyList()
        }

        if (scripts.isNotEmpty()) {
            val manifest = generatedAssets.resolve("web2apk-custom-files.txt")
            val outputDir = generatedAssets.resolve("custom-js").apply { mkdirs() }

            scripts.forEachIndexed { index, file ->
                val outputName = "${index.toString().padStart(3, '0')}-${file.name}"
                project.copy {
                    from(file)
                    into(outputDir)
                    rename { outputName }
                }
                manifest.appendText("$outputName\\n")
            }
        }
    }
}

android.sourceSets.getByName("main").res.srcDir(generatedCustomResDir)
android.sourceSets.getByName("main").assets.srcDir(generatedCustomAssetsDir)

tasks.named("preBuild").configure {
    dependsOn(syncWeb2ApkCustomResources)
}

android {
    namespace = "com.example.websitetopk"
    compileSdk = 35

    defaultConfig {
        applicationId = applicationIdValue
        minSdk = minSdkValue
        targetSdk = targetSdkValue
        versionCode = versionCodeValue
        versionName = prop("VERSION_NAME", "1.0.0")

        manifestPlaceholders["orientation"] = orientationValue

        buildConfigField("String", "WEB_URL", javaStringLiteral(prop("WEB_URL", "https://example.com")))
        val appNameValue = prop("APP_NAME", "Website To APK")
        buildConfigField("String", "APP_NAME", javaStringLiteral(appNameValue))
        manifestPlaceholders["appName"] = appNameValue
        buildConfigField("boolean", "ENABLE_JAVASCRIPT", booleanProp("ENABLE_JAVASCRIPT", true))
        buildConfigField("boolean", "ENABLE_DOM_STORAGE", booleanProp("ENABLE_DOM_STORAGE", true))
        buildConfigField("boolean", "ENABLE_PULL_TO_REFRESH", booleanProp("ENABLE_PULL_TO_REFRESH", true))
        buildConfigField("boolean", "ALLOW_EXTERNAL_LINKS", booleanProp("ALLOW_EXTERNAL_LINKS", true))
        buildConfigField("boolean", "ENABLE_DOWNLOADS", booleanProp("ENABLE_DOWNLOADS", true))
        buildConfigField("boolean", "ENABLE_FILE_UPLOAD", booleanProp("ENABLE_FILE_UPLOAD", true))
        buildConfigField("boolean", "ENABLE_FULLSCREEN_VIDEO", booleanProp("ENABLE_FULLSCREEN_VIDEO", true))
        buildConfigField("boolean", "ENABLE_FULLSCREEN", booleanProp("ENABLE_FULLSCREEN", true))
        buildConfigField("boolean", "ENABLE_CUSTOM_SCRIPTS", booleanProp("ENABLE_CUSTOM_SCRIPTS", true))
        buildConfigField("String", "CUSTOM_JS_FILES", javaStringLiteral(customJsFilesValue))
        buildConfigField("boolean", "ENABLE_LOGGING", booleanProp("ENABLE_LOGGING", true))
        buildConfigField("boolean", "PERMISSION_CAMERA", booleanProp("PERMISSION_CAMERA", false))
        buildConfigField("boolean", "PERMISSION_MICROPHONE", booleanProp("PERMISSION_MICROPHONE", false))
        buildConfigField("boolean", "PERMISSION_LOCATION", booleanProp("PERMISSION_LOCATION", false))
        buildConfigField("boolean", "PERMISSION_NOTIFICATIONS", booleanProp("PERMISSION_NOTIFICATIONS", false))
        buildConfigField("boolean", "PERMISSION_STORAGE", booleanProp("PERMISSION_STORAGE", false))
        buildConfigField("boolean", "PERMISSION_CONTACTS", booleanProp("PERMISSION_CONTACTS", false))
        buildConfigField("boolean", "PERMISSION_PHONE", booleanProp("PERMISSION_PHONE", false))
        buildConfigField("boolean", "PERMISSION_CALENDAR", booleanProp("PERMISSION_CALENDAR", false))
        buildConfigField("boolean", "PERMISSION_BLUETOOTH", booleanProp("PERMISSION_BLUETOOTH", false))
        buildConfigField("boolean", "PERMISSION_VIBRATE", booleanProp("PERMISSION_VIBRATE", true))
        buildConfigField("boolean", "PERMISSION_NFC", booleanProp("PERMISSION_NFC", false))
    }

    buildFeatures {
        buildConfig = true
    }

    // Only CI's trusted release step supplies the private signing material.
    // A missing key never falls back to the debug certificate.
    val releaseStorePath = System.getenv("BOLT_SIGNING_STORE_FILE")
    val releaseStorePassword = System.getenv("BOLT_SIGNING_STORE_PASSWORD")
    if (!releaseStorePath.isNullOrBlank()) {
        require(!releaseStorePassword.isNullOrBlank()) { "Release signing password is missing" }
        signingConfigs.create("boltRelease") {
            storeFile = file(releaseStorePath)
            storeType = "PKCS12"
            storePassword = releaseStorePassword
            keyAlias = "bolt-release"
            keyPassword = releaseStorePassword
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("boltRelease")
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    packaging {
        resources {
            excludes += setOf("META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.10.0")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-extractor:1.5.1")
    testImplementation("junit:junit:4.13.2")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
    implementation("io.socket:socket.io-client:2.1.1") {
        exclude(group = "org.json", module = "json")
    }
}
