plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Nilai dari environment hanya dipakai jika tidak kosong (secret GitHub yang belum diisi = kosong).
fun envOr(name: String, default: String): String =
    System.getenv(name)?.takeIf { it.isNotBlank() } ?: default

android {
    namespace = "com.novagame.ai"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.novagame.ai"
        minSdk = 30
        targetSdk = 34
        // versionCode naik otomatis di setiap build GitHub Actions, jadi APK baru selalu
        // dianggap "update" oleh Android dan bisa menimpa versi lama.
        val run = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionCode = run
        versionName = "0.1.$run"
    }

    buildFeatures {
        buildConfig = true
        aidl = true
    }

    // Tanda pengenal (signing key) tetap. Default: keystore/nova-debug.jks di repo.
    // Untuk keystore rahasia, isi GitHub Secrets (lihat README).
    signingConfigs {
        create("nova") {
            storeFile = file(envOr("NOVA_KEYSTORE_FILE", "../keystore/nova-debug.jks"))
            storePassword = envOr("NOVA_STORE_PASSWORD", "novagame-debug")
            keyAlias = envOr("NOVA_KEY_ALIAS", "nova")
            keyPassword = envOr("NOVA_KEY_PASSWORD", "novagame-debug")
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("nova")
        }
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("nova")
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
    // Shizuku: akses setara ADB atas izin pengguna (untuk FPS/CPU/GPU). Opsional saat runtime.
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")

    testImplementation("junit:junit:4.13.2")
}
