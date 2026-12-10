// Speedo Car web: features picked from driving apps around the world (Dec 2026), each one small
// and self-contained so it can be switched off or removed on its own. Pure logic only: no DOM here,
// so every piece is tested in tests/features.test.mjs.
//   costs    fuel cost and idle cost in rupees (Speedometer 55, Aximote, Efficiver)
//   sprint   0-60 and 0-100 km/h timer that finds launches by itself (Dragy, Odo)
//   breaks   take-a-break reminder after long non-stop driving (Kia, Mercedes Attention Assist, Grab)
//   week     this week's km per day, totals and records (Odo, Aximote recaps)

export const FEATURE_DEFAULTS = {
  fuelPrice: 103,      // ₹ per litre of petrol (Bengaluru, Dec 2026)
  kmpl: 19,            // the car's real-world mileage, km per litre (Tata Tiago petrol)
  idleLph: 0.6,        // litres an idling small petrol engine burns per hour
  breakMin: 120,       // remind to take a break after this many minutes of non-stop driving
  breakOn: true,
  sprintOn: true,
};

// ---------- Costs ----------
/** Idle minutes of a saved drive: time stopped with the drive running. */
export const idleMin = (t) => Math.max(0, (t.totalMin || 0) - (t.movingMin || 0));
/** Fuel used and its cost for a list of saved drives (or one drive). */
export function fuelCost(list, s) {
  const arr = Array.isArray(list) ? list : [list];
  const kmpl = Math.max(1, +s.kmpl || FEATURE_DEFAULTS.kmpl), price = Math.max(0, +s.fuelPrice || 0), lph = Math.max(0, +s.idleLph || 0);
  let litres = 0, idleL = 0;
  for (const t of arr) { litres += (t.distanceKm || 0) / kmpl; idleL += idleMin(t) / 60 * lph; }
  const total = litres + idleL;
  return { litres: total, rupees: total * price, idleRupees: idleL * price, idleMin: arr.reduce((a, t) => a + idleMin(t), 0), co2Kg: total * 2.31 };
}
export const rupees = (v) => (v == null ? '–' : '₹' + (v >= 1000 ? Math.round(v).toLocaleString('en-IN') : v >= 100 ? Math.round(v) : v.toFixed(0)));

// ---------- 0-100 km/h timer ----------
// Arms after 1 s standing still. The clock starts at the last fix before the car moved off
// and stops at 60 and 100 km/h, each time found between two fixes. A run is dropped if the car slows
// by more than 4 km/h on the way or takes longer than 40 s.
export function makeSprint() {
  const st = { armed: false, stillSince: 0, run: null, prev: null };
  const cross = (a, b, v) => a.t + (b.t - a.t) * ((v - a.v) / ((b.v - a.v) || 1));
  return {
    /** Feed one fix ({ time, speedKmh }). Returns a finished run { t60, t100, at } once it reaches 100, else null. */
    feed(time, kmh) {
      const v = Math.max(0, kmh || 0), cur = { t: time, v }, prev = st.prev;
      st.prev = cur;
      let done = null;
      if (v <= 1.5) {
        if (st.run && st.run.t60 != null) done = this.close(st.run); // stopped after 60: keep the 0-60
        st.run = null;
        if (!st.stillSince) st.stillSince = time;
        if (time - st.stillSince >= 1000) st.armed = true;
        return done;
      }
      st.stillSince = 0;
      if (!st.run) {
        if (!st.armed || !prev) return null;
        st.armed = false;
        // The last fix at a stop is the start: the car left 0 somewhere after it, so this never flatters.
        st.run = { t0: prev.t, max: v, t60: null, t100: null };
      }
      const r = st.run;
      if (v < r.max - 4 || time - r.t0 > 40000) { const keep = r.t60 != null ? this.close(r) : null; st.run = null; return keep; }
      if (prev && r.t60 == null && prev.v < 60 && v >= 60) r.t60 = (cross(prev, cur, 60) - r.t0) / 1000;
      if (prev && r.t100 == null && prev.v < 100 && v >= 100) { r.t100 = (cross(prev, cur, 100) - r.t0) / 1000; st.run = null; return this.close(r); }
      r.max = Math.max(r.max, v);
      return null;
    },
    close(r) { return r.t60 == null ? null : { t60: +r.t60.toFixed(1), t100: r.t100 != null ? +r.t100.toFixed(1) : null, at: r.t0 }; },
    reset() { st.armed = false; st.stillSince = 0; st.run = null; st.prev = null; },
  };
}
/** Best 0-60 and 0-100 times from a list of runs. */
export function bestSprint(runs) {
  const b60 = runs.filter((r) => r.t60 != null).map((r) => r.t60), b100 = runs.filter((r) => r.t100 != null).map((r) => r.t100);
  return { t60: b60.length ? Math.min(...b60) : null, t100: b100.length ? Math.min(...b100) : null };
}

