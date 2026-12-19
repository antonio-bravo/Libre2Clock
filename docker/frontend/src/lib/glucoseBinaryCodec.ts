import { GlucoseMeasurement } from '../types';
import { getMeasurementEpochMs, getRawGlucoseValue, getTrendArrowNumber } from './glucoseProcessor';

const MAGIC = [0x4c, 0x32, 0x43, 0x31]; // "L2C1"

export function monthKeyUtc(epochMs: number): string {
  const d = new Date(epochMs);
  const y = d.getUTCFullYear();
  const m = String(d.getUTCMonth() + 1).padStart(2, '0');
  return `${y}-${m}`;
}

export function recentMonthKeysUtc(nowMs: number = Date.now(), days: number = 90): string[] {
  const start = new Date(nowMs - days * 86_400_000);
  let y = start.getUTCFullYear();
  let m = start.getUTCMonth();
  const endD = new Date(nowMs);
  const endY = endD.getUTCFullYear();
  const endM = endD.getUTCMonth();

  const keys: string[] = [];
  while (y < endY || (y === endY && m <= endM)) {
    keys.push(`${y}-${String(m + 1).padStart(2, '0')}`);
    m++;
    if (m > 11) {
      m = 0;
      y++;
    }
  }
  return keys;
}

function writeUnsignedVarint(out: number[], value: number) {
  let v = Math.floor(value);
  while (v >= 0x80) {
    out.push((v & 0x7f) | 0x80);
    v = Math.floor(v / 128);
  }
  out.push(v & 0x7f);
}

function writeSignedVarint(out: number[], value: number) {
  const v = Math.trunc(value);
  const zigZag = v >= 0 ? v * 2 : -v * 2 - 1;
  writeUnsignedVarint(out, zigZag);
}

function readUnsignedVarint(buf: Uint8Array, pos: { i: number }): number {
  let result = 0;
  let factor = 1;
  while (pos.i < buf.length) {
    const b = buf[pos.i++];
    result += (b & 0x7f) * factor;
    if ((b & 0x80) === 0) return result;
    factor *= 128;
  }
  return result;
}

function readSignedVarint(buf: Uint8Array, pos: { i: number }): number {
  const zz = readUnsignedVarint(buf, pos);
  return zz % 2 === 0 ? zz / 2 : -((zz + 1) / 2);
}

async function gzipCompress(bytes: Uint8Array): Promise<Uint8Array> {
  const stream = new Blob([bytes.slice()]).stream().pipeThrough(new CompressionStream('gzip'));
  return new Uint8Array(await new Response(stream).arrayBuffer());
}

async function gzipDecompress(bytes: Uint8Array): Promise<Uint8Array> {
  const stream = new Blob([bytes.slice()]).stream().pipeThrough(new DecompressionStream('gzip'));
  return new Uint8Array(await new Response(stream).arrayBuffer());
}

export async function encodeGlucoseBucket(measurements: GlucoseMeasurement[]): Promise<Uint8Array> {
  const dedup = new Map<number, { raw: number; arrow: number }>();
  for (const m of measurements) {
    const ms = getMeasurementEpochMs(m);
    const raw = getRawGlucoseValue(m);
    if (ms <= 0 || raw <= 0) continue;
    const sec = Math.floor(ms / 1000);
    const arrow = Math.max(0, Math.min(255, getTrendArrowNumber(m)));
    dedup.set(sec, { raw: Math.round(raw), arrow });
  }

  const sorted = Array.from(dedup.entries()).sort((a, b) => a[0] - b[0]);
  const out: number[] = [...MAGIC];
  writeUnsignedVarint(out, sorted.length);

  let prevSec = 0;
  let prevVal = 0;
  for (const [sec, item] of sorted) {
    writeSignedVarint(out, sec - prevSec);
    writeSignedVarint(out, item.raw - prevVal);
    out.push(item.arrow);
    prevSec = sec;
    prevVal = item.raw;
  }

  return gzipCompress(new Uint8Array(out));
}

export async function decodeGlucoseBucket(gzipped: Uint8Array): Promise<GlucoseMeasurement[]> {
  if (!gzipped || gzipped.length === 0) return [];
  const data = await gzipDecompress(gzipped);
  if (data.length < 5) return [];
  for (let i = 0; i < MAGIC.length; i++) {
    if (data[i] !== MAGIC[i]) return [];
  }

  const pos = { i: 4 };
  const count = Math.max(0, Math.floor(readUnsignedVarint(data, pos)));
  const result: GlucoseMeasurement[] = [];

  let prevSec = 0;
  let prevVal = 0;
  for (let i = 0; i < count && pos.i < data.length; i++) {
    const sec = prevSec + readSignedVarint(data, pos);
    const rawVal = prevVal + readSignedVarint(data, pos);
    const arrow = pos.i < data.length ? data[pos.i++] : 3;
    prevSec = sec;
    prevVal = rawVal;

    const ms = sec * 1000;
    const isoUtc = new Date(ms).toISOString();
    result.push({
      id: `${sec}-${rawVal}`,
      FactoryTimestamp: isoUtc,
      Timestamp: isoUtc,
      ValueInMgPerDl: rawVal,
      Value: rawVal,
      calibratedValue: rawVal,
      TrendArrow: arrow,
      sort_epoch_ms: ms
    });
  }
  return result;
}
