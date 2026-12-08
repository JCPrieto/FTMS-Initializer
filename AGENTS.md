# Repository Guidelines

## Project Structure

FTMS Initializer is a single-module Android app for initializing BLE fitness bikes and handing off to a cycling app such as MyWhoosh. The current scaffold uses Kotlin and Jetpack Compose Material 3. App code lives under `app/src/main/java/es/jcprieto/ftmsinitializer/`, with Compose theming in `ui/theme/`. Put strings, launcher icons, and other Android resources in `app/src/main/res/`. The manifest is `app/src/main/AndroidManifest.xml`. Use `REQUIREMENTS.md` for the FTMS protocol, proposed package boundaries, and acceptance criteria.

## Build, Test, and Run

Use the checked-in Gradle wrapper from the repository root. Install Android SDK Platform 37 and configure the local SDK through Android Studio or the ignored `local.properties`. The app supports API 26 and later.

- `./gradlew :app:assembleDebug` builds the debug APK.
- `./gradlew :app:installDebug` installs it on a connected device or running emulator. Launch it from the device or run the `app` configuration in Android Studio.
- `./gradlew :app:testDebugUnitTest` runs local JVM tests.
- `./gradlew :app:connectedDebugAndroidTest` runs instrumented tests on a device or emulator.
- `./gradlew :app:lintDebug` runs Android Lint.

## Coding Style

Use four-space indentation, PascalCase for Kotlin types and UI composables, lowerCamelCase for ordinary functions and properties, and snake_case for Android resource names. Put user-facing text in string resources for English and Spanish. Declare dependency versions in `gradle/libs.versions.toml`. Keep FTMS parsing and session logic separate from Android GATT calls so they can be tested on the JVM. Keep bike MAC addresses and personal identifiers out of source and test fixtures.

## Testing

Mirror production packages in `app/src/test/` for JUnit 4 and `app/src/androidTest/` for AndroidX instrumentation and Compose UI tests. Name test classes `*Test` and methods for the scenario and expected result. Cover parser and session changes with the fixtures in `REQUIREMENTS.md` and a fake GATT transport. Use a physical phone and bike to verify BLE behavior and MyWhoosh handoff. No numeric coverage threshold is configured.

## Commits and Pull Requests

The repository has no commit history yet. Use short, imperative subjects such as `Add FTMS telemetry parser`. Describe behavior changes and verification in each PR, link related issues when available, and attach screenshots for visible UI changes. For hardware validation, record the bike model and Android version.
