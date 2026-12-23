# Changelog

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
## 4725fd0 (Dec 23, 2026 01:30:12)
Update changelog — github-actions[bot]
[detail](#4725fd0-details)

<details id='4725fd0-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## 05d8925 (Dec 23, 2026 01:29:54)
Update dependency lucide-react to v1.95.0 (#125)

Co-authored-by: renovate[bot] <29139614+renovate[bot]@users.noreply.github.com> — renovate[bot]
[detail](#05d8925-details)

<details id='05d8925-details'>
<summary>Changed files</summary>

- docker/frontend/package-lock.json [Modified]
</details>


---
## b0bb30c (Dec 22, 2026 00:14:36)
Update changelog — github-actions[bot]
[detail](#b0bb30c-details)

<details id='b0bb30c-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## df02698 (Dec 22, 2026 00:14:18)
Update dependency vite to v8.4.5 (#124)

Co-authored-by: renovate[bot] <29139614+renovate[bot]@users.noreply.github.com> — renovate[bot]
[detail](#df02698-details)

<details id='df02698-details'>
<summary>Changed files</summary>

- docker/frontend/package-lock.json [Modified]
</details>


---
## 43f4273 (Dec 19, 2026 14:18:13)
Update changelog — github-actions[bot]
[detail](#43f4273-details)

<details id='43f4273-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## 3545c58 (Dec 19, 2026 15:17:51)
buckets mensuales binarios con delta-encoding + ZigZag varint + GZIP en Firestore — antonio-bravo
[detail](#3545c58-details)

<details id='3545c58-details'>
<summary>Changed files</summary>

- app/src/main/java/com/tonio/libre2clock/data/sync/CloudSyncManager.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/data/sync/GlucoseBinaryCodec.kt [Deleted]
- app/src/test/java/com/tonio/libre2clock/GlucoseAndInsulinProcessorTest.kt [Modified]
- docker/frontend/src/hooks/useCloudSync.ts [Modified]
- docker/frontend/src/lib/__tests__/clinicalLogic.test.ts [Modified]
- docker/frontend/src/lib/glucoseBinaryCodec.ts [Deleted]
- docker/frontend/tsconfig.tsbuildinfo [Modified]
</details>


---
## 04ed31c (Dec 19, 2026 14:02:14)
Update changelog — github-actions[bot]
[detail](#04ed31c-details)

<details id='04ed31c-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## 3af235a (Dec 19, 2026 15:01:58)
Merge pull request #123 from antonio-bravo/renovate/jetpack-compose-and-androidx-ui

Update dependency androidx.activity:activity-compose to v1.13.1 — antonio-bravo
[detail](#3af235a-details)

<details id='3af235a-details'>
<summary>Changed files</summary>

- gradle/libs.versions.toml [Modified]
</details>


---
## f3b5abc (Dec 19, 2026 14:01:06)
Update changelog — github-actions[bot]
[detail](#f3b5abc-details)

<details id='f3b5abc-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## 8bd769d (Dec 19, 2026 15:00:48)
fix docker dashboard — antonio-bravo
[detail](#8bd769d-details)

<details id='8bd769d-details'>
<summary>Changed files</summary>

- docker/frontend/src/components/Dashboard.tsx [Modified]
</details>


---
## 0382260 (Dec 19, 2026 13:51:58)
Update changelog — github-actions[bot]
[detail](#0382260-details)

<details id='0382260-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## f41d810 (Dec 19, 2026 14:51:37)
fix docker — antonio-bravo
[detail](#f41d810-details)

<details id='f41d810-details'>
<summary>Changed files</summary>

- docker/frontend/src/App.tsx [Modified]
- docker/frontend/src/components/Dashboard.tsx [Modified]
- docker/frontend/src/lib/__tests__/clinicalLogic.test.ts [Modified]
- docker/frontend/src/lib/glucoseProcessor.ts [Modified]
</details>


---
## fa1ed0a (Dec 19, 2026 13:18:59)
Update changelog — github-actions[bot]
[detail](#fa1ed0a-details)

<details id='fa1ed0a-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## ac8379e (Dec 19, 2026 14:18:24)
alibración histórica por sensor con respaldo al promedio global — antonio-bravo
[detail](#ac8379e-details)

<details id='ac8379e-details'>
<summary>Changed files</summary>

- app/src/main/java/com/tonio/libre2clock/data/repository/GlucoseProcessor.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/report/ReportViewModel.kt [Modified]
- app/src/test/java/com/tonio/libre2clock/GlucoseAndInsulinProcessorTest.kt [Modified]
</details>


---
## e6507ea (Dec 18, 2026 22:52:47)
Update dependency androidx.activity:activity-compose to v1.13.1 — renovate[bot]
[detail](#e6507ea-details)

<details id='e6507ea-details'>
<summary>Changed files</summary>

- gradle/libs.versions.toml [Modified]
</details>


---
## 1560af1 (Dec 18, 2026 16:27:19)
Update changelog — github-actions[bot]
[detail](#1560af1-details)

<details id='1560af1-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## 7861369 (Dec 18, 2026 17:26:40)
update insulin screen high — antonio-bravo
[detail](#7861369-details)

<details id='7861369-details'>
<summary>Changed files</summary>

- .agent/skills/compose-ui-design/SKILL.md [Modified]
- DESIGN.md [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/insulin/InsulinScreen.kt [Modified]
</details>


---
## 7f490cc (Dec 18, 2026 11:04:17)
Update changelog — github-actions[bot]
[detail](#7f490cc-details)

<details id='7f490cc-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## 9933818 (Dec 18, 2026 11:04:04)
Update dependency typescript to ~7.1.0 (#122)

Co-authored-by: renovate[bot] <29139614+renovate[bot]@users.noreply.github.com> — renovate[bot]
[detail](#9933818-details)

<details id='9933818-details'>
<summary>Changed files</summary>

- docker/frontend/package-lock.json [Modified]
- docker/frontend/package.json [Modified]
</details>


---
## 46dd607 (Dec 17, 2026 18:43:54)
Update changelog — github-actions[bot]
[detail](#46dd607-details)

<details id='46dd607-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## 5295b3f (Dec 17, 2026 19:43:15)
Merge pull request #121 from antonio-bravo/renovate/ksp-monorepo

Update dependency com.google.devtools.ksp to v2.3.16 — antonio-bravo
[detail](#5295b3f-details)

<details id='5295b3f-details'>
<summary>Changed files</summary>

- gradle/libs.versions.toml [Modified]
</details>


---
## ff379fe (Dec 17, 2026 18:43:03)
Update changelog — github-actions[bot]
[detail](#ff379fe-details)

<details id='ff379fe-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## 6eb7909 (Dec 17, 2026 19:42:47)
Merge pull request #119 from antonio-bravo/renovate/lucide-monorepo

Update dependency lucide-react to v1.94.0 — antonio-bravo
[detail](#6eb7909-details)

<details id='6eb7909-details'>
<summary>Changed files</summary>

- docker/frontend/package-lock.json [Modified]
</details>


---
## 4db3af7 (Dec 17, 2026 18:41:44)
Update dependency lucide-react to v1.94.0 — renovate[bot]
[detail](#4db3af7-details)

<details id='4db3af7-details'>
<summary>Changed files</summary>

- docker/frontend/package-lock.json [Modified]
</details>


---
## bb5427a (Dec 17, 2026 18:41:19)
Update dependency com.google.devtools.ksp to v2.3.16 — renovate[bot]
[detail](#bb5427a-details)

<details id='bb5427a-details'>
<summary>Changed files</summary>

- gradle/libs.versions.toml [Modified]
</details>


---
## f3a57ef (Dec 17, 2026 18:40:48)
Update changelog — github-actions[bot]
[detail](#f3a57ef-details)

<details id='f3a57ef-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## a937179 (Dec 17, 2026 19:40:13)
refresh dependencies and update agent design and skill — antonio-bravo
[detail](#a937179-details)

<details id='a937179-details'>
<summary>Changed files</summary>

- .agent/skills/libre2clock-dev/SKILL.md [Modified]
- .github/workflows/build-release.yml [Modified]
- AGENTS.md [Modified]
- DESIGN.md [Modified]
</details>


---
## 5e52431 (Dec 17, 2026 18:30:00)
Update changelog — github-actions[bot]
[detail](#5e52431-details)

<details id='5e52431-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## 09965fd (Dec 17, 2026 19:29:23)
add increase 20% when is almost to finish + IA.md — antonio-bravo
[detail](#09965fd-details)

<details id='09965fd-details'>
<summary>Changed files</summary>

- .agent/skills/compose-ui-design/SKILL.md [Deleted]
- .agent/skills/insulin-bolus-safety/SKILL.md [Deleted]
- .agent/skills/libre2clock-dev/SKILL.md [Deleted]
- AGENTS.md [Deleted]
- DESIGN.md [Deleted]
- app/src/main/java/com/tonio/libre2clock/ui/insulin/InsulinScreen.kt [Modified]
- app/src/main/res/values-es/strings.xml [Modified]
- app/src/main/res/values/strings.xml [Modified]
</details>


---
## 1933217 (Dec 17, 2026 10:57:51)
Update changelog — github-actions[bot]
[detail](#1933217-details)

<details id='1933217-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## 22654d5 (Dec 17, 2026 10:57:22)
Update dependency androidx.core:core-ktx to v1.20.0 (#120)

Co-authored-by: renovate[bot] <29139614+renovate[bot]@users.noreply.github.com> — renovate[bot]
[detail](#22654d5-details)

<details id='22654d5-details'>
<summary>Changed files</summary>

- gradle/libs.versions.toml [Modified]
</details>


---
## eecca0b (Dec 16, 2026 18:59:00)
Update changelog — github-actions[bot]
[detail](#eecca0b-details)

<details id='eecca0b-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## f58dc45 (Dec 16, 2026 18:58:48)
Update dependency vite to v8.4.4 (#118)

Co-authored-by: renovate[bot] <29139614+renovate[bot]@users.noreply.github.com> — renovate[bot]
[detail](#f58dc45-details)

<details id='f58dc45-details'>
<summary>Changed files</summary>

- docker/frontend/package-lock.json [Modified]
</details>


---
## fc7d974 (Dec 16, 2026 00:50:58)
Update changelog — github-actions[bot]
[detail](#fc7d974-details)

<details id='fc7d974-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## 15a5f84 (Dec 16, 2026 00:50:48)
Update dependency firebase to v13.5.1 (#117)

Co-authored-by: renovate[bot] <29139614+renovate[bot]@users.noreply.github.com> — renovate[bot]
[detail](#15a5f84-details)

<details id='15a5f84-details'>
<summary>Changed files</summary>

- docker/frontend/package-lock.json [Modified]
</details>


---
## 0d77f14 (Dec 15, 2026 04:58:35)
Update changelog — github-actions[bot]
[detail](#0d77f14-details)

<details id='0d77f14-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## 9e75658 (Dec 15, 2026 04:58:24)
Update dependency @types/react to v19.3.4 (#116)

Co-authored-by: renovate[bot] <29139614+renovate[bot]@users.noreply.github.com> — renovate[bot]
[detail](#9e75658-details)

<details id='9e75658-details'>
<summary>Changed files</summary>

- docker/frontend/package-lock.json [Modified]
</details>


---
## b19d2f4 (Dec 15, 2026 00:09:46)
Update changelog — github-actions[bot]
[detail](#b19d2f4-details)

<details id='b19d2f4-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## a41f68d (Dec 15, 2026 00:09:35)
Update dependency vite to v8.4.3 (#115)

Co-authored-by: renovate[bot] <29139614+renovate[bot]@users.noreply.github.com> — renovate[bot]
[detail](#a41f68d-details)

<details id='a41f68d-details'>
<summary>Changed files</summary>

- docker/frontend/package-lock.json [Modified]
</details>


---
## bea3b82 (Dec 12, 2026 12:33:53)
Update changelog — github-actions[bot]
[detail](#bea3b82-details)

<details id='bea3b82-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## 9979761 (Dec 12, 2026 12:33:32)
Update dependency lucide-react to v1.91.0 (#114)

Co-authored-by: renovate[bot] <29139614+renovate[bot]@users.noreply.github.com> — renovate[bot]
[detail](#9979761-details)

<details id='9979761-details'>
<summary>Changed files</summary>

- docker/frontend/package-lock.json [Modified]
</details>


---
## f069d12 (Dec 12, 2026 00:44:15)
Update changelog — github-actions[bot]
[detail](#f069d12-details)

<details id='f069d12-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## 2410584 (Dec 12, 2026 00:43:57)
Update dependency firebase to v13.5.0 (#112)

Co-authored-by: renovate[bot] <29139614+renovate[bot]@users.noreply.github.com> — renovate[bot]
[detail](#2410584-details)

<details id='2410584-details'>
<summary>Changed files</summary>

- docker/frontend/package-lock.json [Modified]
</details>


---
## b45351a (Dec 11, 2026 05:12:18)
Update changelog — github-actions[bot]
[detail](#b45351a-details)

<details id='b45351a-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## a910a16 (Dec 11, 2026 05:12:05)
Update Gradle to v9.9.4 (#113)

Co-authored-by: renovate[bot] <29139614+renovate[bot]@users.noreply.github.com> — renovate[bot]
[detail](#a910a16-details)

<details id='a910a16-details'>
<summary>Changed files</summary>

- gradle/wrapper/gradle-wrapper.properties [Modified]
</details>


---
## ef41765 (Dec 10, 2026 09:00:18)
Update changelog — github-actions[bot]
[detail](#ef41765-details)

<details id='ef41765-details'>
<summary>Changed files</summary>

- CHANGELOG.md [Modified]
</details>


---
## 96f4ba1 (Dec 10, 2026 10:00:01)
add autoupdate — antonio-bravo
[detail](#96f4ba1-details)

<details id='96f4ba1-details'>
<summary>Changed files</summary>

- app/src/main/AndroidManifest.xml [Modified]
- app/src/main/java/com/tonio/libre2clock/di/AppContainer.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/components/AppUpdateDialog.kt [Deleted]
- app/src/main/java/com/tonio/libre2clock/ui/dashboard/DashboardScreen.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/dashboard/DashboardViewModel.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/settings/SettingsScreen.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/ui/settings/SettingsViewModel.kt [Modified]
- app/src/main/java/com/tonio/libre2clock/util/AppUpdateManager.kt [Deleted]
- app/src/main/res/values-es/strings.xml [Modified]
- app/src/main/res/values/strings.xml [Modified]
- app/src/main/res/xml/file_paths.xml [Modified]
- app/src/test/java/com/tonio/libre2clock/util/AppUpdateManagerTest.kt [Deleted]
</details>


---
