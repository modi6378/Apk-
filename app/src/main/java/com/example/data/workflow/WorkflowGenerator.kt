package com.example.data.workflow

import com.example.data.model.BuildVariant
import com.example.data.model.ProjectType
import com.example.data.model.SigningMode

/**
 * Generates real, production-ready GitHub Actions workflows that compile, zipalign,
 * sign (RSA 2048 ephemeral keystore or user GitHub Secrets), verify with apksigner,
 * and upload the final APK artifact.
 */
object WorkflowGenerator {

    const val WORKFLOW_PATH = ".github/workflows/build-apk.yml"
    const val WORKFLOW_FILE = "build-apk.yml"
    const val ARTIFACT_NAME = "apkforge-signed-apk"

    fun generateWorkflow(
        type: ProjectType,
        signingMode: SigningMode,
        variant: BuildVariant,
        hasGradleWrapper: Boolean,
        universalAbi: Boolean
    ): String {
        val signingBlock = buildSigningAndVerifyStep(signingMode)

        return when (type) {
            ProjectType.FLUTTER -> generateFlutterWorkflow(variant, universalAbi, signingBlock)
            ProjectType.CPP_NATIVE -> generateAndroidWorkflow(
                variant = variant,
                hasGradleWrapper = hasGradleWrapper,
                includeNdk = true,
                signingBlock = signingBlock,
                workflowTitle = "Build Signed APK (C++ / NDK)"
            )
            ProjectType.PYTHON_BUILDOZER -> generatePythonWorkflow(variant, signingBlock)
            ProjectType.WEB_WRAPPER -> generateAndroidWorkflow(
                variant = variant,
                hasGradleWrapper = false,
                includeNdk = false,
                signingBlock = signingBlock,
                workflowTitle = "Build Signed APK (Web Wrapper)"
            )
            ProjectType.ANDROID_KOTLIN,
            ProjectType.ANDROID_JAVA,
            ProjectType.UNKNOWN -> generateAndroidWorkflow(
                variant = variant,
                hasGradleWrapper = hasGradleWrapper,
                includeNdk = false,
                signingBlock = signingBlock,
                workflowTitle = "Build Signed APK (${type.badge})"
            )
        }
    }

    private fun generateAndroidWorkflow(
        variant: BuildVariant,
        hasGradleWrapper: Boolean,
        includeNdk: Boolean,
        signingBlock: String,
        workflowTitle: String
    ): String {
        val gradleTask = if (variant == BuildVariant.RELEASE) "assembleRelease" else "assembleDebug"
        val buildCommand = if (hasGradleWrapper) {
            """
            chmod +x gradlew
            ./gradlew $gradleTask --no-daemon --stacktrace
            """.trimIndent()
        } else {
            """
            if [ -f gradlew ]; then
              chmod +x gradlew
              ./gradlew $gradleTask --no-daemon --stacktrace
            else
              gradle $gradleTask --no-daemon --stacktrace
            fi
            """.trimIndent()
        }

        val ndkStep = if (includeNdk) {
            """
      - name: Install NDK & CMake
        run: |
          SDK_MANAGER="${'$'}ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager"
          "${'$'}SDK_MANAGER" "ndk;26.3.11579264" "cmake;3.22.1" || true
            """.trimEnd() + "\n\n"
        } else ""

        return """
name: $workflowTitle

on:
  workflow_dispatch:
  push:
    branches: [ main, master ]

permissions:
  contents: read

jobs:
  build-apk:
    name: Compile, Sign & Verify APK
    runs-on: ubuntu-latest
    timeout-minutes: 25

    steps:
      - name: Checkout repository
        uses: actions/checkout@v4

      - name: Set up JDK 17
        uses: actions/setup-java@v4
        with:
          distribution: 'temurin'
          java-version: '17'

      - name: Setup Android SDK
        uses: android-actions/setup-android@v3

$ndkStep      - name: Setup Gradle
        uses: gradle/actions/setup-gradle@v4
        with:
          gradle-version: '8.10.2'

      - name: Build APK ($gradleTask)
        run: |
${buildCommand.prependIndent("          ")}

      - name: Locate built APK
        id: locate
        run: |
          APK_PATH=$(find . -type f -name "*.apk" ! -name "*androidTest*" | head -n 1)
          if [ -z "${'$'}APK_PATH" ]; then
            echo "ERROR: No APK produced by Gradle."
            exit 1
          fi
          echo "Found APK: ${'$'}APK_PATH"
          echo "apk_path=${'$'}APK_PATH" >> "${'$'}GITHUB_OUTPUT"

$signingBlock

      - name: Upload signed APK artifact
        uses: actions/upload-artifact@v4
        with:
          name: $ARTIFACT_NAME
          path: out/*.apk
          if-no-files-found: error
          retention-days: 14
        """.trimIndent() + "\n"
    }

