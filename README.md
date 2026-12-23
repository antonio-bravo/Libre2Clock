# Libre2Clock

[![Ask DeepWiki](https://img.shields.io/badge/Ask_DeepWiki-Docs-2563eb?style=flat&logo=bookstack&logoColor=white)](https://deepwiki.com/antonio-bravo/Libre2Clock)
[![GitDiagram](https://img.shields.io/badge/GitDiagram-Architecture-0ea5e9?style=flat&logo=mermaid&logoColor=white)](https://gitdiagram.com/antonio-bravo/Libre2Clock)
[![GitIngest](https://img.shields.io/badge/GitIngest-LLM_Context-10b981?style=flat&logo=markdown&logoColor=white)](https://gitingest.com/antonio-bravo/Libre2Clock)

Libre2Clock is an advanced Android application (Kotlin + Jetpack Compose) and companion Docker Web Dashboard that bridges **LibreLinkUp** and **Dexcom Share** glucose data with your smartwatch, home screen, caregivers, and clinical reports. It focuses on precision, safety, and user control—featuring dual-value `raw(calibrated)` glucose displays, `mg/dL` and `mmol/L` unit support across every screen, customizable home screen widgets, emergency SOS alerts, 4-stage insulin tracking, and AGP analytics.

The Android app and Web Dashboard are fully localized in **English** and **Spanish**.

---

## 📱 Screenshots & Visual Layouts

| Dashboard | Insulin Management | Settings & Calibration |
|:---:|:---:|:---:|
| <img width="380" alt="Dashboard" src="https://github.com/user-attachments/assets/d67c55ca-a00b-47f5-bf94-996c229af84b" /> | <img width="382" alt="Insulin Hub" src="https://github.com/user-attachments/assets/6e09c842-a53e-43e9-b46b-500142a59082" /> | <img width="380" alt="Settings" src="https://github.com/user-attachments/assets/cdf71cc1-4058-4ae0-a879-7a85626f94f4" /> |

### 🖼️ Home Screen Resizable Widget Layouts

```
┌─────────────────────────────────────────────────────────────┐
│                 EXPANDED WIDGET (4x2 / 2x2)                 │
├─────────────────────────────────────────────────────────────┤
│                         110(118) ↗                          │
│                     2026-10-17 12:34                        │
│ ─────────────────────────────────────────────────────────── │
│          Rapid: 1.5 U    Slow: 12.0 U    ISF: 45            │
└─────────────────────────────────────────────────────────────┘

┌─────────────────────────────────────────┐   ┌───────────────────┐
│        COMPACT WIDGET (2x1)             │   │  MINI TILE (1x1)  │
├─────────────────────────────────────────┤   ├───────────────────┤
│                 110 ↗                   │   │       110 ↗       │
│           2026-10-17 12:34              │   │      R: 1.5U      │
│           R:1.5U | ISF:45               │   └───────────────────┘
└─────────────────────────────────────────┘
```

---

## 🚀 Key Features

### 📊 Dashboard & Ergonomic Navigation
- **Dual-Value Display**: Shows raw sensor glucose and calibrated glucose side-by-side (`raw(calibrated)`), e.g., `110(118) mg/dL` or `6.1(6.5) mmol/L`.
- **Global `mg/dL` ↔ `mmol/L` Unit Switching**: Instant unit toggle directly in the navigation drawer header, synced across Dashboard, Trend Graph, Insulin Hub, Capillary Readings, AGP Reports, Alerts, and Calibration.
- **Interactive Trend Graph**: Zoomable, full-screen-capable chart with target range band, 30–60 min glucose projection, and point-inspection delta readout.
- **5-Tab Glycemic Summary**: Period averages, meal-time averages, 30-day hypo counts, multi-period CV%, and TIR / TBR / TAR breakdown.
- **Quick Bottom Bar & Organized Drawer**: One-tap bottom navigation for Home, Insulin, Capillary, and Reports, plus pull-to-refresh and grouped drawer sections.

### 🩸 Glucose Monitoring, Calibration & Sensor Audit
- **Multi-Source Support**: Connect seamlessly to **LibreLinkUp** or **Dexcom Share** (US & OUS regions), plus demo/simulation mode.
- **Range-Based Offsets**: Define per-range calibration rules (fixed offset + percentage) with smart auto-estimation (`OFF`, `GLOBAL`, `BY_RANGE`).
- **Dynamic Capillary Adjustment**: Automatically applies deviation from your latest fingerstick reading (within 6 hours) to current glucose.
- **Sensor Audit & Compression Low Detection**: Tracks active sensor remaining time, MARD%, Bias%, ISO 15197 (±15/15%) accuracy, and flags likely compression lows.
- **Trend Strategies**: Actionable clinical guidance by rate of change (rapidly rising/falling, 15g hypo rule, and bolus adjustment hints).

### 💉 Advanced Diabetes Calculator & Insulin Hub
- **4-Stage IOB Decay**: Realistic active insulin (Insulin On Board) decay curve for rapid-acting insulin and linear decay for slow/basal insulin.
- **Bolus Calculator & Dose Logging**:
  - Built on the **Rule of 450** (I:C Ratio) and **Rule of 1800** (ISF), with optional manual TDI/ISF overrides.
  - **Bolus Time Profiles**: Configure time-of-day overrides for I:C ratio, ISF, and target glucose.
  - Calculates suggested dosages for both `Raw` and `Calibrated` glucose values (`raw(calibrated) U`), with optional IOB deduction.
  - **Basal Expiration Warning**: Recommends a `+20%` bolus adjustment when basal insulin is within 2 hours of expiring.
  - Add, edit, and delete doses with full date and time selection.

### 📈 AGP & Clinical PDF Reports
- **4 Report Layouts**: `Snapshot`, `Daily Log`, `Full`, and `Complete AGP` across custom or preset ranges (24h, 7d, 14d, 30d, 90d).
- **Ambulatory Glucose Profile (AGP)**: Standardized 24-hour percentile curve (P5, P25, Median, P75, P95) with overlaid rapid bolus & IOB curves and Raw vs. Calibrated comparison.
- **Clinical Metrics**: Average glucose, GMI (estimated HbA1c in `%` and `mmol/mol`), GRI (Glycemia Risk Index + Zone A–E), CV%, SD, TIR/TBR/TAR, and sustained hypo/hyper episodes.
- **Day-by-Day Drilldown & Export**: Interactive 24-hour daily detail modal plus PDF and JSON report generation and sharing.

### 🧩 Home Screen Widget & Customization
- **Flexible Resizing**: Scales from a minimalist **1x1** or **2x1** tile up to an expanded **4x2** card.
- **Live Preview Studio**: Customize background opacity (**0%** transparent glass style to **100%** opaque), target range color coding, and visibility for timestamp, rapid/slow IOB, and ISF.
- **Color-Coded Trend Arrows**: Directional arrows colored by rate of change, with one-tap launch into the app.

### 🚨 Emergency SOS, Voice & Smartwatch Integration
- **Multi-Channel Hypoglycemia SOS**: Automatically alerts emergency contacts via **WhatsApp** (CallMeBot / Accessibility / `whatsapp-bot`), **Telegram Bot**, **SMS**, and **Webhooks** (IFTTT, Zapier, Make) with real-time **GPS Google Maps** link.
- **Voice (TTS) & Predictive Alarms**: Spoken glucose alerts (tap-to-speak or threshold-triggered) and 15–45 min predictive low/high alarms with snooze control (critical `< 55 mg/dL` always stays active).
- **Smartwatch & Ecosystem Sync**: Standard Android notifications for smartwatches (Galaxy Watch, Pixel Watch, Garmin, Amazfit/Zepp Life), plus **Nightscout**, **Health Connect**, and **xDrip+** local broadcast support.

### ☁️ Cloud Sync, Caregiver Sharing & Docker Web App
- **Firebase Cloud Sync**: Real-time sync of glucose history (compressed monthly binary buckets + live readings), insulin doses, capillaries, sensor logs, and settings.
- **Caregiver / Follower Mode**:
  - Generate **single-use** (atomically redeemed via Firestore transactions) or **multi-use** read-only invite codes.
  - Manage connected followers and revoke access in real time.
- **Docker Web Dashboard (`docker/`)**:
  - React + TypeScript + Tailwind frontend and Node.js/Express backend proxy (Docker & Render.com ready).
  - Full feature parity: live Dashboard, Point-in-Time 90-day Glucose & IOB lookup, Insulin logging & editing with date/time, Capillary logging, AGP Reports, Sensor Audit, Web Voice/TTS & SOS alerts, `mg/dL` ↔ `mmol/L` toggle, `ES` / `EN` language switcher, and mobile hamburger menu.
- **In-App Updates & Backup**: Built-in GitHub Releases APK update checker and JSON backup/restore.

---

## 📚 Detailed Documentation

For in-depth logic and technical details, refer to:

- [Diabetes Calculator Logic](DIABETES_CALCULATOR.md)
- [Insulin IOB Algorithm](INSULIN_IOB_ALGORITHM.md)
- [Calibration & Offset System](CALIBRATION_SYSTEM.md)
- [Software Architecture](ARCHITECTURE.md)
- [UI/UX Design System](DESIGN.md)
- [Backup & Restore Guide](BACKUP_AND_RESTORE.md)
- [Docker Web Container Guide](docker/README.md)

---

## 🛠️ Getting Started

### Android App
1. Clone the repository.
2. Open in **Android Studio** (JDK 21).
3. Sync Gradle and run on an Android 9.0+ (`minSdk 28`) device or emulator.
4. Sign in with your **LibreLinkUp** or **Dexcom** credentials (or try Demo Mode).

```bash
./gradlew assembleRelease # Release APK
./gradlew assembleDebug   # Debug APK
```

Output folders: `app/build/outputs/apk/release/` and `app/build/outputs/apk/debug/`.

### Docker Web Dashboard
```bash
cd docker
docker compose up --build
```

---

## ⚖️ Medical Disclaimer

This software is not a medical device and does not replace professional medical advice, diagnosis, or treatment. Always follow guidance from qualified healthcare professionals.

## License

**Copyright © 2025–2026 Antonio Bravo. All Rights Reserved.**

Libre2Clock is free for personal, non-commercial use. Reproduction, modification, redistribution, or any commercial use without prior written permission from the author is strictly prohibited. See [LICENSE](LICENSE) for full terms.
