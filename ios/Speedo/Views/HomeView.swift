import SwiftUI

/// Home: the iPhone version has no map (the person's choice). Left: the next turn (or the road
/// and weather when not navigating) with the arrival time and the Where to? / End route button.
/// Right: speed and the limit, trip tiles, and Home/Work shortcuts.
struct HomeView: View {
    @EnvironmentObject var app: AppState

    var body: some View {
        let p = app.palette
        HStack(alignment: .top, spacing: 12) {
            VStack(spacing: 10) {
                HStack(alignment: .firstTextBaseline, spacing: 12) {
                    Text(Units.clock(app.now)).font(.system(size: 34, weight: .bold)).foregroundStyle(p.text).fixedSize()
                    Text(Units.day(app.now)).font(.system(size: 18)).foregroundStyle(p.muted).lineLimit(1).minimumScaleFactor(0.7)
                    Spacer()
                    if app.demo {
                        Text("DEMO DATA").font(.system(size: 12, weight: .bold)).foregroundStyle(p.warn)
                    }
                    if app.nav != nil {
                        Button { app.voiceOn.toggle() } label: {
                            Image(systemName: app.voiceOn ? "speaker.wave.2.fill" : "speaker.slash.fill")
                                .font(.system(size: 20)).foregroundStyle(p.text)
                                .frame(width: 52, height: 44)
                                .background(p.panel, in: RoundedRectangle(cornerRadius: 14))
                        }.buttonStyle(.plain)
                    }
                }
                .padding(.horizontal, 6)

                if let nav = app.nav {
                    TurnCard(nav: nav, large: true)
                    HStack(spacing: 10) {
                        if let st = nav.state, let arrival = nav.arrival {
                            Card(padding: 14) {
                                Text("Arrive \(Units.clock(arrival))").font(.system(size: 30, weight: .bold)).foregroundStyle(p.good)
                                    .lineLimit(1).minimumScaleFactor(0.7)
                                Text("\(Units.minutes(st.remainingS)) · \(Units.km(st.remainingM / 1000)) km")
                                    .font(.system(size: 17)).foregroundStyle(p.muted).lineLimit(1).minimumScaleFactor(0.7)
                            }
                        }
                        Button { app.navigator.stop() } label: {
                            VStack(spacing: 4) {
                                Image(systemName: "xmark").font(.system(size: 24, weight: .bold))
                                Text("End").font(.system(size: 15, weight: .semibold))
                            }
                            .foregroundStyle(.white)
                            .frame(width: 96, height: 92)
                            .background(p.bad, in: RoundedRectangle(cornerRadius: 22, style: .continuous))
                        }.buttonStyle(.plain)
                    }
                } else {
                    RoadCard()
                    Button { app.openSearch() } label: {
                        HStack(spacing: 10) {
                            Image(systemName: "magnifyingglass")
                            Text("Where to?").font(.system(size: 22, weight: .semibold))
                            Spacer()
                        }
                        .foregroundStyle(p.text)
                        .padding(.horizontal, 20)
                        .frame(height: 64)
                        .background(p.panel, in: Capsule())
                    }.buttonStyle(.plain)
                }
                Spacer(minLength: 0)
            }
            .frame(maxWidth: .infinity)

            VStack(spacing: 10) {
                HStack(spacing: 14) {
                    SpeedBox(big: true)
                    if let r = app.road, r.limitKmh > 0 {
                        LimitSign(kmh: Int(r.limitKmh), size: 96)
                    }
                }
                .frame(maxWidth: .infinity)
                HStack(spacing: 10) {
                    Tile(label: "Trip", value: Units.km(app.car?.tripKm ?? 0), unit: "km")
                    Tile(label: "Average", value: String(format: "%.0f", app.car?.averageKmh ?? 0), unit: "km/h")
                }
                if app.nav == nil {
                    Shortcuts()
                } else {
                    HStack(spacing: 10) {
                        Tile(label: "Top", value: String(format: "%.0f", app.car?.maxKmh ?? 0), unit: "km/h")
                        Tile(label: "Hard brakes", value: "\(app.car?.harshBraking ?? 0)", unit: "")
                    }
                }
                Spacer(minLength: 0)
            }
            .frame(width: 350)
        }
    }
}

/// The next turn, big: arrow, distance, instruction; the turn after it underneath.
struct TurnCard: View {
    @EnvironmentObject var app: AppState
    let nav: NavModel
    var large = false

