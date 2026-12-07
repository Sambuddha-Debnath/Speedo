import SwiftUI
import Charts

/// Trips: the week/month/all summary and the list of drives on the left; the chosen drive's speed
/// over time and numbers on the right (no map on iPhone). Scores come from the shared driver-score engine.
struct TripsView: View {
    @EnvironmentObject var app: AppState
    @State private var range = 0
    @State private var selected: Int64?
    @State private var track: [SpeedPoint] = []
    @State private var shareURL: URL?

    private var shown: [TripRecord] {
        let now = Date()
        switch range {
        case 0: return app.trips.filter { now.timeIntervalSince($0.start) < 7 * 86_400 }
        case 1: return app.trips.filter { now.timeIntervalSince($0.start) < 31 * 86_400 }
        default: return app.trips
        }
    }

    private var current: TripRecord? { shown.first { $0.id == selected } ?? shown.first }

    var body: some View {
        let p = app.palette
        HStack(spacing: 12) {
            VStack(spacing: 10) {
                HStack {
                    Text("Trips").font(.system(size: 30, weight: .bold)).foregroundStyle(p.text)
                    Spacer()
                    Picker("", selection: $range) {
                        Text("Week").tag(0)
                        Text("Month").tag(1)
                        Text("All").tag(2)
                    }
                    .pickerStyle(.segmented)
                    .frame(width: 240)
                }
                .padding(.horizontal, 6)
                summary
                if shown.isEmpty {
                    Card {
                        Text("No drives yet").font(.system(size: 20, weight: .semibold)).foregroundStyle(p.text)
                        Text("Drives record themselves above 8 km/h and save after 3 minutes parked. Settings → Demo adds sample trips.")
                            .font(.system(size: 16)).foregroundStyle(p.muted)
                    }
                    Spacer()
                } else {
                    ScrollView {
                        VStack(spacing: 8) {
                            ForEach(shown) { t in row(t) }
                        }
                    }
                }
            }
            .frame(width: 360)

            VStack(spacing: 10) {
                VStack(alignment: .leading, spacing: 6) {
                    Text(current.map { "\($0.title) · \(Units.whenShort($0.start))" } ?? "Speed on this drive")
                        .font(.system(size: 18, weight: .semibold)).foregroundStyle(p.text).lineLimit(1)
                    if track.count > 1 {
                        Chart(track) { pt in
                            AreaMark(x: .value("min", pt.min), y: .value("km/h", pt.kmh))
                                .foregroundStyle(LinearGradient(colors: [p.accent.opacity(0.4), p.accent.opacity(0.03)], startPoint: .top, endPoint: .bottom))
                            LineMark(x: .value("min", pt.min), y: .value("km/h", pt.kmh))
                                .foregroundStyle(p.accent)
                                .lineStyle(StrokeStyle(lineWidth: 3, lineCap: .round))
                        }
                        .chartXAxisLabel("minutes")
                        .chartYAxisLabel("km/h")
                        .chartXAxis {
                            AxisMarks { _ in
                                AxisGridLine().foregroundStyle(p.line)
                                AxisValueLabel().foregroundStyle(p.muted)
                            }
                        }
                        .chartYAxis {
                            AxisMarks(position: .leading) { _ in
                                AxisGridLine().foregroundStyle(p.line)
                                AxisValueLabel().foregroundStyle(p.muted)
                            }
                        }
                    } else {
                        Spacer()
                        Text("Pick a drive to see its speed.").font(.system(size: 16)).foregroundStyle(p.muted).frame(maxWidth: .infinity)
                        Spacer()
                    }
                }
                .padding(16)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(p.panel, in: RoundedRectangle(cornerRadius: 22, style: .continuous))
                if let t = current {
                    HStack(spacing: 10) {
                        stat("Distance", Units.km(t.distanceKm), "km")
                        stat("Time", "\(Int(t.totalMin.rounded()))", "min")
                    }
                    .frame(height: 70)
                    HStack(spacing: 10) {
                        stat("In traffic", "\(Int(t.trafficMin.rounded()))", "min")
                        stat("Top", "\(Int(t.topKmh.rounded()))", "km/h")
                    }
                    .frame(height: 70)
                    HStack {
                        Text(t.headline + (t.control >= 0 ? " · smoothness \(t.control)" : ""))
                            .font(.system(size: 15, weight: .medium)).foregroundStyle(p.muted).lineLimit(1).minimumScaleFactor(0.7)
                        Spacer()
                        if let url = shareURL {
                            ShareLink(item: url) {
                                Label("GPX", systemImage: "square.and.arrow.up").font(.system(size: 15, weight: .semibold))
                            }
                            .foregroundStyle(p.accent)
                        }
                    }
                    .padding(.horizontal, 6)
                }
            }
        }
        .onAppear { load(current) }
        .onChange(of: selected) { _, _ in load(current) }
        .onChange(of: range) { _, _ in load(current) }
        .onChange(of: app.trips.count) { _, _ in load(current) }
    }

