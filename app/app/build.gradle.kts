import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.google.services)
}

val keystore = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use(::load)
}

// groupKey=... : the shared key the app signs in with. See /etc/sicmatik/group-key on the server.
val secrets = Properties().apply {
    rootProject.file("secrets.properties").takeIf { it.exists() }?.inputStream()?.use(::load)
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
        versionCode = 2
        versionName = "0.2"
        buildConfigField("String", "SERVER", "\"https://77.42.73.172:8443\"")
        buildConfigField("String", "GROUP_KEY", "\"${secrets.getProperty("groupKey", "")}\"")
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
