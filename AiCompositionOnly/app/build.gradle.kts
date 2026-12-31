import java.util.Properties

plugins {
    id("com.android.application")
}

val keystorePropsFile = rootProject.file("keystore.properties")
val hasReleaseKeystore = keystorePropsFile.exists()
val releaseKeystoreProps = Properties().apply {
    if (hasReleaseKeystore) keystorePropsFile.inputStream().use { load(it) }
}

android {
    namespace = "local.jiege.aicomposition"
    compileSdk = 35

    defaultConfig {
        applicationId = "local.jiege.aicomposition"
        minSdk = 28
        targetSdk = 35
        versionCode = 85
        versionName = "1.16.20"
    }

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = rootProject.file(releaseKeystoreProps.getProperty("storeFile"))
                storePassword = releaseKeystoreProps.getProperty("storePassword")
                keyAlias = releaseKeystoreProps.getProperty("keyAlias")
                keyPassword = releaseKeystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // 未提供 keystore.properties 时保持 debug 签名兼容旧测试安装；提供后自动使用发布签名。
            signingConfig = if (hasReleaseKeystore) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE",
                "META-INF/LICENSE.txt",
                "META-INF/NOTICE",
                "META-INF/NOTICE.txt"
            )
        }
    }
}

val buildAiBridge = tasks.register<Exec>("buildAiBridge") {
    val pythonCmd = System.getenv("OMNICAM_PYTHON")
        ?: if (System.getProperty("os.name").lowercase().contains("win")) "python" else "python3"
    workingDir = rootProject.projectDir
    commandLine(pythonCmd, "tools/aibridge/build.py")
    outputs.file(layout.projectDirectory.file("src/main/assets/aiunit_bridge.dex"))
}

tasks.named("preBuild") {
    dependsOn(buildAiBridge)
}

dependencies {
    compileOnly("de.robv.android.xposed:api:82")
    implementation("com.android.tools.smali:smali-dexlib2:3.0.9")
}