    private fun generateFlutterWorkflow(
        variant: BuildVariant,
        universalAbi: Boolean,
        signingBlock: String
    ): String {
        val modeFlag = if (variant == BuildVariant.RELEASE) "--release" else "--debug"
        val abiNote = if (universalAbi) "" else "--target-platform android-arm64"
        return """
name: Build Signed APK (Flutter)

on:
  workflow_dispatch:
  push:
    branches: [ main, master ]

permissions:
  contents: read

jobs:
  build-apk:
    name: Flutter Build, Sign & Verify APK
    runs-on: ubuntu-latest
    timeout-minutes: 30

    steps:
      - name: Checkout repository
        uses: actions/checkout@v4

      - name: Set up JDK 17
        uses: actions/setup-java@v4
        with:
          distribution: 'temurin'
          java-version: '17'

      - name: Set up Flutter
        uses: subosito/flutter-action@v2
        with:
          channel: 'stable'
          cache: true

      - name: Ensure Android platform exists
        run: |
          if [ ! -d "android" ]; then
            flutter create --platforms=android .
          fi

      - name: Fetch dependencies
        run: flutter pub get

      - name: Build APK ($modeFlag)
        run: flutter build apk $modeFlag $abiNote

      - name: Locate built APK
        id: locate
        run: |
          APK_PATH=$(find build/app/outputs/flutter-apk -type f -name "*.apk" | head -n 1)
          if [ -z "${'$'}APK_PATH" ]; then
            echo "ERROR: No Flutter APK produced."
            exit 1
          fi
          echo "Found APK: ${'$'}APK_PATH"
          echo "apk_path=${'$'}APK_PATH" >> "${'$'}GITHUB_OUTPUT"

$signingBlock

      - name: Upload signed APK artifact
        uses: actions/upload-artifact@v4
        with:
          name: $ARTIFACT_NAME
          path: out/*.apk
          if-no-files-found: error
          retention-days: 14
        """.trimIndent() + "\n"
    }

    private fun generatePythonWorkflow(
        variant: BuildVariant,
        signingBlock: String
    ): String {
        val buildozerTarget = if (variant == BuildVariant.RELEASE) "release" else "debug"
        return """
name: Build Signed APK (Python / Buildozer)

on:
  workflow_dispatch:
  push:
    branches: [ main, master ]

permissions:
  contents: read

jobs:
  build-apk:
    name: Python Buildozer, Sign & Verify APK
    runs-on: ubuntu-latest
    timeout-minutes: 45

    steps:
      - name: Checkout repository
        uses: actions/checkout@v4

      - name: Set up Python 3.11
        uses: actions/setup-python@v5
        with:
          python-version: '3.11'

      - name: Set up JDK 17
        uses: actions/setup-java@v4
        with:
          distribution: 'temurin'
          java-version: '17'

      - name: Setup Android SDK
        uses: android-actions/setup-android@v3

      - name: Install Buildozer system dependencies
        run: |
          sudo apt-get update
          sudo apt-get install -y zip unzip git autoconf libtool pkg-config zlib1g-dev libncurses5-dev libncursesw5-dev libtinfo5 cmake libffi-dev libssl-dev
          python -m pip install --upgrade pip
          pip install buildozer cython==0.29.36

      - name: Build APK with Buildozer
        run: |
          yes | buildozer -v android $buildozerTarget

      - name: Locate built APK
        id: locate
        run: |
          APK_PATH=$(find bin -type f -name "*.apk" | head -n 1)
          if [ -z "${'$'}APK_PATH" ]; then
            echo "ERROR: No APK found in bin/."
            exit 1
          fi
          echo "Found APK: ${'$'}APK_PATH"
          echo "apk_path=${'$'}APK_PATH" >> "${'$'}GITHUB_OUTPUT"

$signingBlock

      - name: Upload signed APK artifact
        uses: actions/upload-artifact@v4
        with:
          name: $ARTIFACT_NAME
          path: out/*.apk
          if-no-files-found: error
          retention-days: 14
        """.trimIndent() + "\n"
    }

