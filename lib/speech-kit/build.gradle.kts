plugins {
  alias(libs.plugins.android.library)
  `maven-publish`
}

group = "com.pkterm.speech"
version = providers.gradleProperty("speechKitVersion").orElse("0.1.0").get()

android {
  namespace = "com.example.speech"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    minSdk = 24
    consumerProguardFiles("consumer-rules.pro")
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    ndk {
      abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
    }
  }

  buildTypes {
    release {
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "consumer-rules.pro")
    }
    debug {
      isMinifyEnabled = false
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }

  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
    jniLibs {
      useLegacyPackaging = true
    }
  }

  androidResources {
    noCompress += listOf("tflite", "bin", "json")
  }

  publishing {
    singleVariant("release") {
      withSourcesJar()
    }
  }

  lint {
    abortOnError = true
    warningsAsErrors = false
    checkReleaseBuilds = false
    textReport = true
    sarifReport = true
    htmlReport = false
    baseline = file("lint-baseline.xml")
    error += setOf(
      "WrongConstant",
      "NewApi",
      "InlinedApi",
      "ExportedService",
      "ExportedReceiver",
      "ExportedContentProvider",
    )
  }
}

kotlin {
  compilerOptions {
    allWarningsAsErrors.set(true)
    freeCompilerArgs.addAll(
      "-Xjsr305=strict",
      "-Xreturn-value-checker=full",
    )
  }
}

publishing {
  repositories {
    maven {
      name = "speechKit"
      val remoteUrl = providers.environmentVariable("SPEECH_KIT_MAVEN_URL")
      if (remoteUrl.isPresent) {
        url = uri(remoteUrl.get())
        credentials {
          username = providers.environmentVariable("SPEECH_KIT_MAVEN_USERNAME").get()
          password = providers.environmentVariable("SPEECH_KIT_MAVEN_PASSWORD").get()
        }
      } else {
        url = uri(layout.buildDirectory.dir("repo"))
      }
    }
  }
  publications {
    register<MavenPublication>("release") {
      artifactId = "speech-kit"
      afterEvaluate { from(components["release"]) }
    }
  }
}

dependencies {
  implementation(libs.androidx.core.ktx)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)

  // LiteRT runtime & hardware delegates
  implementation(libs.litert)
  implementation(libs.litert.gpu)
  implementation(libs.litert.api)

  testImplementation(libs.junit)
  testImplementation(libs.androidx.core)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
}
