# AGENTS.md — Libre2Clock

Guidelines for AI coding agents working in **Libre2Clock** (Android, Kotlin, Jetpack Compose CGM & insulin management app).

---

## 1. Project Overview & Tech Stack

- **Package**: `com.tonio.libre2clock`
- **Language / UI**: 100% Kotlin, Jetpack Compose (Material 3), Navigation 3
- **SDK**: `minSdk = 28`, `targetSdk = 36`, `compileSdk = 37`, `jvmToolchain(21)`
- **Architecture**: Simplified Clean Architecture + MVVM (`Flow` + `collectAsStateWithLifecycle()`)
- **Persistence & Sync**: DataStore (`PreferenceManager`), SQLite (`SectionCacheDatabaseHelper`, `GlucoseHistoryDatabaseHelper`), Firebase/Cloud sync (`CloudSyncManager`)
- **APIs**: LibreLinkUp (`LibreService`), Dexcom Share (`DexcomService`), Nightscout (`NightscoutManager`), Health Connect (`HealthConnectManager`)

### Key Directories
- `app/src/main/java/com/tonio/libre2clock/data/repository/` — Business logic (`InsulinProcessor`, `GlucoseProcessor`, `PreferenceManager`, `GlucoseRepositoryImpl`)
- `app/src/main/java/com/tonio/libre2clock/data/model/` — Domain models (`InsulinDose`, `GlucoseMeasurement`, `BolusTimeProfile`, etc.)
- `app/src/main/java/com/tonio/libre2clock/ui/` — Compose screens by feature (`dashboard`, `insulin`, `settings`, `report`, `capillary`, `components`, `theme`)
- `app/src/main/java/com/tonio/libre2clock/service/` — Foreground service & alarms (`GlucoseForegroundService`, `GlucoseAlarmReceiver`)
- `app/src/main/res/values/strings.xml` & `values-es/strings.xml` — Bilingual resources (EN / ES)
- `app/src/test/java/com/tonio/libre2clock/` — Unit tests

---

## 2. Build & Verification Commands

Use Android Studio's JBR if `JAVA_HOME` is not configured in the shell:

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"

# Fast Kotlin compilation check
./gradlew compileDebugKotlin

# Run all unit tests
./gradlew testDebugUnitTest

# Run specific insulin/glucose processor tests
./gradlew testDebugUnitTest --tests "com.tonio.libre2clock.GlucoseAndInsulinProcessorTest"

# Pre-push lint & release mapping checks
./gradlew lintDebug
./gradlew :app:produceReleaseComposeMapping
```

> **Note**: Gradle may require running outside the sandbox (`BypassSandbox: true`) if `~/.gradle/wrapper/dists` lock files are restricted.
> **CI / GitHub Actions Note**: `.github/workflows/build-release.yml` uses `--refresh-dependencies` so `cache: gradle` never gets stuck on stale negative lookups (e.g., `org.jetbrains.kotlin:compose-group-mapping` during `produceReleaseComposeMapping`).

---

## 3. Pre-Push Verification Checklist

Before pushing changes to `main` or triggering a release workflow:
1. **Compile & Unit Tests**: `./gradlew compileDebugKotlin testDebugUnitTest` passes with 0 errors.
2. **Lint Warnings & Errors**: Run `./gradlew lintDebug` (inspect `app/build/reports/lint-results-debug.txt` for new warnings/errors).
3. **Release Build Sanity**: If dependencies, AGP/Kotlin versions, or ProGuard/Compose config changed, run `./gradlew :app:produceReleaseComposeMapping` locally.
4. **Bilingual Parity**: Confirm every new string exists in both `values/strings.xml` and `values-es/strings.xml`.

---

## 3. Critical Domain & Engineering Rules

1. **Dual-Value (`raw(calibrated)`) Invariant**:
   - Whenever raw sensor glucose and calibrated (offset) glucose differ, **always preserve the `raw(calibrated)` dual format** in both glucose displays and suggested bolus units (`%.2f(%.2f)`), even when `raw == 0.0` and `calibrated > 0.0`.
   - Always format numbers with `Locale.US` so decimal points never turn into commas in Spanish locales.
2. **Clinical Calculation Safety**:
   - Bolus, IOB, basal-expiry (+20%), and glucose-path calculations live in `InsulinProcessor` and `GlucoseProcessor`.
   - Never hardcode clinical overrides inside UI composables without matching logic/tests in the processor layer.
   - Run `GlucoseAndInsulinProcessorTest` after any change to bolus, IOB, or glucose math.
3. **Bilingual Strings (EN + ES)**:
   - Every new user-facing string MUST be added to **both** `app/src/main/res/values/strings.xml` and `app/src/main/res/values-es/strings.xml`.
   - Use `formatted="false"` on `<string>` entries containing literal `%` signs (e.g., `+20%`) when combined with format args or `%1$s`.
4. **Compose State & Performance**:
   - Use `collectAsStateWithLifecycle()` for ViewModel flows.
   - Keep `remember(...)` dependency keys complete and accurate.
   - Offload heavy list/timestamp calculations to `Dispatchers.Default`.
5. **UI & UX Consistency**:
   - Follow [DESIGN.md](./DESIGN.md) for spacing, alignment, Material 3 color tokens, and dialog layouts.
   - Keep existing comments and docstrings intact unless they directly conflict with a change.

---

## 4. Reference Docs
- [DESIGN.md](./DESIGN.md) — UI/UX design system, component patterns, and alignment rules
- [ARCHITECTURE.md](./ARCHITECTURE.md) — App architecture and data flow
- [DIABETES_CALCULATOR.md](./DIABETES_CALCULATOR.md) — Bolus/ISF/IC rules
- [INSULIN_IOB_ALGORITHM.md](./INSULIN_IOB_ALGORITHM.md) — Active insulin decay curves
- [CALIBRATION_SYSTEM.md](./CALIBRATION_SYSTEM.md) — Sensor offset & calibration logic