    private fun buildSigningAndVerifyStep(signingMode: SigningMode): String {
        val signScript = when (signingMode) {
            SigningMode.AUTO_EPHEMERAL_KEYSTORE -> """
          mkdir -p out
          BUILD_TOOLS=$(ls -d "${'$'}ANDROID_HOME"/build-tools/* | sort -V | tail -n 1)
          ZIPALIGN="${'$'}BUILD_TOOLS/zipalign"
          APKSIGNER="${'$'}BUILD_TOOLS/apksigner"
          SRC_APK="${'$'}{{ steps.locate.outputs.apk_path }}"
          ALIGNED_APK="out/app-aligned.apk"
          SIGNED_APK="out/app-signed-verified.apk"
          "${'$'}ZIPALIGN" -f -p 4 "${'$'}SRC_APK" "${'$'}ALIGNED_APK"
          PASS=$(openssl rand -hex 16)
          keytool -genkeypair -v \
            -keystore /tmp/ephemeral.jks \
            -alias apkforge \
            -keyalg RSA -keysize 2048 -validity 3650 \
            -storepass "${'$'}PASS" -keypass "${'$'}PASS" \
            -dname "CN=ApkForge Build, OU=Mobile, O=CloudBuild, C=US"
          "${'$'}APKSIGNER" sign \
            --ks /tmp/ephemeral.jks \
            --ks-key-alias apkforge \
            --ks-pass "pass:${'$'}PASS" \
            --key-pass "pass:${'$'}PASS" \
            --v1-signing-enabled true \
            --v2-signing-enabled true \
            --v3-signing-enabled true \
            --out "${'$'}SIGNED_APK" \
            "${'$'}ALIGNED_APK"
          rm -f /tmp/ephemeral.jks "${'$'}ALIGNED_APK"
          echo "=== Verifying APK Signature ==="
          "${'$'}APKSIGNER" verify --verbose --print-certs "${'$'}SIGNED_APK"
          sha256sum "${'$'}SIGNED_APK" > out/app-signed-verified.apk.sha256
          cat out/app-signed-verified.apk.sha256
            """.trimIndent()

            SigningMode.GITHUB_SECRETS -> """
          mkdir -p out
          BUILD_TOOLS=$(ls -d "${'$'}ANDROID_HOME"/build-tools/* | sort -V | tail -n 1)
          ZIPALIGN="${'$'}BUILD_TOOLS/zipalign"
          APKSIGNER="${'$'}BUILD_TOOLS/apksigner"
          SRC_APK="${'$'}{{ steps.locate.outputs.apk_path }}"
          ALIGNED_APK="out/app-aligned.apk"
          SIGNED_APK="out/app-signed-verified.apk"
          "${'$'}ZIPALIGN" -f -p 4 "${'$'}SRC_APK" "${'$'}ALIGNED_APK"
          echo "${'$'}{{ secrets.KEYSTORE_BASE64 }}" | base64 --decode > /tmp/release.jks
          "${'$'}APKSIGNER" sign \
            --ks /tmp/release.jks \
            --ks-key-alias "${'$'}{{ secrets.KEY_ALIAS }}" \
            --ks-pass "env:KS_PASS" \
            --key-pass "env:KEY_PASS" \
            --v1-signing-enabled true \
            --v2-signing-enabled true \
            --v3-signing-enabled true \
            --out "${'$'}SIGNED_APK" \
            "${'$'}ALIGNED_APK"
          rm -f /tmp/release.jks "${'$'}ALIGNED_APK"
          echo "=== Verifying APK Signature ==="
          "${'$'}APKSIGNER" verify --verbose --print-certs "${'$'}SIGNED_APK"
          sha256sum "${'$'}SIGNED_APK" > out/app-signed-verified.apk.sha256
          cat out/app-signed-verified.apk.sha256
            """.trimIndent()
        }

        val envBlock = if (signingMode == SigningMode.GITHUB_SECRETS) {
            """
        env:
          KS_PASS: ${'$'}{{ secrets.KEYSTORE_PASSWORD }}
          KEY_PASS: ${'$'}{{ secrets.KEY_PASSWORD }}
            """.trimEnd() + "\n"
        } else ""

        return """
      - name: Zipalign, Sign & Verify APK
$envBlock        run: |
${signScript.prependIndent("          ")}
        """.trimEnd()
    }

