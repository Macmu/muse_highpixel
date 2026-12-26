plugins {
    id("com.android.application")
}

android {
    namespace = "local.jiege.aicomposition"
    compileSdk = 35

    defaultConfig {
        applicationId = "local.jiege.aicomposition"
        minSdk = 28
        targetSdk = 35
        versionCode = 55
        versionName = "1.13.15"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // 默认使用 debug 签名方便直接安装测试；如需正式发布请替换为你自己的 keystore
            signingConfig = signingConfigs.getByName("debug")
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
