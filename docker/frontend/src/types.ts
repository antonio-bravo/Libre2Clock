export type AutoRangeOffsetMode = 'OFF' | 'GLOBAL' | 'BY_RANGE';
export type InsulinType = 'RAPID' | 'SLOW';
export type GlucoseSourceProvider = 'LIBRE_LINK_UP' | 'DEXCOM_SHARE';
export type GlucoseUnit = 'MG_DL' | 'MMOL_L';

export interface BolusTimeProfile {
  id: string;
  name: string;
  startTime: string;
  endTime: string;
  isEnabled: boolean;
  icRatioOverride?: number | null;
  isfOverride?: number | null;
  targetGlucoseOverride?: number | null;
}

export interface FollowerInfo {
  uid: string;
  email?: string;
  displayName?: string;
  active: boolean;
  addedAt?: number;
}

export interface ShareInviteInfo {
  code: string;
  label?: string;
  patientName?: string;
  multiUse?: boolean;
  active?: boolean;
  isUsed?: boolean;
  createdAtMs?: number;
  expiresAtMs?: number | null;
}

export interface GlucoseOffsetRange {
  min: number;
  max: number | null;
  offset: number;
  percentage: number;
}

export interface GlucoseMeasurement {
  id?: string;
  FactoryTimestamp?: string;
  factoryTimestamp?: string;
  Timestamp?: string;
  timestamp?: string;
  type?: number;
  ValueInMgPerDl?: number;
  valueInMgPerDl?: number;
  TrendArrow?: number | null;
  trendArrow?: number | null;
  MeasurementColor?: number | null;
  Value?: number;
  value?: number;
  calibratedValue?: number;
  sort_epoch_ms?: number;
  epochSeconds?: number;
}

export interface CapillaryMeasurement {
  id: string;
  value: number;
  timestamp: string;
  sensorValue?: number | null;
  delta?: number | null;
  sensorSerialNumber?: string | null;
  updatedAtMs: number;
  isDeleted?: boolean;
}

export interface InsulinDose {
  id: string;
  units: number;
  timestamp: string;
  type: InsulinType;
  durationMinutes: number;
  carbs?: number | null;
  updatedAtMs: number;
  isDeleted?: boolean;
}

export interface SensorLog {
  serialNumber: string;
  startDate: string;
  expiryDate: string;
  endDate?: string | null;
  actualDaysUsed?: number | null;
  hasFailed?: boolean;
  errorCode?: string | null;
  notes?: string | null;
  updatedAtMs: number;
  isDeleted?: boolean;
}

export interface CloudSettings {
  settingsUpdatedAtMs?: number;
  glucoseOffset?: number;
  glucoseOffsetRanges?: GlucoseOffsetRange[];
  autoAdjustEnabled?: boolean;
  autoRangeOffsetMode?: AutoRangeOffsetMode;
  rapidDurationMins?: number;
  slowDurationMins?: number;
  icRuleConstant?: number;
  isfRuleConstant?: number;
  manualTdi?: number | null;
  manualIsf?: number | null;
  tdiCalculationDays?: number;
  targetGlucose?: number;
  lowGlucoseThreshold?: number;
  highGlucoseThreshold?: number;
  deductIobForBolus?: boolean;
  patientName?: string;
  glucoseUnit?: GlucoseUnit;
  bolusTimeProfiles?: BolusTimeProfile[];
}

export interface VoiceAlarmConfig {
  soundEnabled: boolean;
  ttsEnabled: boolean;
  cooldownMinutes: number;
}

export interface SosConfig {
  enabled: boolean;
  thresholdMgDl: number;
  cooldownMinutes: number;
  includeLocation: boolean;
  telegramBotToken: string;
  telegramChatId: string;
  webhookUrl: string;
}

export interface FollowedPatient {
  patientUid: string;
  patientId: string;
  patientName?: string;
  addedAt?: number;
}

export interface AgpHourBucket {
  hour: number;
  label: string;
  p5: number;
  p25: number;
  p50: number;
  p75: number;
  p95: number;
  avgGlucose: number | null;
  avgRapidU: number;
  totalRapidU: number;
  avgSlowU: number;
  totalSlowU: number;
  avgRapidIob: number;
  avgSlowIob: number;
  avgSlowRateU: number;
  avgTotalIob: number;
  avgCarbsG: number;
  totalCarbsG: number;
  count: number;
}

export interface AgpCurvePoint {
  slot: number;
  minuteOfDay: number;
  label: string;
  p5: number | null;
  p25: number | null;
  p50: number | null;
  p75: number | null;
  p95: number | null;
  avgGlucose: number | null;
  avgRapidU: number;
  totalRapidU: number;
  avgRapidIob: number;
  avgCarbsG: number;
}

export type ReportLayout = 'SNAPSHOT' | 'DAILY_LOG' | 'FULL' | 'AGP_COMPLETE';

export interface GlycemicEpisodesSummary {
  hypoLevel1Count: number;
  hypoLevel1AvgMinutes: number;
  hypoLevel2Count: number;
  hypoLevel2AvgMinutes: number;
  hyperCount: number;
  hyperAvgMinutes: number;
  hyperSevereCount: number;
  mostFrequentHypoHour: number | null;
}

export interface DailyReportRow {
  date: string;
  avgCal: number;
  avgRaw: number;
  minCal: number;
  maxCal: number;
  minRaw: number;
  maxRaw: number;
  tirPct: number;
  tbrPct: number;
  tarPct: number;
  cvPct: number;
  readingsCount: number;
  rapidUnits: number;
  slowUnits: number;
  totalInsulin: number;
  carbsGrams: number;
}

export interface InsulinAnalysisMetrics {
  mealRapidUnits: number;
  correctionRapidUnits: number;
  mealRapidPct: number;
  correctionRapidPct: number;
  correctionDosesCount: number;
  correctionDosesPerDay: number;
  mealDosesCount: number;
  mealDosesPerDay: number;
  outOfRangeDaysWithCorrections: Array<{
    date: string;
    correctionCount: number;
    maxGlucose: number;
    tirPct: number;
  }>;
  clinicalDoseInsight: string;
}

export interface ReportMetrics {
  avgGlucose: number;
  gmi: number;
  gmiMmolMol: number;
  cv: number;
  stdDev: number;
  activeSensorPercent: number;
  tir: number;
  tarHigh: number;
  tarVHigh: number;
  tbrLow: number;
  tbrVLow: number;
  tirHours: number;
  tarHighHours: number;
  tarVHighHours: number;
  tbrLowHours: number;
  tbrVLowHours: number;
  avgTdi: number;
  basalPercentage: number;
  bolusPercentage: number;
  readingsCount: number;
  dayAvg: number;
  dayTir: number;
  dayTbr: number;
  dayTar: number;
  nightAvg: number;
  nightTir: number;
  nightTbr: number;
  nightTar: number;
  gri: number;
  griZone: 'A' | 'B' | 'C' | 'D' | 'E';
  episodes: GlycemicEpisodesSummary;
  dailyRows: DailyReportRow[];
  targetsStatus: {
    isTirMet: boolean;
    isTbrMet: boolean;
    isTbrVLowMet: boolean;
    isTarMet: boolean;
    isTarVHighMet: boolean;
    isCvMet: boolean;
  };
  agpBuckets: AgpHourBucket[];
  agpCurve15m: AgpCurvePoint[];
  insulinAnalysis: InsulinAnalysisMetrics;
}
