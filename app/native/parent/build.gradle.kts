import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val localProps = Properties().also { props ->
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { props.load(it) }
}
val parentRuntimeProps = Properties().also { props ->
    val f = rootProject.file("parent-runtime-version.properties")
    if (f.exists()) f.inputStream().use { props.load(it) }
}
val parentRuntimeVersion = parentRuntimeProps.getProperty("parentRuntimeVersion", "1.0.0").trim()
val parentRuntimeCode = parentRuntimeProps.getProperty("parentRuntimeCode", "1").trim().toInt()
val parentHostApiVersion = parentRuntimeProps.getProperty("parentHostApi", "1").trim().toInt()

val parentVersionProps = Properties().also { props ->
    val f = rootProject.file("parent-version.properties")
    if (f.exists()) f.inputStream().use { props.load(it) }
}
val parentVersionName = parentVersionProps.getProperty("parentVersion", "0.7.2").trim()
val parentVersionCode = parentVersionProps.getProperty("parentVersionCode", "81").trim().toInt()

android {
    namespace = "com.studyontv.parent"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.studyontv.parent"
        minSdk = 21
        targetSdk = 34
        versionCode = parentVersionCode
        versionName = parentVersionName
        val localOnly = (project.findProperty("localOnly")?.toString()?.toBoolean() == true) ||
            (System.getenv("LOCAL_ONLY")?.equals("true", ignoreCase = true) == true)
        buildConfigField("boolean", "LOCAL_ONLY", localOnly.toString())
        val crashEndpoint = if (localOnly) "" else (localProps.getProperty("CRASH_ENDPOINT") ?: System.getenv("CRASH_ENDPOINT") ?: "")
        val crashToken = if (localOnly) "" else (localProps.getProperty("CRASH_TOKEN") ?: System.getenv("CRASH_TOKEN") ?: "")
        val debugReceiverUrl = if (localOnly) "" else (localProps.getProperty("DEBUG_RECEIVER_URL") ?: System.getenv("DEBUG_RECEIVER_URL") ?: "")
        buildConfigField("String", "CRASH_ENDPOINT", "\"$crashEndpoint\"")
        buildConfigField("String", "CRASH_TOKEN", "\"$crashToken\"")
        buildConfigField("String", "DEBUG_RECEIVER_URL", "\"$debugReceiverUrl\"")
        buildConfigField("String", "PARENT_RUNTIME_VERSION", "\"$parentRuntimeVersion\"")
        buildConfigField("int", "PARENT_RUNTIME_CODE", "$parentRuntimeCode")
        buildConfigField("int", "PARENT_HOST_API_VERSION", "$parentHostApiVersion")
    }

    signingConfigs {
        create("release") {
            val ks = localProps.getProperty("KEYSTORE_PATH", "")
            if (ks.isNotEmpty()) {
                storeFile = file(ks)
                storePassword = localProps.getProperty("KEYSTORE_PASS")
                keyAlias = localProps.getProperty("KEY_ALIAS")
                keyPassword = localProps.getProperty("KEY_PASS")
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = false
            val cfg = signingConfigs.getByName("release")
            if (cfg.storeFile != null) signingConfig = cfg
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    kotlinOptions {
        jvmTarget = "1.8"
    }

    lint {
        abortOnError = false
    }

    buildFeatures {
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(project(":parent-host-api"))
    implementation(project(":parent-runtime"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