// ---------- Take a break ----------
// Counts driving time; a stop of 15 min or more resets it. Once over the limit it asks once,
// then again every 30 min.
export function makeBreaks() {
  const st = { since: null, stopAt: null, nextAsk: 0 };
  return {
    /** Returns { due, drivenMin, ask } where ask is true at the moment a reminder should be spoken. */
    feed(time, kmh, limitMin = FEATURE_DEFAULTS.breakMin) {
      const moving = (kmh || 0) >= 5;
      if (moving) {
        if (st.stopAt != null && time - st.stopAt >= 15 * 60000) { st.since = null; st.nextAsk = 0; }
        st.stopAt = null;
        if (st.since == null) st.since = time;
      } else if (st.since != null && st.stopAt == null) st.stopAt = time;
      if (st.since != null && st.stopAt != null && time - st.stopAt >= 15 * 60000) { st.since = null; st.nextAsk = 0; }
      const drivenMin = st.since != null ? ((st.stopAt ?? time) - st.since) / 60000 : 0;
      const due = drivenMin >= limitMin;
      let ask = false;
      if (due && moving && time >= st.nextAsk) { ask = true; st.nextAsk = time + 30 * 60000; }
      return { due, drivenMin, ask };
    },
    reset() { st.since = null; st.stopAt = null; st.nextAsk = 0; },
  };
}

// ---------- This week and records ----------
const DAY = 86400000;
export function startOfDay(ms) { const d = new Date(ms); d.setHours(0, 0, 0, 0); return d.getTime(); }
/** Monday-first week containing `now`: km per day, totals, distance-weighted score. */
export function weekStats(trips, now, s) {
  const today = startOfDay(now), dow = (new Date(today).getDay() + 6) % 7, from = today - dow * DAY;
  const days = [...Array(7)].map((_, i) => ({ start: from + i * DAY, km: 0, drives: 0, future: i > dow }));
  const list = trips.filter((t) => t.start >= from && t.start < from + 7 * DAY);
  for (const t of list) { const i = Math.floor((startOfDay(t.start) - from) / DAY); if (days[i]) { days[i].km += t.distanceKm || 0; days[i].drives++; } }
  const scored = list.filter((t) => t.score >= 0), sk = scored.reduce((a, t) => a + t.distanceKm, 0);
  return {
    from, days, drives: list.length,
    km: list.reduce((a, t) => a + (t.distanceKm || 0), 0),
    min: list.reduce((a, t) => a + (t.totalMin || 0), 0),
    score: sk ? Math.round(scored.reduce((a, t) => a + t.score * t.distanceKm, 0) / sk) : null,
    cost: fuelCost(list, s),
  };
}
/** Personal bests over every saved drive plus the 0-100 runs. */
export function records(trips, runs) {
  const by = (f) => trips.reduce((best, t) => (f(t) != null && (!best || f(t) > f(best)) ? t : best), null);
  const top = by((t) => t.topKmh), long = by((t) => t.distanceKm), score = by((t) => (t.score >= 0 && t.distanceKm >= 2 ? t.score : null));
  return { top, long, score, sprint: bestSprint(runs || []) };
}

/** Apple Maps link for a spot (opens Maps on iPhone, the web map elsewhere). */
export const mapsLink = (p, label = 'Speedo') => `https://maps.apple.com/?ll=${p.lat.toFixed(6)},${p.lon.toFixed(6)}&q=${encodeURIComponent(label)}`;
/** Spoken summary when a drive is saved. */
export function driveSummary(rec, s) {
  const c = fuelCost(rec, s);
  const kmTxt = rec.distanceKm >= 10 ? Math.round(rec.distanceKm) : rec.distanceKm.toFixed(1);
  return `Drive saved. ${kmTxt} kilometres in ${Math.max(1, Math.round(rec.totalMin))} minutes.${rec.score >= 0 ? ` Score ${Math.round(rec.score)}.` : ''} Fuel about ${Math.max(1, Math.round(c.rupees))} rupees.`;
}
