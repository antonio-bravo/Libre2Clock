---
name: compose-ui-design
description: >-
  Jetpack Compose and Material 3 UI/UX guidelines for Libre2Clock. Activate when
  building or updating dialogs, bolus cards, checkboxes, or theme tokens.
---

# Libre2Clock Compose UI & UX Design

Follow `DESIGN.md` for all UI work.

## 1. Theme & Color Tokens
- Use `MaterialTheme.colorScheme.*` from `ui/theme/Theme.kt` and `Color.kt` (Teal/Cyan palette with Dynamic Color support) — never hardcode hex colors in feature screens.
- Use `primaryContainer.copy(alpha = 0.25f–0.28f)` for bolus summary headers, `errorContainer.copy(alpha = 0.25f)` + `BorderStroke(1.dp, error.copy(alpha = 0.35f))` for active basal-expiring cards, and `surfaceVariant.copy(alpha = 0.35f)` for inactive option cards.

## 2. Layout & Alignment Rules
- **Stacked Checkboxes & Keyboard-Safe Dialogs**: All stacked checkbox rows/cards (e.g., `BasalBoostCheckboxCard` and `Deduct Active Insulin`) MUST use `padding(horizontal = 8.dp)` on the `Row` and `Spacer(Modifier.width(6.dp))` between `Checkbox` and the text column so checkboxes and labels align on the exact same vertical axis. Inside clickable `Checkbox`/`RadioButton` rows in `AlertDialog`s, wrap the control in `CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified)` and keep vertical spacing compact (`4.dp`–`6.dp`) so `Cancel`/`OK` remain visible above the soft keyboard.
- **Scrollable Dialogs**: Wrap `AlertDialog` body content in `Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()))`.
- **Live Numbers**: Wrap dynamic dose readouts in `AnimatedContent(transitionSpec = { fadeIn() togetherWith fadeOut() })`.
- **No Duplication**: Extract shared UI blocks (such as `BasalBoostCheckboxCard`) rather than duplicating layouts across `BolusCalculatorCard` and `InsulinDoseDialog`.
