const finite = value => {
  if (value === null || value === undefined || value === '') return null;
  const number = Number(value);
  return Number.isFinite(number) ? number : null;
};
export function normaliseSample(raw) {
  const gps = raw.gps || {};
  const vehicle = raw.vehicle || {};
  const motion = raw.motion || {};
  const road = raw.road || {};
  const quality = raw.quality || {};
  const latitude = finite(gps.latitude);
  const longitude = finite(gps.longitude);
  const accuracy = finite(gps.accuracy);
  const speed = finite(vehicle.speed);
  return {
    timestamp: finite(raw.timestamp) ?? Date.now(),
    gps: { latitude, longitude, accuracy },
    vehicle: { speed, heading: finite(vehicle.heading), altitude: finite(vehicle.altitude), gradient: finite(vehicle.gradient) },
    motion: { pitch: finite(motion.pitch), roll: finite(motion.roll), accelerationX: finite(motion.accelerationX), accelerationY: finite(motion.accelerationY), accelerationZ: finite(motion.accelerationZ) },
    road: { speedLimit: finite(road.speedLimit), speedLimitSource: road.speedLimitSource || null },
    quality: {
      gpsValid: quality.gpsValid !== false
        && latitude !== null && latitude >= -90 && latitude <= 90
        && longitude !== null && longitude >= -180 && longitude <= 180
        && accuracy !== null && accuracy >= 0 && accuracy <= 40,
      speedValid: quality.speedValid !== false && speed !== null && speed >= 0 && speed <= 250,
      motionValid: quality.motionValid === true
    }
  };
}
const angleDiff = (a, b) => Math.abs(((a - b + 540) % 360) - 180);
const median3 = (a, b, c) => [a, b, c].sort((x, y) => x - y)[1];
export function featureVector(samples) {
  // Median-of-3 on speed removes one-sample GPS glitches but keeps real braking and acceleration (which last several samples).
  const filtered = samples.map((s, i) => {
    const p = samples[i - 1], n = samples[i + 1];
    if (p && n && s.quality.speedValid && p.quality.speedValid && n.quality.speedValid
      && s.timestamp - p.timestamp > 0 && s.timestamp - p.timestamp <= 3000 && n.timestamp - s.timestamp > 0 && n.timestamp - s.timestamp <= 3000) {
      return median3(p.vehicle.speed, s.vehicle.speed, n.vehicle.speed);
    }
    return s.vehicle.speed;
  });
  return samples.map((s, i) => {
    const p = samples[i-1]; const dt = p ? (s.timestamp-p.timestamp)/1000 : null;
    const accel = p && dt > 0 && dt <= 3 && p.quality.speedValid && s.quality.speedValid ? ((filtered[i]-filtered[i-1])/3.6)/dt : null;
    const headingDelta = p && dt > 0 && dt <= 5 && p.vehicle.heading != null && s.vehicle.heading != null ? angleDiff(s.vehicle.heading, p.vehicle.heading) : null;
    // Sideways acceleration = speed x turn rate, measured over ~2 s so GPS heading noise averages out
    const q = samples[i-2]; const span = q ? (s.timestamp-q.timestamp)/1000 : null;
    const lateral = q && span > 0 && span <= 4.5 && s.quality.speedValid && q.quality.speedValid
      && s.vehicle.heading != null && q.vehicle.heading != null && filtered[i] >= 15 && filtered[i-2] >= 15
      ? (filtered[i]/3.6) * (angleDiff(s.vehicle.heading, q.vehicle.heading) * Math.PI / 180) / span : null;
    return { timestamp:s.timestamp, speedKmh:s.vehicle.speed, filteredSpeedKmh:filtered[i], accelerationMps2:accel, headingDeltaDeg:headingDelta, lateralAccelerationMps2:lateral, gpsAccuracyM:s.gps.accuracy, speedLimitKmh:s.road.speedLimit, valid:s.quality.gpsValid && s.quality.speedValid, dt };
  });
}
