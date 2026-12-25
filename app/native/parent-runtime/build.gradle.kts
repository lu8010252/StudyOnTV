import java.util.Properties

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

val localProps = Properties().also { props ->
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { props.load(it) }
}
val runtimeProps = Properties().also { props ->
    val f = rootProject.file("parent-runtime-version.properties")
    if (f.exists()) f.inputStream().use { props.load(it) }
}
val runtimeVersion = runtimeProps.getProperty("parentRuntimeVersion", "1.0.0").trim()
val runtimeCode = runtimeProps.getProperty("parentRuntimeCode", "1").trim().toInt()
val hostApiVersion = runtimeProps.getProperty("parentHostApi", "1").trim().toInt()
val localOnly = (project.findProperty("localOnly")?.toString()?.toBoolean() == true) ||
    (System.getenv("LOCAL_ONLY")?.equals("true", ignoreCase = true) == true)
// 默认远程中继地址仅在打包时由 local.properties 或环境变量 RELAY_URL 注入，不入库；
// EU 仅本地隐私版强制置空。
val defaultRelayUrl = if (localOnly) {
    ""
} else {
    (localProps.getProperty("RELAY_URL") ?: System.getenv("RELAY_URL") ?: "").trim()
}
val escapedRelayUrl = defaultRelayUrl.replace("\\", "\\\\").replace("\"", "\\\"")

android {
    namespace = "com.studyontv.parent.runtime"
    compileSdk = 36

    defaultConfig {
        minSdk = 21
        buildConfigField("String", "PARENT_RUNTIME_VERSION", "\"$runtimeVersion\"")
        buildConfigField("int", "PARENT_RUNTIME_CODE", "$runtimeCode")
        buildConfigField("int", "PARENT_HOST_API_VERSION", "$hostApiVersion")
        buildConfigField("String", "DEFAULT_RELAY_URL", "\"$escapedRelayUrl\"")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    kotlinOptions {
        jvmTarget = "1.8"
    }

    buildFeatures {
        buildConfig = true
    }
}

dependencies {
    compileOnly(project(":parent-host-api"))
}