    private var summary: some View {
        let p = app.palette
        let km = shown.reduce(0) { $0 + $1.distanceKm }
        let mins = shown.reduce(0) { $0 + $1.totalMin }
        return Card {
            HStack(alignment: .firstTextBaseline, spacing: 6) {
                Text(Units.km(km)).font(.system(size: 40, weight: .bold)).foregroundStyle(p.text)
                Text("km ·").font(.system(size: 18)).foregroundStyle(p.muted)
                Text(String(format: "%d:%02d", Int(mins) / 60, Int(mins) % 60)).font(.system(size: 40, weight: .bold)).foregroundStyle(p.text)
                Text("h").font(.system(size: 18)).foregroundStyle(p.muted)
            }
            Text("\(shown.count) drive\(shown.count == 1 ? "" : "s")").font(.system(size: 17, weight: .medium)).foregroundStyle(p.good)
        }
    }

    private func row(_ t: TripRecord) -> some View {
        let p = app.palette
        let isSel = t.id == current?.id
        return Button { selected = t.id } label: {
            HStack(spacing: 14) {
                Text(t.score >= 0 ? "\(t.score)" : "–")
                    .font(.system(size: 20, weight: .bold)).foregroundStyle(p.good)
                    .frame(width: 58, height: 58).background(p.good.opacity(0.15), in: Circle())
                VStack(alignment: .leading, spacing: 3) {
                    Text(t.title).font(.system(size: 19, weight: .semibold)).foregroundStyle(p.text).lineLimit(1)
                    Text("\(Units.whenShort(t.start)) · \(Int(t.totalMin.rounded())) min · \(t.hardBrakes > 0 ? "\(t.hardBrakes) hard brake\(t.hardBrakes == 1 ? "" : "s")" : "\(Int(t.trafficMin.rounded())) in traffic")")
                        .font(.system(size: 14)).foregroundStyle(p.muted).lineLimit(1)
                }
                Spacer(minLength: 4)
                HStack(alignment: .firstTextBaseline, spacing: 3) {
                    Text(Units.km(t.distanceKm)).font(.system(size: 24, weight: .bold)).foregroundStyle(p.text)
                    Text("km").font(.system(size: 14)).foregroundStyle(p.muted)
                }
            }
            .padding(12)
            .background(isSel ? p.accent.opacity(0.18) : p.panel, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 20, style: .continuous).stroke(isSel ? p.accent : .clear, lineWidth: 2))
        }
        .buttonStyle(.plain)
        .contextMenu {
            Button(role: .destructive) { app.tripStore.delete(t.id) } label: { Label("Delete drive", systemImage: "trash") }
        }
    }

    private func stat(_ label: String, _ value: String, _ unit: String) -> some View {
        let p = app.palette
        return VStack(alignment: .leading, spacing: 2) {
            Text(label.uppercased()).font(.system(size: 13, weight: .semibold)).foregroundStyle(p.muted)
            HStack(alignment: .firstTextBaseline, spacing: 3) {
                Text(value).font(.system(size: 26, weight: .bold)).foregroundStyle(p.text)
                Text(unit).font(.system(size: 14)).foregroundStyle(p.muted)
            }
        }
        .padding(.horizontal, 14)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
        .background(p.panel, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
    }

    private func load(_ t: TripRecord?) {
        guard let t = t else { track = []; shareURL = nil; return }
        let pts = app.tripStore.track(t.id)
        guard let t0 = pts.first?.t else { track = []; return }
        // About 300 points, each the average of its stretch, so the line stays readable.
        let step = max(1, pts.count / 300)
        track = stride(from: 0, to: pts.count, by: step).enumerated().map { i, k in
            let chunk = pts[k..<min(pts.count, k + step)]
            let v = chunk.compactMap(\.v)
            return SpeedPoint(id: i, min: Double(pts[k].t - t0) / 60_000, kmh: v.isEmpty ? 0 : v.reduce(0, +) / Double(v.count))
        }
        shareURL = app.tripStore.gpxFile(t)
    }
}

struct SpeedPoint: Identifiable {
    let id: Int
    let min: Double
    let kmh: Double
}
