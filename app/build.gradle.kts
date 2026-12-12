plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.oss.licenses)
}

configurations.all {
    exclude(group = "org.jetbrains", module = "annotations-java5")
    resolutionStrategy {
        force("org.commonmark:commonmark:${libs.versions.commonmark.get()}")
        eachDependency {
            if (requested.group == "com.atlassian.commonmark") {
                useTarget("org.commonmark:${requested.name}:${libs.versions.commonmark.get()}")
                because("Markwon 4.6.2 asks for the old com.atlassian coordinates; use the current org.commonmark build")
            }
        }
    }
}

// Room writes each database version's schema here, so migrations can be tested against it.
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

android {
    namespace = "io.github.stardomains3.oxproxion"
    compileSdk = 37

    defaultConfig {
        applicationId = "io.github.stardomains3.oxproxion"
        minSdk = 31
        targetSdk = 37
        versionCode = 269
        versionName = "2.3.8"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = false
        }
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        getByName("debug") {
            isDebuggable = true
        }

    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
    lint {
        // Existing findings are recorded in the baseline; anything new fails the build.
        baseline = file("lint-baseline.xml")
        abortOnError = true
        checkReleaseBuilds = false
    }
    testOptions {
        // Classes under test import Android types they do not call in the tested paths.
        unitTests.isReturnDefaultValues = true
    }
    packaging {
        resources {
            excludes += setOf(
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
                "META-INF/versions/11/OSGI-INF/MANIFEST.MF"
            )
        }
    }
}

dependencies {
    implementation(libs.androidx.browser)
    implementation(libs.markwon.core)
    implementation(libs.markwon.html)
    implementation(libs.markwon.tables)
    implementation(libs.markwon.taskList)
    implementation(libs.markwon.image.coil)
    implementation(libs.markwon.strikethrough)
    implementation(libs.markwon.syntax.highlight)
    implementation(libs.prism4j.core)
    implementation(libs.markwon.jlatexmath)

    // Core / UI
    implementation(libs.androidx.documentfile)
    implementation(libs.biometric)
    implementation(libs.coil.kt)
    implementation(libs.openlocationcode)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.fragment.ktx)
    // Fragment screen transitions; 1.5.0 (pulled in transitively) leaves screens stuck on system Back.
    implementation(libs.androidx.transition)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.core.ktx)
    implementation(libs.oss.licenses.parser)
    implementation(libs.soniccolorpicker)

    // CommonMark Extensions
    implementation(libs.commonmark.core)
    implementation(libs.commonmark.gfm.tables)
    implementation(libs.commonmark.gfm.strikethrough)

    // Networking / Serialization
    implementation(libs.okhttp)
    implementation(libs.okhttp.brotli)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.linkify)


    // Database & KSP
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)

    // Testing
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.core)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}