    /**
     * Generates a clean, minimal Android WebView Gradle wrapper project so HTML/CSS/JS
     * folders compile straight into a universal, signed APK.
     */
    fun generateWebWrapperFiles(appName: String, repoSlug: String): Map<String, String> {
        val safePkgSuffix = repoSlug.lowercase()
            .replace(Regex("[^a-z0-9]"), "")
            .take(16)
            .ifBlank { "webapp" }
        val pkg = "com.apkforge.web.$safePkgSuffix"
        val safeLabel = appName
            .replace(Regex("[<>&\"']"), "")
            .trim()
            .take(28)
            .ifBlank { "WebApp" }

        return mapOf(
            "settings.gradle" to """
                pluginManagement {
                    repositories {
                        google()
                        mavenCentral()
                        gradlePluginPortal()
                    }
                }
                dependencyResolutionManagement {
                    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
                    repositories {
                        google()
                        mavenCentral()
                    }
                }
                rootProject.name = "WebWrapper"
                include ':app'
            """.trimIndent() + "\n",

            "build.gradle" to """
                plugins {
                    id 'com.android.application' version '8.5.2' apply false
                }
            """.trimIndent() + "\n",

            "gradle.properties" to """
                org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8
                android.useAndroidX=true
                android.nonTransitiveRClass=true
            """.trimIndent() + "\n",

            "app/build.gradle" to """
                plugins {
                    id 'com.android.application'
                }

                android {
                    namespace '$pkg'
                    compileSdk 34

                    defaultConfig {
                        applicationId '$pkg'
                        minSdk 23
                        targetSdk 34
                        versionCode 1
                        versionName '1.0'
                    }

                    buildTypes {
                        release {
                            minifyEnabled false
                        }
                        debug {
                            minifyEnabled false
                        }
                    }

                    compileOptions {
                        sourceCompatibility JavaVersion.VERSION_17
                        targetCompatibility JavaVersion.VERSION_17
                    }
                }

                dependencies {
                    implementation 'androidx.appcompat:appcompat:1.7.0'
                }
            """.trimIndent() + "\n",

            "app/src/main/AndroidManifest.xml" to """
                <?xml version="1.0" encoding="utf-8"?>
                <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                    <uses-permission android:name="android.permission.INTERNET" />
                    <application
                        android:allowBackup="true"
                        android:label="$safeLabel"
                        android:usesCleartextTraffic="false"
                        android:theme="@style/Theme.AppCompat.DayNight.NoActionBar">
                        <activity
                            android:name=".MainActivity"
                            android:exported="true"
                            android:configChanges="orientation|screenSize|keyboardHidden">
                            <intent-filter>
                                <action android:name="android.intent.action.MAIN" />
                                <category android:name="android.intent.category.LAUNCHER" />
                            </intent-filter>
                        </activity>
                    </application>
                </manifest>
            """.trimIndent() + "\n",

            "app/src/main/java/${pkg.replace('.', '/')}/MainActivity.java" to """
                package $pkg;

                import android.annotation.SuppressLint;
                import android.os.Bundle;
                import android.webkit.WebResourceRequest;
                import android.webkit.WebSettings;
                import android.webkit.WebView;
                import android.webkit.WebViewClient;
                import androidx.appcompat.app.AppCompatActivity;

                public class MainActivity extends AppCompatActivity {
                    private WebView webView;

                    @SuppressLint("SetJavaScriptEnabled")
                    @Override
                    protected void onCreate(Bundle savedInstanceState) {
                        super.onCreate(savedInstanceState);
                        webView = new WebView(this);
                        WebSettings settings = webView.getSettings();
                        settings.setJavaScriptEnabled(true);
                        settings.setDomStorageEnabled(true);
                        settings.setAllowFileAccess(false);
                        settings.setAllowContentAccess(false);
                        webView.setWebViewClient(new WebViewClient() {
                            @Override
                            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                                String scheme = request.getUrl().getScheme();
                                return !("https".equals(scheme) || "file".equals(scheme));
                            }
                        });
                        setContentView(webView);
                        webView.loadUrl("file:///android_asset/www/index.html");
                    }

                    @Override
                    public void onBackPressed() {
                        if (webView != null && webView.canGoBack()) {
                            webView.goBack();
                        } else {
                            super.onBackPressed();
                        }
                    }
                }
            """.trimIndent() + "\n"
        )
    }

    /**
     * Generates a starter buildozer.spec when a Python folder does not include one.
     */
    fun generateStarterBuildozerSpec(appTitle: String, repoSlug: String): String {
        val safeTitle = appTitle.replace(Regex("[^a-zA-Z0-9 _-]"), "").trim().ifBlank { "PyApp" }
        val safePkg = repoSlug.lowercase().replace(Regex("[^a-z0-9]"), "").take(18).ifBlank { "pyapp" }
        return """
[app]
title = $safeTitle
package.name = $safePkg
package.domain = org.apkforge
source.dir = .
source.include_exts = py,png,jpg,kv,atlas,json,txt
version = 1.0
requirements = python3,kivy
orientation = portrait
fullscreen = 0
android.archs = arm64-v8a, armeabi-v7a
android.api = 33
android.minapi = 21

[buildozer]
log_level = 2
warn_on_root = 0
        """.trimIndent() + "\n"
    }
}
