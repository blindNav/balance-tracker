import com.android.build.api.artifact.SingleArtifact
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "app.balancetracker"
    // Compose 1.13 / Navigation 2.10 need API 37.1+ to compile. targetSdk (runtime behavior) stays 36.
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "app.balancetracker"
        minSdk = 26
        targetSdk = 36
        versionCode = 12
        versionName = "0.10.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    /*
     * One fixed key so every new APK installs as an UPDATE (data kept) over the old one.
     * signing/ is git-ignored; back it up. Falls back to the debug key if it is missing.
     */
    val keyProps = rootProject.file("signing/keystore.properties")
    val releaseSigning = if (keyProps.exists()) {
        val p = Properties().apply { keyProps.inputStream().use(::load) }
        signingConfigs.create("release") {
            storeFile = rootProject.file("signing/" + p.getProperty("storeFile"))
            storePassword = p.getProperty("storePassword")
            keyAlias = p.getProperty("keyAlias")
            keyPassword = p.getProperty("keyPassword")
        }
    } else {
        logger.warn("signing/keystore.properties not found: release APK is signed with the debug key")
        signingConfigs.getByName("debug")
    }

    buildTypes {
        debug {
            // Debug and device-test builds install next to the real app and never touch its data.
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = releaseSigning
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    // The app's languages (res/values = English, res/values-vi); drops other languages from libraries.
    androidResources {
        localeFilters += listOf("en", "vi")
    }

    // The language is switched inside the app: an app bundle must carry every language.
    bundle {
        language {
            enableSplit = false
        }
    }

    // Room schemas for MigrationTest (MigrationTestHelper reads them from the test APK's assets)
    sourceSets.getByName("androidTest").assets.directories.add("$projectDir/schemas")
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.appcompat)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
    testImplementation(libs.kotlinx.coroutines.test)

    constraints {
        // Room brings 1.7.3, room-testing (device tests) 1.8.1: one version for the app and its test APK.
        implementation(libs.kotlinx.serialization.core)
    }

    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.room.testing)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

/**
 * Privacy guard: fails the build if the MERGED manifest (app + all libraries) asks for any
 * permission outside the allow-list. Catches a library silently adding INTERNET etc.
 */
abstract class VerifyPermissionsTask : DefaultTask() {
    @get:InputFile
    abstract val mergedManifest: RegularFileProperty

    @get:Input
    abstract val allowed: ListProperty<String>

    @get:Input
    abstract val applicationId: Property<String>

    @TaskAction
    fun verify() {
        val xml = mergedManifest.get().asFile.readText()
        val used = Regex("""<uses-permission(?:-sdk-23)?\s[^>]*android:name="([^"]+)"""")
            .findAll(xml).map { it.groupValues[1] }.toSet()
        // androidx.core adds this app-private permission for its own receivers; it grants nothing.
        val coreInternal = "${applicationId.get()}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
        val forbidden = used - allowed.get().toSet() - coreInternal
        if (forbidden.isNotEmpty()) {
            throw GradleException("Forbidden permissions in merged manifest: $forbidden")
        }
        // Play Protect blocks sideloaded apps that use these (enhanced fraud protection).
        val sensitive = listOf(
            "android.accessibilityservice",
            "BIND_ACCESSIBILITY_SERVICE",
            "BIND_NOTIFICATION_LISTENER_SERVICE",
            "android.service.notification.NotificationListenerService",
        )
        sensitive.filter { xml.contains(it) }.takeIf { it.isNotEmpty() }?.let {
            throw GradleException("Sensitive service found in merged manifest: $it")
        }
        logger.lifecycle("Permission check OK: $used")
    }
}

androidComponents {
    onVariants { variant ->
        val cap = variant.name.replaceFirstChar { it.uppercase() }
        val verify = tasks.register<VerifyPermissionsTask>("verify${cap}Permissions") {
            mergedManifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
            allowed.set(
                listOf(
                    "android.permission.INTERNET",
                    "android.permission.POST_NOTIFICATIONS",
                    "android.permission.RECEIVE_BOOT_COMPLETED",
                ),
            )
            applicationId.set(variant.applicationId)
        }
        tasks.matching { it.name == "assemble$cap" || it.name == "check" }
            .configureEach { dependsOn(verify) }
    }
}
