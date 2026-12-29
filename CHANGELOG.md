# Changelog

## ba964cd (Dec 29, 2026 13:18:25)
remove limit and fix firestore.rules — antonio-bravo
[detail](#ba964cd-details)

<details id='ba964cd-details'>
<summary>Changed files</summary>

- app/src/main/java/com/tonio/libre2clock/data/model/OffsetModels.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/data/repository/PreferenceManager.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/data/sync/CloudSyncManager.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/components/ShareDialog.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/settings/SettingsCloudScreen.kt [Modified]
- app/src/main/res/values-es/strings.xml [Modified]
- app/src/main/res/values/strings.xml [Modified]
- docker/docker-compose.yml [Modified]
- firebase.md [Modified]
- firestore.rules [Modified]
</details>


---
## 3aed23b (Dec 26, 2026 23:53:25)
fix(reports): align AGP P5/P95, fix DailyStats min/presets/strings, and clear lint errors — antonio-bravo
[detail](#3aed23b-details)

<details id='3aed23b-details'>
<summary>Changed files</summary>

- app/src/main/java/com/tonio/libre2clock/ui/components/AppUpdateDialog.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/dashboard/DashboardMetricsModels.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/report/AgpChartComponent.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/report/ReportViewModel.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/settings/SettingsScreen.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/util/PdfReportGenerator.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/util/ReportCalculator.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/util/TimestampParser.kt [Modified]
- app/src/main/res/values-es/strings.xml [Modified]
- app/src/main/res/values/strings.xml [Modified]
</details>


---
## dedffa4 (Dec 26, 2026 23:50:14)
perf: deduplicate web Firestore writes, memoize settings/AGP, debounce backup, fix DB statement race — antonio-bravo
[detail](#dedffa4-details)

<details id='dedffa4-details'>
<summary>Changed files</summary>

- app/src/main/java/com/tonio/libre2clock/data/local/SectionCacheDatabaseHelper.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/data/repository/PreferenceManager.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/dashboard/DashboardScreen.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/dashboard/DashboardViewModel.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/report/ReportScreen.kt [Modified]
- docker/frontend/src/App.tsx [Modified]
- docker/frontend/src/components/AgpReportScreen.tsx [Modified]
- docker/frontend/src/hooks/useCloudSync.ts [Modified]
- docker/frontend/src/lib/voiceAlarm.ts [Modified]
</details>


---
## 3d34a9b (Dec 26, 2026 23:48:20)
fix(reliability): add boot receiver, harden alarms/FGS, incremental DB, and SOS checks — antonio-bravo
[detail](#3d34a9b-details)

<details id='3d34a9b-details'>
<summary>Changed files</summary>

- app/src/main/AndroidManifest.xml [Modified]
- app/src/main/java/com/tonio/libre2clock/data/local/GlucoseHistoryDatabaseHelper.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/data/repository/GlucoseRepositoryImpl.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/data/sync/CloudSyncManager.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/service/BootReceiver.kt [Deleted]
- app/src/main/java/com/tonio/libre2clock/service/GlucoseAlarmReceiver.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/service/GlucoseForegroundService.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/dashboard/DashboardScreen.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/dashboard/DashboardViewModel.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/navigation/NavGraph.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/util/EmergencyAlertDispatcher.kt [Modified]
- app/src/main/res/values-es/strings.xml [Modified]
- app/src/main/res/values/strings.xml [Modified]
</details>


---
## 96fc909 (Dec 26, 2026 23:43:43)
fix(clinical): align Android and web dosing, IOB, calibration, and stale checks — antonio-bravo
[detail](#96fc909-details)

<details id='96fc909-details'>
<summary>Changed files</summary>

- app/src/main/java/com/tonio/libre2clock/data/repository/GlucoseProcessor.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/data/repository/GlucoseRepositoryImpl.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/data/repository/InsulinProcessor.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/data/repository/PreferenceManager.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/service/GlucoseForegroundService.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/dashboard/DashboardScreen.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/dashboard/DashboardViewModel.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/insulin/InsulinScreen.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/settings/SettingsViewModel.kt [Modified]
- app/src/main/res/values-es/strings.xml [Modified]
- app/src/main/res/values/strings.xml [Modified]
- app/src/test/java/com/tonio/libre2clock/ExampleUnitTest.kt [Modified]
- app/src/test/java/com/tonio/libre2clock/GlucoseAndInsulinProcessorTest.kt [Modified]
- docker/backend/server.js [Modified]
- docker/frontend/src/App.tsx [Modified]
- docker/frontend/src/components/Dashboard.tsx [Modified]
- docker/frontend/src/components/InsulinHub.tsx [Modified]
- docker/frontend/src/components/SettingsScreen.tsx [Modified]
- docker/frontend/src/lib/__tests__/clinicalLogic.test.ts [Modified]
- docker/frontend/src/lib/glucoseProcessor.ts [Modified]
- docker/frontend/src/lib/insulinProcessor.ts [Modified]
</details>


---
## faa8c76 (Dec 26, 2026 23:36:53)
security: harden Firestore rules, proxy auth, bot webhook, and secret storage — antonio-bravo
[detail](#faa8c76-details)

<details id='faa8c76-details'>
<summary>Changed files</summary>

- app/src/main/java/com/tonio/libre2clock/data/api/DexcomService.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/data/api/LibreService.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/data/model/EmergencyModels.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/data/model/OffsetModels.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/data/model/ShareModels.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/data/repository/PreferenceManager.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/data/repository/SecretStore.kt [Deleted]
- app/src/main/java/com/tonio/libre2clock/data/repository/SecureCredentialStore.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/data/sync/CloudSyncManager.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/service/GlucoseForegroundService.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/components/ShareDialog.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/settings/SettingsCloudScreen.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/settings/SettingsEmergencyScreen.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/settings/SettingsViewModel.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/util/EmergencyAlertDispatcher.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/util/XDripBroadcastManager.kt [Modified]
- app/src/main/res/values-es/strings.xml [Modified]
- app/src/main/res/values/strings.xml [Modified]
- docker/.dockerignore [Modified]
- docker/.env.example [Modified]
- docker/README.md [Modified]
- docker/backend/package-lock.json [Modified]
- docker/backend/package.json [Modified]
- docker/backend/server.js [Modified]
- docker/frontend/src/App.tsx [Modified]
- docker/frontend/src/components/SettingsScreen.tsx [Modified]
- docker/frontend/src/hooks/useCloudSync.ts [Modified]
- docker/frontend/src/lib/glucoseApi.ts [Modified]
- firebase.md [Modified]
- firestore.rules [Deleted]
- whatsapp-bot/README.md [Modified]
- whatsapp-bot/index.js [Modified]
</details>


---
## 0cccb39 (Dec 24, 2026 10:59:42)
Update changelog — github-actions[bot]
[detail](#0cccb39-details)

<details id='0cccb39-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## 0f2df21 (Dec 24, 2026 11:59:23)
app increase syncCloud — antonio-bravo
[detail](#0f2df21-details)

<details id='0f2df21-details'>
<summary>Changed files</summary>

- app/src/main/java/com/tonio/libre2clock/data/sync/CloudSyncManager.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/service/GlucoseForegroundService.kt [Modified]
</details>


---
## 5817da6 (Dec 24, 2026 10:44:18)
Update changelog — github-actions[bot]
[detail](#5817da6-details)

<details id='5817da6-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## a453932 (Dec 24, 2026 11:43:58)
cloud sync — antonio-bravo
[detail](#a453932-details)

<details id='a453932-details'>
<summary>Changed files</summary>

- docker/frontend/src/hooks/useCloudSync.ts [Modified]
</details>


---
## 8f08292 (Dec 24, 2026 10:32:10)
Update changelog — github-actions[bot]
[detail](#8f08292-details)

<details id='8f08292-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## 10f704e (Dec 24, 2026 11:31:50)
fix sync — antonio-bravo
[detail](#10f704e-details)

<details id='10f704e-details'>
<summary>Changed files</summary>

- docker/frontend/src/hooks/useCloudSync.ts [Modified]
</details>


---
## 166e7ab (Dec 24, 2026 10:22:26)
Update changelog — github-actions[bot]
[detail](#166e7ab-details)

<details id='166e7ab-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## f3e0912 (Dec 24, 2026 11:22:05)
fix web sync — antonio-bravo
[detail](#f3e0912-details)

<details id='f3e0912-details'>
<summary>Changed files</summary>

- docker/frontend/src/hooks/useCloudSync.ts [Modified]
</details>


---
## 11ad517 (Dec 24, 2026 10:15:14)
Update changelog — github-actions[bot]
[detail](#11ad517-details)

<details id='11ad517-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## 61d5179 (Dec 24, 2026 11:14:40)
fix — antonio-bravo
[detail](#61d5179-details)

<details id='61d5179-details'>
<summary>Changed files</summary>

- docker/frontend/src/hooks/useCloudSync.ts [Modified]
- docker/frontend/src/lib/__tests__/clinicalLogic.test.ts [Modified]
- docker/frontend/src/lib/glucoseProcessor.ts [Modified]
</details>


---
## b8b1d6b (Dec 24, 2026 10:00:41)
Update changelog — github-actions[bot]
[detail](#b8b1d6b-details)

<details id='b8b1d6b-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## 819df75 (Dec 24, 2026 11:00:22)
fix web — antonio-bravo
[detail](#819df75-details)

<details id='819df75-details'>
<summary>Changed files</summary>

- docker/frontend/index.html [Modified]
- docker/frontend/src/hooks/useCloudSync.ts [Modified]
</details>


---
## 93fbd85 (Dec 24, 2026 09:55:07)
Update changelog — github-actions[bot]
[detail](#93fbd85-details)

<details id='93fbd85-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## 87a8917 (Dec 24, 2026 10:54:50)
fix sync — antonio-bravo
[detail](#87a8917-details)

<details id='87a8917-details'>
<summary>Changed files</summary>

- docker/frontend/src/hooks/useCloudSync.ts [Modified]
</details>


---
## f57b528 (Dec 24, 2026 09:49:00)
Update changelog — github-actions[bot]
[detail](#f57b528-details)

<details id='f57b528-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## 926ad26 (Dec 24, 2026 10:48:40)
actual — antonio-bravo
[detail](#926ad26-details)

<details id='926ad26-details'>
<summary>Changed files</summary>

- docker/frontend/src/hooks/useCloudSync.ts [Modified]
</details>


---
## 2ae8163 (Dec 24, 2026 09:44:36)
Update changelog — github-actions[bot]
[detail](#2ae8163-details)

<details id='2ae8163-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## e36a4f6 (Dec 24, 2026 10:44:20)
optimize cache and Sync — antonio-bravo
[detail](#e36a4f6-details)

<details id='e36a4f6-details'>
<summary>Changed files</summary>

- docker/frontend/src/hooks/useCloudSync.ts [Modified]
- docker/frontend/src/lib/historyCache.ts [Modified]
</details>


---
## f0ad2e7 (Dec 24, 2026 09:33:36)
Update changelog — github-actions[bot]
[detail](#f0ad2e7-details)

<details id='f0ad2e7-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## 17d630e (Dec 24, 2026 10:33:20)
Merge pull request #128 from antonio-bravo/renovate/vite-8.x-lockfile

Update dependency vite to v8.4.6 — antonio-bravo
[detail](#17d630e-details)

<details id='17d630e-details'>
<summary>Changed files</summary>

- docker/frontend/package-lock.json [Modified]
</details>


---
## 5ebd4bd (Dec 24, 2026 09:32:14)
Update changelog — github-actions[bot]
[detail](#5ebd4bd-details)

<details id='5ebd4bd-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## 2da80bd (Dec 24, 2026 10:31:56)
fix server.js — antonio-bravo
[detail](#2da80bd-details)

<details id='2da80bd-details'>
<summary>Changed files</summary>

- docker/backend/server.js [Modified]
</details>


---
## 1c57a2c (Dec 24, 2026 09:07:34)
Update dependency vite to v8.4.6 — renovate[bot]
[detail](#1c57a2c-details)

<details id='1c57a2c-details'>
<summary>Changed files</summary>

- docker/frontend/package-lock.json [Modified]
</details>


---
## bb403c9 (Dec 24, 2026 09:06:26)
Update changelog — github-actions[bot]
[detail](#bb403c9-details)

<details id='bb403c9-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## 9f9e4c1 (Dec 24, 2026 10:06:12)
docker front — antonio-bravo
[detail](#9f9e4c1-details)

<details id='9f9e4c1-details'>
<summary>Changed files</summary>

- docker/backend/server.js [Modified]
- docker/frontend/index.html [Modified]
- docker/frontend/src/components/Dashboard.tsx [Modified]
- docker/frontend/src/hooks/useCloudSync.ts [Modified]
- docker/frontend/src/lib/__tests__/clinicalLogic.test.ts [Modified]
- docker/frontend/src/lib/glucoseProcessor.ts [Modified]
</details>


---
## 03bf559 (Dec 23, 2026 19:06:06)
Update changelog — github-actions[bot]
[detail](#03bf559-details)

<details id='03bf559-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## 753bbd0 (Dec 23, 2026 20:05:47)
license — antonio-bravo
[detail](#753bbd0-details)

<details id='753bbd0-details'>
<summary>Changed files</summary>

- LICENSE [Deleted]
- README.md [Modified]
</details>


---
## 922a8d8 (Dec 23, 2026 19:03:09)
Update changelog — github-actions[bot]
[detail](#922a8d8-details)

<details id='922a8d8-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## 0ce2705 (Dec 23, 2026 20:02:49)
update README.md — antonio-bravo
[detail](#0ce2705-details)

<details id='0ce2705-details'>
<summary>Changed files</summary>

- README.md [Modified]
</details>


---
## 8e41705 (Dec 23, 2026 18:59:48)
Update changelog — github-actions[bot]
[detail](#8e41705-details)

<details id='8e41705-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## 4ed3403 (Dec 23, 2026 19:59:30)
add gitingest — antonio-bravo
[detail](#4ed3403-details)

<details id='4ed3403-details'>
<summary>Changed files</summary>

- README.md [Modified]
</details>


---
## 2e4af3d (Dec 23, 2026 18:47:01)
Update changelog — github-actions[bot]
[detail](#2e4af3d-details)

<details id='2e4af3d-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## e760f39 (Dec 23, 2026 19:46:44)
fix badge — antonio-bravo
[detail](#e760f39-details)

<details id='e760f39-details'>
<summary>Changed files</summary>

- README.md [Modified]
</details>


---
## ff2d534 (Dec 23, 2026 18:45:32)
Update changelog — github-actions[bot]
[detail](#ff2d534-details)

<details id='ff2d534-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## 2ac2598 (Dec 23, 2026 19:44:57)
add badge — antonio-bravo
[detail](#2ac2598-details)

<details id='2ac2598-details'>
<summary>Changed files</summary>

- README.md [Modified]
</details>


---
## 9f82537 (Dec 23, 2026 17:45:08)
Update changelog — github-actions[bot]
[detail](#9f82537-details)

<details id='9f82537-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## 00c2d37 (Dec 23, 2026 18:44:30)
fix -Xbackend-threads=0 — antonio-bravo
[detail](#00c2d37-details)

<details id='00c2d37-details'>
<summary>Changed files</summary>

- app/build.gradle.kts [Modified]
</details>


---
## a2c929a (Dec 23, 2026 17:26:59)
Update changelog — github-actions[bot]
[detail](#a2c929a-details)

<details id='a2c929a-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## 16a3710 (Dec 23, 2026 18:26:37)
Merge pull request #126 from antonio-bravo/renovate/vitejs-plugin-react-6.x-lockfile

Update dependency @vitejs/plugin-react to v6.4.0 — antonio-bravo
[detail](#16a3710-details)

<details id='16a3710-details'>
<summary>Changed files</summary>

- docker/frontend/package-lock.json [Modified]
</details>


---
## 2cccfc1 (Dec 23, 2026 18:26:28)
Merge pull request #127 from antonio-bravo/renovate/lucide-monorepo

Update dependency lucide-react to v1.96.0 — antonio-bravo
[detail](#2cccfc1-details)

<details id='2cccfc1-details'>
<summary>Changed files</summary>

- docker/frontend/package-lock.json [Modified]
</details>


---
## ba56c93 (Dec 23, 2026 16:00:54)
Update changelog — github-actions[bot]
[detail](#ba56c93-details)

<details id='ba56c93-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## f9849eb (Dec 23, 2026 17:00:34)
mg/dL mmol/L — antonio-bravo
[detail](#f9849eb-details)

<details id='f9849eb-details'>
<summary>Changed files</summary>

- app/src/main/java/com/tonio/libre2clock/ui/capillary/CapillaryScreen.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/dashboard/DashboardScreen.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/dashboard/DashboardViewModel.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/dashboard/TrendGraph.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/icons/CustomIcons.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/insulin/InsulinScreen.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/report/AgpChartComponent.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/report/ReportScreen.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/report/ReportViewModel.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/settings/SettingsAlertsScreen.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/settings/SettingsCalibrationScreen.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/settings/SettingsComponents.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/settings/SettingsEmergencyScreen.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/settings/SettingsScreen.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/util/GlucoseUnitConverter.kt [Modified]
- app/src/main/res/values-es/strings.xml [Modified]
- app/src/main/res/values/strings.xml [Modified]
- docker/frontend/src/App.tsx [Modified]
- docker/frontend/src/components/SettingsScreen.tsx [Modified]
</details>


---
## fbda812 (Dec 23, 2026 15:07:06)
Update changelog — github-actions[bot]
[detail](#fbda812-details)

<details id='fbda812-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## 06bdea5 (Dec 23, 2026 16:06:38)
docker web mg/dl and mmol — antonio-bravo
[detail](#06bdea5-details)

<details id='06bdea5-details'>
<summary>Changed files</summary>

- docker/frontend/src/App.tsx [Modified]
- docker/frontend/src/components/AgpReportScreen.tsx [Modified]
- docker/frontend/src/components/CapillaryScreen.tsx [Modified]
- docker/frontend/src/components/Dashboard.tsx [Modified]
- docker/frontend/src/components/InsulinHub.tsx [Modified]
- docker/frontend/src/components/SensorLogsScreen.tsx [Modified]
- docker/frontend/src/components/SettingsScreen.tsx [Modified]
- docker/frontend/src/hooks/useCloudSync.ts [Modified]
- docker/frontend/src/lib/__tests__/clinicalLogic.test.ts [Modified]
- docker/frontend/src/lib/dateFormat.ts [Modified]
- docker/frontend/src/lib/i18n.tsx [Deleted]
- docker/frontend/src/lib/unitConverter.ts [Modified]
- docker/frontend/src/main.tsx [Modified]
- docker/frontend/tsconfig.tsbuildinfo [Modified]
</details>


---
