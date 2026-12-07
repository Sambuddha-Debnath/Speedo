import SwiftUI
import Charts
import SpeedoCore

/// Location: speed and heading, altitude and gradient, sky and weather, the height profile of
/// the drive so far, and the next turn when navigating.
struct LocationView: View {
    @EnvironmentObject var app: AppState

    var body: some View {
        let p = app.palette
        ZStack {
            LinearGradient(colors: p.dark ? [Color(hex: 0x0B1020), Color(hex: 0x1B2540)] : [Color(hex: 0x8EC5FF), Color(hex: 0xE6F2FF)],
                           startPoint: .top, endPoint: .bottom)
                .clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))

            VStack(spacing: 0) {
                HStack(alignment: .top) {
                    speedCard
                    Spacer()
                    altitudeBlock
                }
                Spacer(minLength: 8)
                if let nav = app.nav, nav.state != nil {
                    TurnCard(nav: nav).frame(maxWidth: 520)
                }
                Spacer(minLength: 8)
                HStack(alignment: .bottom, spacing: 12) {
                    weatherCard
                    profile
                }
            }
            .padding(12)
        }
    }

    private var speedCard: some View {
        let p = app.palette
        return HStack(alignment: .top, spacing: 14) {
            VStack(alignment: .leading, spacing: 2) {
                Text("\(Int(app.speedKmh.rounded()))")
                    .font(.system(size: 60, weight: .bold, design: .rounded)).foregroundStyle(p.text).monospacedDigit()
                HStack(spacing: 10) {
                    Text("km/h").font(.system(size: 16)).foregroundStyle(p.muted)
                    if let h = app.fix?.course {
                        Text("\(Units.compass(h)) \(Int(h))°").font(.system(size: 17, weight: .semibold)).foregroundStyle(p.text)
                    }
                }
            }
            if let r = app.road, r.limitKmh > 0 {
                LimitSign(kmh: Int(r.limitKmh), size: 70)
            }
        }
        .padding(14)
        .background(p.panel.opacity(0.85), in: RoundedRectangle(cornerRadius: 22, style: .continuous))
    }

    private var altitudeBlock: some View {
        let p = app.palette
        let alt = app.car?.altitudeM.known ?? app.fix?.altitude
        let grade = app.car?.gradePct.known
        return HStack(alignment: .top, spacing: 16) {
            Image(systemName: app.night ? "moon.fill" : "sun.max.fill")
                .font(.system(size: 44))
                .foregroundStyle(app.night ? Color(hex: 0xD8DEE6) : Color(hex: 0xFFC93C))
            VStack(alignment: .trailing, spacing: 4) {
                HStack(alignment: .firstTextBaseline, spacing: 4) {
                    Text("Altitude").font(.system(size: 16)).foregroundStyle(p.muted)
                    Text(alt.map { "\(Int($0.rounded()))" } ?? "–")
                        .font(.system(size: 50, weight: .bold, design: .rounded)).foregroundStyle(p.text)
                    Text("m").font(.system(size: 24)).foregroundStyle(p.muted)
                }
                if let a = alt, let s = app.startAltitude {
                    let d = Int((a - s).rounded())
                    Text("\(d >= 0 ? "+" : "")\(d) m since you set off").font(.system(size: 15)).foregroundStyle(p.text)
                }
                if let g = grade {
                    let band = SpeedoKit.shared.gradeBand(gradePct: g)
                    Text(gradeText(g, band))
                        .font(.system(size: 16, weight: .bold))
                        .foregroundStyle(band == "FLAT" ? p.text : .black)
                        .padding(.horizontal, 12).padding(.vertical, 6)
                        .background(band == "STEEP" ? p.bad : (band == "MODERATE" ? Color(hex: 0xF5B400) : p.panel2), in: Capsule())
                }
            }
        }
    }

    private func gradeText(_ g: Double, _ band: String) -> String {
        let pct = Int(g.rounded())
        if band == "FLAT" { return "Flat road" }
        return pct > 0 ? "+\(pct)% climbing" : "\(pct)% descending"
    }

    private var weatherCard: some View {
        let p = app.palette
        var sunLine = ""
        if let f = app.fix {
            let times = SpeedoKit.shared.sunTimes(atMillis: Int64(Date().timeIntervalSince1970 * 1000), lat: f.lat, lon: f.lon)
            if times.count == 2 {
                let rise = Date(timeIntervalSince1970: Double(times[0].int64Value) / 1000)
                let set = Date(timeIntervalSince1970: Double(times[1].int64Value) / 1000)
                sunLine = "Sunrise \(Units.clock(rise)) · Sunset \(Units.clock(set))"
            }
        }
        return VStack(alignment: .leading, spacing: 6) {
            if let w = app.weather {
                HStack(alignment: .firstTextBaseline, spacing: 8) {
                    Text("\(Int(w.tempC.rounded()))°").font(.system(size: 34, weight: .bold)).foregroundStyle(p.text)
                    Text(w.label).font(.system(size: 19, weight: .semibold)).foregroundStyle(p.text)
                }
                if w.wet { Text("Wet roads: leave more room").font(.system(size: 15, weight: .semibold)).foregroundStyle(p.warn) }
            } else {
                Text("Weather").font(.system(size: 19, weight: .semibold)).foregroundStyle(p.muted)
            }
            if !sunLine.isEmpty { Text(sunLine).font(.system(size: 15)).foregroundStyle(p.muted) }
            if let n = app.road?.roadName, !n.isEmpty {
                Label(n, systemImage: "road.lanes").font(.system(size: 16, weight: .semibold)).foregroundStyle(p.text).lineLimit(1)
            }
        }
        .padding(14)
        .frame(width: 270, alignment: .leading)
        .background(p.panel.opacity(0.85), in: RoundedRectangle(cornerRadius: 22, style: .continuous))
    }

    private var profile: some View {
        let p = app.palette
        let pts = app.altTrail
        let lo = (pts.map(\.alt).min() ?? 0) - 10
        let hi = (pts.map(\.alt).max() ?? 10) + 10
        return VStack(alignment: .leading, spacing: 4) {
            Text("Height on this drive").font(.system(size: 15, weight: .medium)).foregroundStyle(p.muted)
            if pts.count < 2 {
                Text("The height profile draws as you drive.").font(.system(size: 16)).foregroundStyle(p.muted)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                Chart(pts) { pt in
                    AreaMark(x: .value("km", pt.km), yStart: .value("low", lo), yEnd: .value("m", pt.alt))
                        .foregroundStyle(LinearGradient(colors: [p.good.opacity(0.45), p.good.opacity(0.05)], startPoint: .top, endPoint: .bottom))
                    LineMark(x: .value("km", pt.km), y: .value("m", pt.alt))
                        .foregroundStyle(p.good)
                        .lineStyle(StrokeStyle(lineWidth: 4, lineCap: .round))
                }
                .chartYScale(domain: lo...hi)
                .chartXAxis {
                    AxisMarks { _ in
                        AxisValueLabel().foregroundStyle(p.muted)
                    }
                }
                .chartYAxis {
                    AxisMarks(position: .trailing, values: .automatic(desiredCount: 3)) { _ in
                        AxisGridLine().foregroundStyle(p.line)
                        AxisValueLabel().foregroundStyle(p.muted)
                    }
                }
            }
        }
        .padding(14)
        .frame(maxWidth: .infinity, maxHeight: 140)
        .background(p.panel.opacity(0.85), in: RoundedRectangle(cornerRadius: 22, style: .continuous))
    }
}
