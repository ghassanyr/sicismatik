import groovy.json.JsonSlurper
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.google.services)
}

val keystore = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use(::load)
}

/**
 * The "web" client ID that Google sign-ins are for, the same as in /etc/sicmatik/env on the server. Not a secret.
 * It is in google-services.json once Google is switched on in the Firebase console, under Authentication.
 */
fun googleClientId(): String {
    // Read this way, Gradle notices when the file changes. With plain file access it goes on with what it had.
    val text = providers.fileContents(layout.projectDirectory.file("google-services.json")).asText.orNull ?: return ""
    val clients = (JsonSlurper().parseText(text) as Map<*, *>)["client"] as List<*>
    return clients.asSequence().flatMap { (it as Map<*, *>)["oauth_client"] as? List<*> ?: emptyList<Any>() }
        .map { it as Map<*, *> }.firstOrNull { it["client_type"] == 3 }?.get("client_id") as String? ?: ""
}

android {
    namespace = "com.sicmatik.app"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.sicismatik.app" // as registered in Firebase
        minSdk = 28
        targetSdk = 36
        versionCode = 11
        versionName = "1.3.0"
        val domain = "sicismatik.route07.com"
        buildConfigField("String", "SERVER", "\"https://$domain\"")
        buildConfigField("String", "GOOGLE_CLIENT_ID", "\"${googleClientId()}\"")
        manifestPlaceholders["domain"] = domain
    }

    androidResources {
        localeFilters += listOf("en", "tr")
    }

    signingConfigs {
        if (!keystore.isEmpty) create("release") {
            storeFile = file(keystore.getProperty("file"))
            storePassword = keystore.getProperty("password")
            keyAlias = keystore.getProperty("alias")
            keyPassword = keystore.getProperty("password")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources.excludes += listOf("META-INF/*.version", "META-INF/**/LICENSE*", "kotlin/**", "DebugProbesKt.bin")
    }

    // Lint next to the shrinker needs more memory than this machine has to spare. Run ./build.sh lint on its own.
    lint.checkReleaseBuilds = false

    testOptions.unitTests {
        isIncludeAndroidResources = true
        all {
            it.maxHeapSize = "512m"
            it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
            listOf("PB_BIN", "SHOTS").forEach { name -> System.getenv(name)?.let { v -> it.environment(name, v) } }
        }
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.compose)
    implementation(libs.splashscreen)
    implementation(libs.coroutines.android)
    implementation(libs.okhttp)
    implementation(libs.okhttp.sse)
    implementation(libs.work)
    implementation(libs.profileinstaller)
    implementation(libs.glance.appwidget)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)
    implementation(libs.credentials)
    implementation(libs.credentials.play)
    implementation(libs.googleid)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    debugImplementation(libs.compose.ui.test.manifest)
}

// Lets ./test.sh run the tests without Gradle in memory at the same time.
afterEvaluate {
    val classpath: FileCollection = files(tasks.named<Test>("testDebugUnitTest").get().classpath)
    tasks.register("testClasspath") {
        val out = layout.buildDirectory.file("test.classpath")
        inputs.files(classpath)
        outputs.file(out)
        doLast { out.get().asFile.writeText(classpath.asPath) }
    }
}
