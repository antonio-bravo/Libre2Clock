# DESIGN.md — Libre2Clock UI & UX System

Design tokens, component patterns, and ergonomics rules for **Libre2Clock** (Jetpack Compose + Material 3).

---

## 1. Color System (`ui/theme/Color.kt` & `Theme.kt`)

Libre2Clock uses a **Teal / Cyan clinical Material 3 palette** with dynamic color support on Android 12+ (`dynamicColor = true` by default).

| Role | Light | Dark | Usage |
| :--- | :--- | :--- | :--- |
| `primary` | `#006874` | `#4FD8EB` | Key CTAs, suggested bolus value, active indicators |
| `primaryContainer` | `#97F0FF` | `#004F58` | Bolus summary header surface (`alpha = 0.25f–0.28f`) |
| `secondary` | `#4A6267` | `#B1CBD0` | Secondary actions, stats cards (`secondaryContainer`) |
| `tertiary` | `#525E7D` | `#BAC6EA` | Supporting accents |
| `error` | `#BA1A1A` | `#FFB4AB` | Low glucose, basal expiring active warning, critical alerts |
| `errorContainer` | `#FFDAD6` | `#93000A` | Active warning card tint (`alpha = 0.25f`) + `BorderStroke` (`error.copy(alpha = 0.35f)`) |
| `surfaceVariant` | M3 default | M3 default | Inactive option cards (`alpha = 0.35f`), breakdown panels |

> **Rule**: Always use `MaterialTheme.colorScheme.*` in screens and dialogs so Light, Dark, and Dynamic Color themes adapt automatically.

---

## 2. Typography & Numeric Display

- **Suggested Dose / Primary Numbers**: `titleLarge` or `headlineSmall` with `FontWeight.Bold` in `colorScheme.primary`.
- **Labels & Metadata**: `labelSmall` / `bodySmall` in `colorScheme.onSurfaceVariant`.
- **Dual Sensor Format**:
  - Glucose: `raw(calibrated)` (e.g., `180(205)`).
  - Suggested Insulin: `raw(calibrated) U` (e.g., `2.40(3.00) U`).
  - Always format with `Locale.US` (`%.2f`) so decimals are unambiguous.
- **Live Transitions**: Wrap reactive dose readouts in `AnimatedContent(transitionSpec = { fadeIn() togetherWith fadeOut() })`.

---

## 3. Core Component Patterns

### A. Bolus Header Card (inside `InsulinDoseDialog`)
- **Container**: `Surface(color = primaryContainer.copy(alpha = 0.28f), shape = RoundedCornerShape(12.dp))`
- **Row 1**: Two-line left column (`labelSmall` title + bold `titleLarge` animated value) + right `FilledTonalButton` (`"Use"` / `"Usar"`, `height(34.dp)`).
- **Row 2**: Compact glucose & ISF summary (`Glucosa: ... · FS: ...`) + compact `TextButton` (`Edit` / `Cancel`).
- **Row 3 (optional)**: `Estimated glucose: ...` in `labelSmall`, `FontWeight.SemiBold`, `colorScheme.primary`.
- **Expandable Editor**: `AnimatedVisibility` for custom glucose input + latest capillary `AssistChip`.

### B. Interactive Adjustment Cards (`BasalBoostCheckboxCard`)
- **Container**: `Surface(shape = RoundedCornerShape(10.dp))` with full-row `.clickable { ... }`.
  - **Checked**: `errorContainer.copy(alpha = 0.25f)` + `BorderStroke(1.dp, error.copy(alpha = 0.35f))`, bold `error` title.
  - **Unchecked**: `surfaceVariant.copy(alpha = 0.35f)`, no border, `onSurface` title.
- **Subtitle**: Always clarify the real vs. adjusted state:
  - Checked: `Real dose: X.XX(Y.YY) U (+A.AA(B.BB) U)`
  - Unchecked: `Adjustment off · Showing real dose`

### C. Vertical Alignment Rule for Stacked Checkboxes
When stacking checkbox cards/rows (e.g., `BasalBoostCheckboxCard` above `Deduct Active Insulin`):
- Both rows MUST use **`padding(horizontal = 8.dp)`** and **`Spacer(modifier = Modifier.width(6.dp))`** between `Checkbox` and the text column.
- This guarantees all checkboxes and label left-edges align on the exact same vertical axis.

---

## 4. Dialog Ergonomics & Keyboard (IME) Safety (`AlertDialog`)
- Wrap dialog body in `Column(modifier = Modifier.fillMaxWidth().verticalScroll(scrollState))` so small screens never clip content.
- **Keep `Cancel` / `OK` visible with the soft keyboard open**:
  - Inside full-row `.clickable` items (`Checkbox` or `RadioButton` rows), wrap the Material 3 `Checkbox` / `RadioButton` in `CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified)` so M3's 48dp per-control padding does not bloat dialog height.
  - Use compact vertical padding (`4.dp`–`6.dp`) between sections and `style = MaterialTheme.typography.titleLarge` on dialog titles.
- Keep primary action (`OK` / `Update`) and `Cancel` in `AlertDialog` button slots.
- Pair numeric fields (`Units (U)`, `Carbs (g)`) side-by-side in a `Row` with `spacedBy(8.dp)` and `KeyboardType.Decimal`.

---

## 5. Pre-Push UI & Lint Hygiene
- Avoid hardcoded user-facing strings in composables; always use `stringResource(R.string.*)` with EN + ES entries.
- Provide `contentDescription` on standalone interactive `Icon`s (use `null` only for decorative icons paired with visible text).
- Check `./gradlew lintDebug` before pushing to catch Compose modifier, accessibility, or resource-formatting warnings early.
