plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.vtastudio.iosinstaller"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.vtastudio.iosinstaller"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "0.1"
    }

    // Khoá ký riêng của app này (không dùng chung khoá với app khác vì repo công khai).
    // Vì sao để trong repo: GitHub Actions cần nó để mọi bản build cùng chữ ký → bản sau cài đè được.
    signingConfigs {
        create("vta") {
            storeFile = rootProject.file("keystore/ios-installer.jks")
            storePassword = "vtaiosinstaller"
            keyAlias = "iosinstaller"
            keyPassword = "vtaiosinstaller"
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("vta")
        }
        debug { signingConfig = signingConfigs.getByName("vta") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    packaging {
        // Vì sao: jsch và dd-plist cùng mang file META-INF trùng tên → báo lỗi khi đóng gói.
        resources { excludes += setOf("META-INF/*.md", "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/versions/**") }
    }
    testOptions { unitTests.all { it.testLogging { events("passed", "failed", "skipped"); showStandardStreams = true } } }
}

dependencies {
    implementation("com.github.mwiede:jsch:0.2.20")
    implementation("com.googlecode.plist:dd-plist:1.28")
    implementation("androidx.security:security-crypto:1.0.0")
    testImplementation("junit:junit:4.13.2")
}
