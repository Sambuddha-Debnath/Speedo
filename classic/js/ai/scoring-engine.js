import { featureVector } from './data-processor.js';

export const SCORE_VERSION = 2;
const clamp = (n, min = 0, max = 100) => Math.max(min, Math.min(max, n));
// Points available per component (the UI shows these). Components that cannot be assessed are null and the total is rescaled.
export const MAX_POINTS = { speedDiscipline: 35, braking: 25, acceleration: 20, cornering: 10, consistency: 10 };
// Severity-weighted events per 100 km at which a component keeps about 37% of its points (engineering starting values, tuned on the synthetic driver test).
const SCALE = { braking: 50, acceleration: 50, cornering: 80 };
const RMS_FREE = 0.35, RMS_ZERO = 1.75;           // m/s² RMS acceleration (moving) for full / zero consistency points
const OVER_SHARE_ZERO = 0.25;                      // share of limit-known moving time above the limit at which speed points reach zero
const MIN_LIMIT_COVERAGE = 0.5;                    // below this the speed component is "not assessed"

export function calculateScore(samples, events) {
  const valid = samples.filter(s => s.quality.gpsValid && s.quality.speedValid);
  const coverage = samples.length ? valid.length / samples.length : 0;
  if (valid.length < 30 || coverage < 0.6) return { version: SCORE_VERSION, score: null, label: 'Insufficient data', coverage: Math.round(coverage * 100), components: null, reason: 'At least 30 reliable samples and 60% valid data coverage are required.' };

  const features = featureVector(samples);
  const distance = estimateDistance(valid);
  const km = Math.max(1, distance / 1000);
  let movingSeconds = 0, knownSeconds = 0, overSeconds = 0, movingSamples = 0;
  const accelerations = [];
  for (let i = 1; i < samples.length; i++) {
    const f = features[i], s = samples[i], dt = f.dt;
    if (!f.valid || !(dt > 0) || dt > 5 || (f.gpsAccuracyM ?? 99) > 40) continue;
    if ((s.vehicle.speed || 0) > 8) {
      movingSeconds += dt; movingSamples++;
      const limit = s.road.speedLimit;
      if (Number.isFinite(limit) && limit > 0) {
        knownSeconds += dt;
        if (s.vehicle.speed > limit + 5 && s.vehicle.speed > limit * 1.1) overSeconds += dt;
      }
    }
    if (f.accelerationMps2 != null && dt <= 3 && (f.filteredSpeedKmh || 0) > 15) accelerations.push(f.accelerationMps2);
  }
  const weighted = type => events.filter(e => e.eventType === type).reduce((total, e) => total + (e.severity === 'high' ? 1.5 : 1), 0) / km * 100;
  const rates = { braking: weighted('possible_harsh_braking'), acceleration: weighted('possible_harsh_acceleration'), cornering: weighted('possible_sharp_corner') };
  const limitCoverage = movingSeconds > 0 ? knownSeconds / movingSeconds : 0;
  const speedAssessed = limitCoverage >= MIN_LIMIT_COVERAGE && knownSeconds >= 60;
  const overShare = speedAssessed ? overSeconds / knownSeconds : null;
  const rms = Math.sqrt(accelerations.reduce((t, a) => t + a * a, 0) / Math.max(1, accelerations.length));
  const round1 = n => Math.round(n * 10) / 10;
  const components = {
    speedDiscipline: speedAssessed ? round1(MAX_POINTS.speedDiscipline * clamp(1 - overShare / OVER_SHARE_ZERO, 0, 1)) : null,
    braking: round1(MAX_POINTS.braking * Math.exp(-rates.braking / SCALE.braking)),
    acceleration: round1(MAX_POINTS.acceleration * Math.exp(-rates.acceleration / SCALE.acceleration)),
    cornering: round1(MAX_POINTS.cornering * Math.exp(-rates.cornering / SCALE.cornering)),
    consistency: accelerations.length >= 20 ? round1(MAX_POINTS.consistency * clamp(1 - (rms - RMS_FREE) / (RMS_ZERO - RMS_FREE), 0, 1)) : null
  };
  let earned = 0, available = 0;
  for (const [key, value] of Object.entries(components)) if (value !== null) { earned += value; available += MAX_POINTS[key]; }
  const score = Math.round(earned / available * 100);
  const distanceKm = Number((distance / 1000).toFixed(2));
  const good = coverage >= 0.85;
  return {
    version: SCORE_VERSION, score,
    label: score >= 90 ? 'Very consistent' : score >= 80 ? 'Consistent' : score >= 65 ? 'Developing' : 'Needs review',
    coverage: Math.round(coverage * 100), components, maxima: MAX_POINTS, distanceKm, movingSamples,
    eventRatePer100Km: Number((events.filter(e => ['possible_harsh_braking', 'possible_harsh_acceleration', 'possible_sharp_corner'].includes(e.eventType)).length / km * 100).toFixed(1)),
    ratesPer100Km: Object.fromEntries(Object.entries(rates).map(([k, v]) => [k, Number(v.toFixed(1))])),
    speedAssessed, limitCoverage: Number(limitCoverage.toFixed(2)), overspeedShare: overShare === null ? null : Number(overShare.toFixed(3)), accelerationRms: Number(rms.toFixed(2)),
    confidence: good && distanceKm >= 5 ? 'good' : 'limited',
    comparable: good && distanceKm >= 10 && available >= 65,
    notes: [
      ...(speedAssessed ? [] : ['Speed limits were not available for most of this trip, so speed discipline is not assessed and the other components are rescaled to 100.']),
      ...(distanceKm < 10 ? ['Trips under 10 km are scored but not used to compare drivers.'] : [])
    ],
    durationHours: Number(Math.max(1 / 3600, movingSeconds / 3600).toFixed(2))
  };
}
function distanceBetween(a, b) { const R = 6371000, p = Math.PI / 180, dLat = (b.gps.latitude - a.gps.latitude) * p, dLon = (b.gps.longitude - a.gps.longitude) * p; const h = Math.sin(dLat / 2) ** 2 + Math.cos(a.gps.latitude * p) * Math.cos(b.gps.latitude * p) * Math.sin(dLon / 2) ** 2; return 2 * R * Math.asin(Math.sqrt(h)); }
function estimateDistance(samples) { let d = 0; for (let i = 1; i < samples.length; i++) { const a = samples[i - 1], b = samples[i]; if (a.gps.latitude == null || b.gps.latitude == null || a.gps.longitude == null || b.gps.longitude == null) continue; const dt = (b.timestamp - a.timestamp) / 1000; if (dt > 0 && dt <= 5 && b.gps.accuracy <= 40) { const m = distanceBetween(a, b); if (m / dt < 70) d += m; } } return d; }
const percentile = (values, q) => { const s = [...values].sort((a, b) => a - b); return s.length ? s[Math.min(s.length - 1, Math.floor(q * s.length))] : 0; };
function standardDeviation(a) { if (a.length < 2) return 0; const m = a.reduce((x, y) => x + y, 0) / a.length; return Math.sqrt(a.reduce((x, y) => x + (y - m) ** 2, 0) / a.length); }

