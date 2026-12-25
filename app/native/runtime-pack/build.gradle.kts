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
    val f = rootProject.file("runtime-version.properties")
    if (f.exists()) f.inputStream().use { props.load(it) }
}
val runtimeVersion = runtimeProps.getProperty("runtimeVersion", "1.0.0").trim()
val runtimeCode = runtimeProps.getProperty("runtimeCode", "1").trim().toInt()
val hostApiVersion = runtimeProps.getProperty("hostApi", "1").trim().toInt()

android {
    namespace = "com.studyontv.runtimepack"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.studyontv.runtime"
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
    compileOnly(project(":host-api"))
    // 宿主 :app 已内置完整 kotlin-stdlib 且关闭代码混淆，热更包剥离重复 stdlib 省去约 800KB
    implementation(project(":runtime")) {
        exclude(group = "org.jetbrains.kotlin")
    }
}

val repoRoot = rootProject.projectDir.parentFile.parentFile
val generatedAssetsDir = layout.buildDirectory.dir("generated/runtime-assets")

val syncRuntimeAssets by tasks.registering(Sync::class) {
    from(File(repoRoot, "app/web")) { into("web") }
    from(File(repoRoot, "admin")) { into("admin") }
    from(File(repoRoot, "data/seed.json")) { rename { "questions.json" } }
    into(generatedAssetsDir)
    doLast {
        val outDir = generatedAssetsDir.get().asFile
        val digest = MessageDigest.getInstance("SHA-256")
        outDir.walkTopDown()
            .filter { it.isFile && it.name != "runtime-manifest.json" }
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
        File(outDir, "runtime-manifest.json").writeText(manifest, Charsets.UTF_8)
    }
}

android.sourceSets.getByName("main").assets.srcDir(generatedAssetsDir)
tasks.named("preBuild") { dependsOn(syncRuntimeAssets) }
