# Thyme108 Compose

Thyme108 Compose is the clean-room Jetpack Compose (Material 3 Expressive) successor to
Thyme108's legacy WebView-based camera UI. Phase 1 is the engineering skeleton only: the
repository, build system, design-system theme layer, the pure-Java `CameraBridge` contract
and a minimal Compose proof screen. No Camera2 or JNI business code is migrated in this phase.

## Open-source goal

- Build the next Thyme108 UI on the official Android Jetpack Compose stack
  (`MaterialTheme` + `ExperimentalMaterial3ExpressiveApi`), without the legacy WebView.
- Keep the camera engine behind a stable, pure-Java `CameraBridge` contract so the UI and the
  engine stay decoupled and independently reviewable.
- Publish a small, auditable source tree that contains only original code and
  Apache-2.0-compatible open-source dependencies (see `NOTICE`; `LICENSE` is a TODO placeholder
  awaiting the owner's choice of MIT / Apache-2.0 / GPL-3.0).

## Architecture / 架构分层

```
app/src/main
├── AndroidManifest.xml                       app.thyme108.compose · v0.1.0-compose · code 1
├── java/app/thyme108/compose/bridge/
│   └── CameraBridge.java                     pure-Java contract — 48 method signatures (8 groups)
└── kotlin/app/thyme108/compose/
    ├── MainActivity.kt                       edge-to-edge · portrait lock · no pinch/outer scroll
    ├── bridge/CameraState.kt                 snapshot state skeleton + fromSnapshotJson(String)
    └── ui/
        ├── DesignSystemScreen.kt             M3E design-system proof screen
        └── theme/
            ├── Color.kt                      six legacy seed palettes + variants
            ├── TonalMath.kt                  OKLCH tonal math → dark ColorScheme roles
            ├── Typography.kt                 FontFamily.Serif scale + tabularNums()
            ├── Motion.kt                     slow spatial/effects spring tokens
            └── Theme.kt                      MaterialTheme + MotionScheme.expressive()
```

Layers, top to bottom:

1. **Entry** — `MainActivity` (ComponentActivity, edge-to-edge, locked portrait).
2. **Presentation** — `ui/DesignSystemScreen.kt`; a Material 3 Expressive proof screen that
   exercises SingleChoiceSegmentedButtonRow, Switch, LoadingIndicator and ContainedLoadingIndicator.
3. **Design system** — `ui/theme/`: six dark M3E ColorSchemes from the legacy seed colours
   (`iris #6750a4`, `lagoon #00696d`, `graphite #3f4750`, `pine #386a20`, `ember #b3261e`,
   `blueprint #0b57d0`), one unified `FontFamily.Serif` Typography with a `tnum` style
   extension, and `MotionScheme.expressive()` plus exported slow spring tokens.
4. **Contract** — `bridge/CameraBridge.java`: the Phase 0 Appendix A cut of the 48
   `@JavascriptInterface` method signatures. No Android / AndroidX / Kotlin types.
   `poll()` returns the 193-field snapshot JSON.
5. **State skeleton** — `bridge/CameraState.kt`: light data classes for exposure, ISO,
   shutter, focus, white balance, histogram, level, raw compute, version and rotation, with a
   basic `fromSnapshotJson(String)` entry point for Phase 2.

## Environment requirements

- JDK 21 (17+), Gradle **9.6.0** via the checked-in wrapper (`gradle/wrapper/`)
- Android Gradle Plugin **9.5.3** (AGP 9.x built-in Kotlin — `org.jetbrains.kotlin.android` is not applied)
- Kotlin **2.5.0** via `org.jetbrains.kotlin.plugin.compose` 2.5.0 (built-in Kotlin aligns the KGP runtime to 2.5.0)
- Jetpack Compose BOM **2026.12.00** (material3 1.5.0, ui/foundation 1.13.1),
  activity-compose **1.13.1**, core-ktx **1.20.0**
- compileSdk **37** (minorApiLevel 1 = Android SDK Platform 37.1), build-tools **36.0.0**, minSdk **29**, targetSdk **33**
- Android SDK location from the `ANDROID_HOME` environment variable, or `sdk.dir` in
  `local.properties` (gitignored — never commit it).

## Build commands

```sh
./gradlew assembleDebug --stacktrace
```

On Windows:

```bat
.\gradlew.bat assembleDebug --stacktrace
```

The first build downloads the Compose/AndroidX artifacts from Google Maven and Maven Central.
Phase 1 is a build-only verification: no ADB is used, no device install is performed.

## Redistribution and compliance

- The Xiaomi closed-source remosaic library (libremosaiclib) is **not** part of this repository
  and must never be bundled or redistributed. Only an interface placeholder exists.
- No signing keystores, APKs, `.so` files, capture data or legacy Web vendor bundles belong in
  this repository. `.gitignore` blocks `local.properties`, `*.jks`, `*.keystore`, `build/`,
  `.gradle/`, `.idea/`, `*.apk`, `*.idsig`, `*.so`, `captures/` and `.DS_Store`.
- All scripts and configuration are path-neutral: use `ANDROID_HOME`, `JAVA_HOME` or
  project-relative paths. No personal absolute path is written into the repository.

## License

`LICENSE` is intentionally an unfilled TODO placeholder: the owner will pick
MIT / Apache-2.0 / GPL-3.0. `NOTICE` records the Apache-2.0 AndroidX and Kotlin dependencies.
