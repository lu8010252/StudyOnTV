import java.security.MessageDigest
import java.util.Properties

plugins {
    id("com.android.application")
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

android {
    namespace = "com.studyontv.parentruntimepack"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.studyontv.parent.runtime"
        minSdk = 21
        targetSdk = 34
        versionCode = runtimeCode
        versionName = runtimeVersion
    }

    signingConfigs {
        create("release") {
            val ks = localProps.getProperty("KEYSTORE_PATH", "")
            if (ks.isNotEmpty()) {
                storeFile = file(ks)
                storePassword = localProps.getProperty("KEYSTORE_PASS")
                keyAlias = localProps.getProperty("KEY_ALIAS")
                keyPassword = localProps.getProperty("KEY_PASS")
                enableV1Signing = true
                enableV2Signing = true
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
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

    lint {
        abortOnError = false
    }
}

dependencies {
    compileOnly(project(":parent-host-api"))
    // 宿主 :parent 已内置完整 kotlin-stdlib 且关闭混淆，热更包剥离重复 stdlib 保持体积极简（约 50KB）
    implementation(project(":parent-runtime")) {
        exclude(group = "org.jetbrains.kotlin")
    }
}

val generatedAssetsDir = layout.buildDirectory.dir("generated/parent-runtime-assets")

val syncParentRuntimeAssets by tasks.registering {
    inputs.property("runtimeVersion", runtimeVersion)
    inputs.property("runtimeCode", runtimeCode)
    inputs.property("hostApiVersion", hostApiVersion)
    val optionalWeb = file("src/main/parent-web")
    if (optionalWeb.isDirectory) inputs.dir(optionalWeb)
    outputs.dir(generatedAssetsDir)
    doLast {
        val outDir = generatedAssetsDir.get().asFile
        if (outDir.exists()) outDir.deleteRecursively()
        outDir.mkdirs()
        if (optionalWeb.isDirectory) {
            optionalWeb.copyRecursively(File(outDir, "parent-web"), overwrite = true)
        }
        val digest = MessageDigest.getInstance("SHA-256")
        outDir.walkTopDown()
            .filter { it.isFile && it.name != "parent-runtime-manifest.json" }
            .sortedBy { it.relativeTo(outDir).invariantSeparatorsPath }
            .forEach { f ->
                digest.update(f.relativeTo(outDir).invariantSeparatorsPath.toByteArray(Charsets.UTF_8))
                digest.update(0)
                digest.update(f.readBytes())
                digest.update(0)
            }
        val assetsSha = digest.digest().joinToString("") { "%02x".format(it) }
        val manifest = """
            {
              "runtimeVersion": "$runtimeVersion",
              "runtimeCode": $runtimeCode,
              "minHostApi": $hostApiVersion,
              "maxHostApi": $hostApiVersion,
              "assetsSha256": "$assetsSha"
            }
        """.trimIndent() + "\n"
        File(outDir, "parent-runtime-manifest.json").writeText(manifest, Charsets.UTF_8)
    }
}

android.sourceSets.getByName("main").assets.srcDir(generatedAssetsDir)
tasks.named("preBuild") { dependsOn(syncParentRuntimeAssets) }
