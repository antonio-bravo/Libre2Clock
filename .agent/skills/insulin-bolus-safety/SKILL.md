---
name: insulin-bolus-safety
description: >-
  Clinical safety invariants for bolus, IOB, basal-expiry (+20%), and
  dual-value raw(calibrated) glucose/insulin formatting in Libre2Clock. Activate
  when modifying InsulinProcessor, GlucoseProcessor, BolusCalculatorCard, or
  InsulinDoseDialog calculations.
---

# Insulin & Bolus Clinical Safety

## 1. Dual-Value (`raw(calibrated)`) Invariant
- Whenever raw sensor glucose and calibrated (offset) glucose differ (`rawVal != calVal && (rawVal > 0 || calVal > 0)`), **always preserve the `raw(calibrated)` dual format** (`%.2f(%.2f)`).
- Never drop the dual format when `rawVal == 0.0` and `calVal > 0.0`.
- Always format numbers with `Locale.US` (`String.format(Locale.US, ...)`), never the default device locale, so Spanish commas never break formatting or parsing.

## 2. Single Source of Truth for Math
- All bolus, IOB, basal-expiry (+20%), and glucose-path formulas live in `InsulinProcessor.kt` and `GlucoseProcessor.kt`.
- Reference specs: `DIABETES_CALCULATOR.md`, `INSULIN_IOB_ALGORITHM.md`, `CALIBRATION_SYSTEM.md`.
- In UI composables (`InsulinDoseDialog`, `BolusCalculatorCard`), pass flags like `applyBasalBoost` and `deductIob` into `InsulinProcessor.getSuggestedBolusDetailed(...)` instead of reimplementing formulas in the UI.

## 3. Verification
Always run `GlucoseAndInsulinProcessorTest` after any change to bolus, IOB, or glucose math:

```bash
JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew testDebugUnitTest --tests "com.tonio.libre2clock.GlucoseAndInsulinProcessorTest"
```
