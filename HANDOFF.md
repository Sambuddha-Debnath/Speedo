# SPEEDO — handoff for a new context window

Written at the end of a long chat. Everything a fresh context needs is here or in the files listed under "Artifacts". Read sections 0, 1, 2 and 9 first, then use the prompt in section 13.

---

## 0. Which zip do I need? (important)

- **The 5 files (`index.html`, `sw.js`, `manifest.json`, `icon-192.png`, `icon-512.png`) are NOT enough.** That is only the app shell. The running app also loads 7 CSS files, 17 JavaScript modules and 1 web worker (25 files in all, listed by `depcheck`: `css/{analytics,dashboard,main,map,places,responsive,tilt-cars}.css`, `js/main.js`, `js/ai/*` (8), `js/logs/upload-filter.js`, `js/maps/map-screen.js`, `js/places/places.js`, `js/reports/github-upload.js`, `js/storage/{database,trip-store}.js`, `js/tilt/{gps-reference,tilt-reference}.js`, `workers/analytics-worker.js`). With only 5 files the app breaks.
- The **full repo is 43 files**: the 25 above, the 5 root files, plus optional/non-runtime files (`README*.md`, `Further modification.txt`, `package.json`, `docs/` (2), `tests/` (1), `ml/` (3), `models/` (1), `vendor/` (1)).
- **To start a new chat from nothing, attach `speedo-v12-full-repo.zip`.** To update GitHub where the repo already exists, the 14-file `speedo-v12-branch-files.zip` is enough because the other 29 files are unchanged.

## 1. State in one paragraph

Sambuddha's speedometer/GPS PWA is hosted from the GitHub repo `Sambuddha-Debnath/Speedo` (public). **The newest app lives on the branch `speedo-ai-v10`** (labelled v11 before this work; a multi-file build with an AI/analytics layer, maps, places, a tilt module and its own docs). The branch `main` is an older single-file build (v9) and is **not** the latest. In this chat I (1) built v3 to v9.1 of the single-file app on `main`, then (2) discovered the real app is on `speedo-ai-v10` and ported the new work there as **v12**: car line-diagram pitch/roll with an exaggerated demo, tilt that continuously references GPS (and works when a trip starts on a slope), a centered portrait bar, and a reworked, validated driver-scoring engine with per-driver comparison. v12 is **built and tested but not yet uploaded to GitHub**; the user must upload it (section 9).

## 2. Facts to trust (verified, not assumed)

| Fact | Evidence |
|---|---|
| Repo has two branches: `main` (v9, single file) and `speedo-ai-v10` (v11, multi-file, latest commit "v12 req and 11 bug fix") | `git clone`, `git branch -r` |
| The uploaded `index_1.html` the user attached equals `main` v9, **not** the AI branch | byte compare |
| The AI branch README is `README-SPEEDO-AI.md`; the feature/test map is `docs/FEATURES-AND-TESTING.md`; requirements list is `Further modification.txt` | file reads |
| Branch's own unit tests: 22/22 passed before my changes; **31/31 pass after** | headless run of `tests/analytics-tests.html` |
| The "AI driver rating" the user mentioned exists **only on `speedo-ai-v10`** (`js/ai/*`), and it is rule-based, not machine learning (ML is an optional separate phase in `ml/`) | code read |
| Which branch GitHub Pages serves is **unknown** (GitHub API was rate-limited; sandbox cannot reach github.io) | — |
| The sandbox cannot reach overpass-api.de, github.io, or any Google/map tile host; all network services were mocked in tests | tool limits |

## 3. The user and their constraints

- Sambuddha, Bengaluru; QA/automation background (Python, TestComplete). Drives a Tata Tiago.
- iPhone with **Chrome** (WebKit engine). No Mac, so no native iOS app, no Xcode, no CarPlay SDK.
- Edits by uploading files through the **GitHub website on a laptop**. Wants **short numbered steps**, not long instructions.
- GitHub Pages = static hosting only (no server-side code). Any Python must run elsewhere (laptop scripts or an optional hosted service).
- Wants the header version label bumped every release and an exact list of changed files.
- Wants testing in a headless browser (iPhone viewports, portrait + landscape, mocked geolocation) before delivery, and an honest list of what could not be tested.
- Style: minimal, car-dash look (Tesla / Chinese car apps). Earlier asked for off-white theme with black text and red for extreme conditions only.
- Privacy rule agreed earlier: debug logs go to the **public** repo with coordinates blurred; saved places and routes stay on the phone.
- Roadmap decisions the user made in other chats (from memory): host from GitHub only; hybrid file split with a Python analysis package run on the laptop; battery-in-trips dropped; live map in a separate tab; one-tap save-coordinates button with spots grouped by day and a Places tab.

