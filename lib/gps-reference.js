// Continuously compares the phone's tilt with what GPS says about the road, so the car's
// pitch/roll stay correct without a manual "level ground" step and even when a trip starts on a slope.
const clamp = (x, lo, hi) => Math.max(lo, Math.min(hi, x));
const RAD = 180 / Math.PI;

export function createGpsReference(saved) {
  const state = { dP: 0, dR: 0, sg: 1, n: 0, gn: 0, gmx: 0, gmy: 0, gxy: 0, gxx: 0 };
  if (saved && Number.isFinite(saved.dP) && Number.isFinite(saved.dR) && (saved.sg === 1 || saved.sg === -1)) {
    state.dP = saved.dP; state.dR = saved.dR; state.sg = saved.sg;
    state.n = Number.isFinite(saved.n) ? saved.n : 30;
  }
  return state;
}
export function trustGpsReference(state) {            // the user declared "this ground is level"
  Object.assign(state, { dP: 0, dR: 0, sg: 1, n: 30, gn: 0, gmx: 0, gmy: 0, gxy: 0, gxx: 0 });
}
export function serialiseGpsReference(state) {
  return { dP: +state.dP.toFixed(2), dR: +state.dR.toFixed(2), sg: state.sg, n: Math.min(state.n, 999) };
}
export function applyGpsReference(state, pitch, roll) {
  return { pitch: state.sg * pitch - state.dP, roll: roll - state.dR };
}
export function isGpsReferenceConfident(state) { return state.n >= 20; }

// m: { pitch, roll (measured vs the saved reference, deg), speed (m/s), yawRate (deg/s), accel (m/s2), dt (s), gradeDeg|null }
export function updateGpsReference(state, m) {
  const steady = m.speed >= 4 && m.dt >= 0.4 && m.dt <= 3 && m.yawRate <= 3 && Math.abs(m.accel) <= 0.8;
  if (!steady) return { updated: false, flipped: false };
  if (m.speed >= 6) state.dR += 0.01 * clamp(m.roll - state.dR, -4, 4);   // straight roads: mean camber is about 0
  let flipped = false;
  if (Number.isFinite(m.gradeDeg)) {
    state.dP += (state.n < 20 ? 0.08 : 0.04) * clamp(state.sg * m.pitch - state.dP - m.gradeDeg, -4, 4);
    if (state.n < 999) state.n += 1;
    // learn which way is "nose up" from the hills themselves (online covariance of grade vs measured pitch)
    state.gn += 1;
    const dx = m.gradeDeg - state.gmx;
    state.gmx += dx / state.gn;
    // Use the sign-corrected pitch: with the raw pitch the covariance stays negative after a flip,
    // so the sign flipped back every 20 hill samples (fixed the same way in the Android app).
    const sp = state.sg * m.pitch;
    state.gmy += (sp - state.gmy) / state.gn;
    state.gxy += dx * (sp - state.gmy);
    state.gxx += dx * (m.gradeDeg - state.gmx);
    if (state.gn >= 20 && state.gxx / state.gn >= 1.2) {
      if (state.gxy / state.gxx < -0.4) { state.sg = -state.sg; state.dP = state.sg * m.pitch - m.gradeDeg; flipped = true; }
      state.gn = 0; state.gmx = state.gmy = state.gxy = state.gxx = 0;
    }
  }
  return { updated: true, flipped };
}
export const _RAD = RAD;
