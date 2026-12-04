export type AutoRangeOffsetMode = 'OFF' | 'GLOBAL' | 'BY_RANGE';
export type InsulinType = 'RAPID' | 'SLOW';
export type GlucoseSourceProvider = 'LIBRE_LINK_UP' | 'DEXCOM_SHARE';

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
}

export interface SosConfig {
  enabled: boolean;
  thresholdMgDl: number;
  cooldownMinutes: number;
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
  count: number;
}

export interface ReportMetrics {
  avgGlucose: number;
  gmi: number;
  cv: number;
  stdDev: number;
  activeSensorPercent: number;
  tir: number;
  tarHigh: number;
  tarVHigh: number;
  tbrLow: number;
  tbrVLow: number;
  avgTdi: number;
  basalPercentage: number;
  bolusPercentage: number;
  readingsCount: number;
  nightAvg: number;
  nightTir: number;
  nightTbr: number;
  targetsStatus: {
    isTirMet: boolean;
    isTbrMet: boolean;
    isTbrVLowMet: boolean;
    isTarMet: boolean;
    isTarVHighMet: boolean;
    isCvMet: boolean;
  };
  agpBuckets: AgpHourBucket[];
}