## 4. Version history (what exists where)

| Version | Where | What |
|---|---|---|
| v3–v7 | `main` (single file, built in this chat) | dark car-dash UI, landscape-first; IndexedDB debug logs + Debug screen; heading fix; pitch/roll car diagrams; elevation background; GitHub log upload (Contents API, fine-grained token, `logs` branch); OSM speed limits + camera alerts via Overpass |
| v8–v9 | `main` (built in other chats) | bubble-level tilt, invert/mount settings, off-white theme, altimeter behind translucent speedometer |
| v9.1 | `main` base, **superseded** | my single-file patch (car diagrams, GPS-referenced tilt, driver score). Kept for reference in `legacy-main-v9.1/`. **Do not upload it**, it targets the wrong branch |
| v10–v11 | `speedo-ai-v10` (other chats) | multi-file build: AI analytics, driver profile, maps, places, trip store, workers, ML scaffolding |
| **v12** | `speedo-ai-v10` (this chat's final deliverable) | see section 6 |

## 5. What the user asked in the final request, and status

| # | Request | Status |
|---|---|---|
| 1 | Test all features (README) | **Partly done.** Automated: 31/31 unit tests, 10/10 tilt end-to-end, 6/6 analytics end-to-end, layout/overflow checks in portrait/landscape, no JS errors on load. **Not done:** the manual checklist in `docs/FEATURES-AND-TESTING.md` for Map, Places, import/export, GitHub report upload, ML, replay. |
| 2 | Bring back the car line-diagram roll/pitch, exaggerate the animation to demo it | **Done.** Two car drawings (side view = pitch, rear view = roll), 2.2x visual exaggeration, plus Settings → "Tilt demo" (14 s sweep, no sensor needed) |
| 3 | Compare phone position to GPS constantly; show tilt even if the trip starts on a slope | **Done.** New `js/tilt/gps-reference.js` (section 6a) |
| 4 | Works in portrait | **Done for the dashboard** (bar centered, car tiles laid out). Trips screen portrait checked, not redesigned |
| 5 | Rework the driver-rating feature so data is clean enough to compare drivers | **Done** (section 6b), validated on synthetic drivers only |
| 6 | The app should be enough to remove CarPlay / the car's dash | **Not possible as stated.** See section 8 |

## 6. What changed in v12 (14 files; all under `speedo-v12-branch-files/`)

### 6a. Tilt (pitch/roll)
- **New** `js/tilt/gps-reference.js` (pure functions, unit-tested): keeps a pitch offset and roll offset and updates them from GPS only during straight, steady driving (speed ≥ 4 m/s, turn rate ≤ 3°/s, |accel| ≤ 0.8 m/s²).
  - Pitch is compared with the road grade from smoothed GPS altitude (`E.gr` in `main.js`); learns faster (gain 0.08) until 20 qualifying fixes, then 0.04.
  - Roll is pulled toward the long-run mean on straights (gain 0.01), assuming average camber is about 0.
  - **Sign learning:** online covariance of grade vs measured pitch; if the slope is below −0.4 after 20+ samples with enough hills, it flips pitch direction automatically (fixes the earlier "nose dips but shows nose-up" problem on mounts with unknown orientation).
- `js/main.js` tilt block rewritten: no manual level step required. First use auto-sets a reference from the current gravity ("· est." shown until 20 GPS-qualified fixes). The saved reference and offsets persist in `localStorage['speedo.tilt']` as `{cal, gps:{dP,dR,sg,n}}`, so **a trip that starts on a slope shows correct absolute pitch/roll immediately**. Tapping the Tilt tile still means "this ground is level" (trusted calibration), as the docs describe.
- `index.html`: bubble level replaced by the two car diagrams; Settings gets "Tilt demo" and a "Driver" name field. `css/tilt-cars.css` (new) styles them. `css/main.css`: bottom bar grid fixed (it declared 5 columns for 4 buttons, which left-aligned the bar in portrait).
- Bar fix verified: portrait buttons now span x = 8 to 382 on a 390 px screen; landscape unchanged (82 to 762 on 844 px).

### 6b. Driver scoring (engine v2, `SCORE_VERSION = 2`)
Why it was rebuilt, measured on synthetic drivers (smooth / typical / aggressive) with the **old** engine: Performance scored them 98 / 97 / 94 (no discrimination); a smooth driver got **32 false "sharp corner" events** (any 20° heading change flagged); with no speed-limit data every driver got **35 free points**; GPS noise shifted scores by up to 5.

What changed:
- `js/ai/data-processor.js` `featureVector`: median-of-3 speed filter (removes one-sample GPS glitches, keeps real braking); new `lateralAccelerationMps2` = speed × turn rate over about 2 s.
- `js/ai/event-detector.js`: corners now detected by sideways force ≥ 3 m/s² (high ≥ 4.5) above 15 km/h, instead of heading change; repeat-event refractory cut from 12 s to 5 s.
- `js/ai/scoring-engine.js`: same five components and point maxima (speed 35, braking 25, acceleration 20, cornering 10, consistency 10) so the UI still works, but:
  - braking/acceleration/cornering = severity-weighted events **per 100 km** with exponential point decay (scales 50 / 50 / 80);
  - **speed discipline is `null` ("Not assessed") unless speed limits cover at least 50% of moving time**, and the total is rescaled to 100 (India's OSM coverage is very sparse);
  - consistency from RMS acceleration, not speed standard deviation (which punished normal traffic);
  - new fields: `version`, `maxima`, `ratesPer100Km`, `speedAssessed`, `confidence` (`good` needs ≥ 85% coverage and ≥ 5 km), `comparable` (≥ 10 km, ≥ 85% coverage), `notes`.
  - Performance score uses the 90th percentile of jerk and sideways force with a GPS-noise floor subtracted.
- `js/ai/ai-app.js`: old reports (older engine) are re-scored from stored samples on display (cached, original not overwritten); score breakdown shows "Not assessed" and per-100 km rates; new **Drivers** card (per-driver Safety and Performance, comparable km). A driver is ranked only after **20 km** of comparable driving; differences under 5 points are called out as normal variation.
- `js/ai/ai-manager.js` and `js/ai/trip-analysis.js`: the driver name is stored on the trip and the report. `js/main.js` sends it in every `speedo:trip-start` event. `css/analytics.css`: table styling.

Validation (synthetic, `tools/validation/`): over 12 runs per style — Safety: smooth 98.0, typical 84.4 (clean) / 83.2 (noisy), aggressive 8.3 / 10.2; Performance: 92.8 / 87.0 / 70.0 clean and 91.3 / 85.8 / 68.3 noisy. GPS noise shifts means by 2 points or less; run-to-run sd 3 or less. **Calibration constants are engineering starting values validated only on simulations; they need real, labelled drives before anyone trusts them for real decisions.**

### 6c. Service worker
`sw.js`: cache name `SPEEDO-v12.0`; added `css/tilt-cars.css` and `js/tilt/gps-reference.js` to the cached asset list (the branch's service worker is **cache-first**, so a version bump is required for updates to appear).

### 6d. Tests added to `tests/analytics-tests.html` (22 → 31)
4 for the GPS reference (slope-start convergence, ignores non-steady samples, learns inverted mount, restores/validates saved data) and 5 for driver scoring (ordering with margins on clean+noisy, no false events for smooth driving, noise ≤ 5 points, speed "not assessed" without limits, short trips not comparable).

## 7. Test evidence (final files)

- Unit page `tests/analytics-tests.html`: **31/31**.
- Tilt end-to-end (Playwright + Chrome DevTools orientation/geolocation emulation, `tools/tests/test10.py`), **10/10**: first-use auto setup reads 0 and shows "est."; nose up rotates the nose up (-21.9°), nose down rotates it down (+32.7°), lean right tilts clockwise; saved reference restored on a parked 12° slope (+12° at once); demo animates and stops; GPS reference converges from 0 to +3° on a 5% hill; inverted mount flips automatically.
- Analytics end-to-end (`tools/tests/test11.py`), **6/6**: two seeded drivers via the app's own storage/analysis modules; Drivers card shows Asha 98 / 93 and Ravi 10.5 / 70.5 with comparable km; no horizontal overflow; no JS errors in portrait and landscape.
- Earlier (on `main` v9): every feature check passed except one, which failed only because my simulated trip was too short to be saved (the app needs more than 50 m); it passed with a 25 s run.

**Not tested (needs the user's phone or network):** real GPS and altitude noise; the iOS Motion & Orientation permission prompt; real Overpass servers (CORS and rate limits unconfirmed); the iOS share sheet; the GitHub token upload against real GitHub; Map and Places screens; ML phase; service-worker update behaviour; night/day glare of the theme.

## 8. CarPlay reality check (answer to the user's last point)

A PWA cannot replace CarPlay. CarPlay and Android Auto require a native app with an Apple/Google entitlement (needs a Mac and developer account on iOS), and a web page cannot render on the car's head unit, place calls, read messages, or control other apps' media. What this app **can** be: a phone-mounted **instrument cluster** (speed, heading, tilt, elevation, trip, limits/cameras where data exists, driver scoring). Navigation, music and calls still come from the car's own unit or the phone's Maps/Music apps.
Options to offer (user must choose): (a) keep the scope as a cluster replacement and add a "Navigate" launcher that opens Apple/Google Maps by deep link (cheap); (b) add saved destinations from Places feeding that launcher; (c) a real CarPlay app = native build, out of reach without a Mac.

## 9. Steps for the user to deploy v12 (short)

1. Unzip `speedo-v12-branch-files.zip` (keeps the folders `css`, `js`, `tests` plus `index.html`, `sw.js`).
2. On GitHub, open the repo and use the branch dropdown to select **`speedo-ai-v10`** (not `main`).
3. Add file → Upload files → drag in the contents of the unzipped folder (including the `css`, `js`, `tests` folders). Choose "Commit directly to the speedo-ai-v10 branch".
4. Settings → Pages: check which branch is published. If it is `main`, either switch it to `speedo-ai-v10` or tell the assistant to produce a merge plan.
5. Open the site and hard-refresh (Ctrl+Shift+R, or reload twice on the phone). The header must read **SPEEDO v12**.
6. Open `/tests/analytics-tests.html` on the site: expect **31/31 passed**.
7. On the phone: Settings → Driver name; tap Start (allow Motion & Orientation); watch the TILT light and the "· est." tag clear after about a minute of steady driving. Drive 20+ km per driver before comparing.

## 10. Artifacts (all under `/mnt/user-data/outputs/`)

| Path | What |
|---|---|
| `HANDOFF.md` | this document |
| **`speedo-v12-full-repo.zip`** | **the COMPLETE v12 app: all 43 files of the repo (432 KB), verified from a clean folder: loads with no failed requests and passes 31/31 unit tests. Use this in a new chat or to rebuild the repo.** |
| `speedo-v12-branch-files.zip` | only the 14 files changed/new in v12 (an overlay to upload on top of the existing branch; **not a complete app**) |
| `speedo-v12-branch-files/` | unzipped copy: `index.html`, `sw.js`, `css/{main,analytics,tilt-cars}.css`, `js/main.js`, `js/ai/{ai-app,ai-manager,data-processor,event-detector,scoring-engine,trip-analysis}.js`, `js/tilt/gps-reference.js`, `tests/analytics-tests.html` |
| `screenshots/` | `v12-portrait-dashboard.png`, `v12-landscape-car-diagrams.png`, `v12-tilt-demo-portrait.png`, `v12-trips-drivers-portrait.png`, `v12-trips-drivers-landscape.png` (headless-browser captures of the final files) |
| `legacy-main-v9.1/` | `index.html` + `sw.js` single-file v9.1 for the `main` branch (**superseded, do not upload**) |
| `tools/patches/` | `patch_ai1.py` (tilt, cars, bar, sw), `patch_ai_engine.py` (scoring inputs; the new `scoring-engine.js` itself is in the zip), `patch_ai2.py` (driver name + Drivers card), `patch_ai_tests.py`, `patch_ai_tests2.py`. They assume a clone of `speedo-ai-v10` copied to `/tmp/work`; **the zip is the source of truth**, the patches document the diff |
| `tools/tests/` | `aitest2.py` (unit page + layout), `test10.py` (tilt e2e), `test11.py` (analytics e2e), `test8_91.py` (helper/harness + regression for `main`) |
| `tools/validation/` | `sim.mjs` (synthetic driver simulator), `stats.mjs` (12-run robustness table), `run_new.mjs`, `package.json` |

Repo references: https://github.com/Sambuddha-Debnath/Speedo (branches `main`, `speedo-ai-v10`). Live site: https://sambuddha-debnath.github.io/Speedo/ (served branch unknown).

## 11. Still open (prioritised) — `Further modification.txt` and others

1. **Trips screen polish** (file item 2): tabs "overlapping" and analytics "not user friendly" — only checked for overflow, not redesigned; the Safety/Performance chart area renders as empty lines when there are few points.
2. **GitHub report content** (file item 3): should log each unique trip once (uniqueness from the log file) with enough detail to replay location, elevation, speed and direction. Not touched.
3. **Run simulation = replay** (file item 4): replay all saved trips at 5x, or a random trip at 5x or 10x. Not touched.
4. **Cleaner minimal speedometer** (file item 5): bring back the minimal-lines style from the off-white version. The branch dashboard is dark and its gauge arc is faint in portrait. Not touched.
5. Run the **manual checklist** in `docs/FEATURES-AND-TESTING.md` for Map, Places, import/export and GitHub upload.
6. Decide the Pages branch and merge strategy between `main` and `speedo-ai-v10`.
7. Validate scoring on **real labelled drives** (two drivers, same route) and re-tune `SCALE`, `RMS_*`, `J_*`, `LAT_*` in `scoring-engine.js`.
8. CarPlay scope decision (section 8).
9. Optional: private logs repo; Python analysis package on the laptop (parse the GitHub log files; per-trip analytics) as agreed in the roadmap.

## 12. Gotchas learned (save time)

- The sandbox shell is `/bin/sh`: no brace expansion; use `bash -c` or plain `cp a b c dir/`.
- SVG `<text>` needs `text_content`, not `inner_text`, in Playwright.
- CSS uppercases the "· est." tag, so compare case-insensitively.
- Playwright's `set_geolocation` cannot carry altitude/speed/heading. Use CDP `Emulation.setGeolocationOverride` (latitude, longitude, altitude, altitudeAccuracy, speed, heading) and `DeviceOrientation.setDeviceOrientationOverride` (gamma must be < 90, use 89.9).
- A 7-second simulated trip is too short to save (needs more than 50 m and 5 samples); use 25 s or more. Simulated trips are excluded from analytics by design; seed real-looking trips through `/js/storage/trip-store.js` and set `status:'completed'` or the analytics ignore them.
- When patching with Python `str.replace`, **assert the match count**; a silent skip cost a debugging cycle (hook never inserted).
- Chromium's `DeviceOrientationEvent.requestPermission` exists and returns "denied" unless `accelerometer/gyroscope/magnetometer` permissions are granted in the context.
- The branch's service worker is cache-first: always bump the cache name when files change, and add new files to its asset list.
- Playwright: `/opt/pw-browsers` has Chromium; the sandbox can clone from github.com but cannot reach overpass, github.io or map tiles.

## 13. Prompt to start the new chat (attach: this file, **`speedo-v12-full-repo.zip`**, and the `tools` folder)

```
I'm continuing the SPEEDO speedometer PWA project. Please read HANDOFF.md first (attached), then check the live repo: https://github.com/Sambuddha-Debnath/Speedo — the latest app is on branch speedo-ai-v10 (clone that branch; main is an older single-file build). Do NOT start building until you have (1) cloned the branch, (2) compared it with the attached speedo-v12-full-repo.zip to see whether I have uploaded v12 yet, and (3) run tests/analytics-tests.html (expect 31/31 if v12 is uploaded, 22/22 if not).

My constraints: iPhone + Chrome, no Mac. I upload files through the GitHub website on a laptop. Give me short numbered steps. Bump the header version each release (next is v13) and list exactly which files changed or are new. Test in a headless browser (iPhone viewports, portrait and landscape, mocked geolocation) before giving me files, and tell me what you could not test. Assert match counts when patching files.

First ask me: (a) did I upload v12 and which branch does GitHub Pages serve? (b) which of these open items do I want next, in what order: 1 Trips screen polish and user-friendly analytics, 2 GitHub report with unique trips and replayable detail (location, elevation, speed, direction), 3 simulation = replay all trips at 5x or a random trip at 5x/10x, 4 cleaner minimal speedometer in the off-white style, 5 manual feature checklist from docs/FEATURES-AND-TESTING.md, 6 CarPlay scope (cluster only, plus a Navigate launcher, or a native app), 7 validate scoring on real drives. Then plan, build, test and deliver one item at a time, asking before moving on.
```