    var body: some View {
        let p = app.palette
        Card {
            if let st = nav.state, nav.phase == .guiding || nav.phase == .arrived {
                HStack(alignment: .center, spacing: 16) {
                    Image(systemName: maneuverSymbol(st.nextKind))
                        .font(.system(size: large ? 64 : 50, weight: .bold))
                        .foregroundStyle(p.accent)
                        .frame(width: large ? 80 : 64)
                    VStack(alignment: .leading, spacing: 4) {
                        Text(nav.phase == .arrived ? "Arrived" : st.distanceText)
                            .font(.system(size: large ? 50 : 40, weight: .bold)).foregroundStyle(p.text)
                            .lineLimit(1).minimumScaleFactor(0.6)
                        Text(nav.phase == .arrived ? nav.destination.name : st.nextInstruction)
                            .font(.system(size: large ? 22 : 19, weight: .semibold)).foregroundStyle(p.text)
                            .lineLimit(3).minimumScaleFactor(0.7).fixedSize(horizontal: false, vertical: true)
                    }
                }
                if !st.thenInstruction.isEmpty, nav.phase == .guiding {
                    HStack(spacing: 8) {
                        Text("Then").foregroundStyle(p.muted)
                        Image(systemName: maneuverSymbol(st.thenKind)).foregroundStyle(p.muted)
                        Text(st.thenInstruction).foregroundStyle(p.muted).lineLimit(1)
                    }
                    .font(.system(size: 15, weight: .medium))
                    .padding(.top, 4)
                }
            } else {
                HStack(spacing: 14) {
                    if nav.phase == .failed {
                        Image(systemName: "exclamationmark.triangle.fill").font(.system(size: 30)).foregroundStyle(p.warn)
                    } else {
                        ProgressView().controlSize(.large)
                    }
                    VStack(alignment: .leading, spacing: 4) {
                        Text(nav.message ?? "Finding a route…").font(.system(size: 20, weight: .semibold)).foregroundStyle(p.text)
                        Text(nav.destination.name).font(.system(size: 16)).foregroundStyle(p.muted).lineLimit(1)
                    }
                }
                .frame(minHeight: 90)
            }
        }
    }
}

/// When not navigating: the road, the weather, and what the GPS is doing.
struct RoadCard: View {
    @EnvironmentObject var app: AppState

    var body: some View {
        let p = app.palette
        Card {
            VStack(alignment: .leading, spacing: 6) {
                Text(roadName).font(.system(size: 24, weight: .bold)).foregroundStyle(p.text).lineLimit(1)
                HStack(spacing: 12) {
                    if let w = app.weather {
                        Label("\(Int(w.tempC.rounded()))° \(w.label)", systemImage: w.wet ? "cloud.rain.fill" : (app.night ? "moon.stars.fill" : "sun.max.fill"))
                    }
                    if let h = app.fix?.course, (app.fix?.speedKmh ?? 0) > 3 {
                        Label("\(Units.compass(h)) \(Int(h))°", systemImage: "safari")
                    }
                }
                .font(.system(size: 16)).foregroundStyle(p.muted)
                if app.locationDenied {
                    Text("Location is off for Speedo. Turn it on in Settings → Privacy → Location Services.")
                        .font(.system(size: 14)).foregroundStyle(p.warn)
                }
            }
            .frame(minHeight: 90, alignment: .leading)
        }
    }

    private var roadName: String {
        if let n = app.road?.roadName, !n.isEmpty { return n }
        return app.fix == nil ? "Waiting for GPS…" : "Ready to drive"
    }
}

struct SpeedBox: View {
    @EnvironmentObject var app: AppState
    var big = false

    var body: some View {
        let p = app.palette
        let limit = app.road.map { Int($0.limitKmh) } ?? -1
        let over = limit > 0 && app.speedKmh > Double(limit) + 3
        VStack(spacing: 0) {
            Text("\(Int(app.speedKmh.rounded()))")
                .font(.system(size: big ? 80 : 46, weight: .bold, design: .rounded))
                .foregroundStyle(over ? p.bad : p.text)
                .monospacedDigit()
            Text("km/h").font(.system(size: 15)).foregroundStyle(p.muted)
        }
        .frame(width: big ? 180 : 112, height: big ? 130 : 100)
        .background(p.panel, in: RoundedRectangle(cornerRadius: 22, style: .continuous))
    }
}

struct Tile: View {
    @EnvironmentObject var app: AppState
    let label: String
    let value: String
    let unit: String

    var body: some View {
        let p = app.palette
        Card(padding: 14) {
            VStack(alignment: .leading, spacing: 2) {
                Text(label).font(.system(size: 15, weight: .medium)).foregroundStyle(p.muted)
                HStack(alignment: .firstTextBaseline, spacing: 4) {
                    Text(value).font(.system(size: 36, weight: .bold, design: .rounded)).foregroundStyle(p.text).monospacedDigit()
                    Text(unit).font(.system(size: 15)).foregroundStyle(p.muted)
                }
            }
        }
    }
}

/// Home, Work and the first favourite, one tap to drive there.
struct Shortcuts: View {
    @EnvironmentObject var app: AppState

    var body: some View {
        let p = app.palette
        HStack(spacing: 10) {
            shortcut("house.fill", "Home", app.places.home, .setHome)
            shortcut("briefcase.fill", "Work", app.places.work, .setWork)
            if let f = app.places.favourites.first {
                shortcut("star.fill", f.name, f, .favourite)
            }
        }
        .foregroundStyle(p.text)
    }

    private func shortcut(_ symbol: String, _ label: String, _ place: Place?, _ purpose: SearchPurpose) -> some View {
        let p = app.palette
        return Button {
            if let pl = place { app.go(pl) } else { app.openSearch(purpose: purpose) }
        } label: {
            HStack(spacing: 8) {
                Image(systemName: symbol).foregroundStyle(p.accent)
                Text(place == nil ? "Set \(label)" : label).font(.system(size: 17, weight: .semibold)).lineLimit(1)
            }
            .frame(maxWidth: .infinity, minHeight: 54)
            .background(p.panel, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        }
        .buttonStyle(.plain)
    }
}