// Performance: GPS control-consistency (not lap time). Uses the upper tail (90th percentile) so a few rough moments count.
const J_ZERO = 4.5, LAT_ZERO = 4.5, SD_ZERO = 1.8;
const J_FLOOR = 0.7, LAT_FLOOR = 0.6;                 // GPS noise floor subtracted from the 90th percentile so clean and noisy tracks agree
export function calculateControlScore(samples) {
  const valid = samples.filter(sample => sample.quality.gpsValid && sample.quality.speedValid);
  const coverage = samples.length ? valid.length / samples.length : 0;
  if (valid.length < 30 || coverage < 0.6) return { version: SCORE_VERSION, score: null, label: 'Insufficient data', coverage: Math.round(coverage * 100), components: null, reason: 'At least 30 reliable samples and 60% valid data coverage are required.' };
  const accelerations = [], jerks = [], laterals = [];
  let previous = null;
  for (const f of featureVector(samples)) {
    if (!f.valid || f.gpsAccuracyM == null || f.gpsAccuracyM > 25 || !(f.dt > 0) || f.dt > 3) { previous = null; continue; }
    if (f.accelerationMps2 != null && (f.filteredSpeedKmh || 0) > 15) {
      accelerations.push(f.accelerationMps2);
      if (previous != null) jerks.push(Math.abs(f.accelerationMps2 - previous) / f.dt);
      previous = f.accelerationMps2;
    } else previous = null;
    if (f.lateralAccelerationMps2 != null) laterals.push(f.lateralAccelerationMps2);
  }
  const components = {}, weights = {};
  if (jerks.length >= 10) { components.longitudinalSmoothness = clamp(40 * (1 - Math.max(0, percentile(jerks, 0.9) - J_FLOOR) / J_ZERO), 0, 40); weights.longitudinalSmoothness = 0.4; }
  if (laterals.length >= 10) { components.corneringSmoothness = clamp(35 * (1 - Math.max(0, percentile(laterals, 0.9) - LAT_FLOOR) / LAT_ZERO), 0, 35); weights.corneringSmoothness = 0.35; }
  if (accelerations.length >= 20) { components.accelerationConsistency = clamp(25 * (1 - standardDeviation(accelerations) / SD_ZERO), 0, 25); weights.accelerationConsistency = 0.25; }
  const availableWeight = Object.values(weights).reduce((t, w) => t + w, 0);
  if (!availableWeight) return { version: SCORE_VERSION, score: null, label: 'Insufficient dynamics', coverage: Math.round(coverage * 100), components: null, reason: 'Reliable acceleration or heading-change samples were not available.' };
  const maxima = { longitudinalSmoothness: 40, corneringSmoothness: 35, accelerationConsistency: 25 };
  const score = Math.round(Object.entries(components).reduce((t, [k, v]) => t + v / maxima[k] * weights[k], 0) / availableWeight * 100);
  return {
    version: SCORE_VERSION, score,
    label: score >= 90 ? 'Very consistent' : score >= 80 ? 'Consistent' : score >= 65 ? 'Developing' : 'Needs review',
    coverage: Math.round(coverage * 100),
    components: Object.fromEntries(Object.entries(components).map(([k, v]) => [k, Math.round(v)])),
    confidence: coverage >= 0.85 && valid.length >= 60 ? 'good' : 'limited',
    reason: 'Estimated from GPS-derived acceleration, jerk and sideways force; this is a control-consistency score, not a race-performance result.'
  };
}
