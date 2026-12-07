import Foundation
import SpeedoCore

/// A saved drive, scored by the shared DriverScore / TripInsights.
struct TripRecord: Codable, Identifiable, Equatable {
    let id: Int64
    let start: Date
    let end: Date
    let distanceKm: Double
    let movingMin: Double
    let totalMin: Double
    let trafficMin: Double
    let avgKmh: Double
    let topKmh: Double
    let score: Int
    let scoreLabel: String
    let control: Int
    let hardBrakes: Int
    let headline: String
    let from: String
    let to: String

    var title: String {
        switch (from.isEmpty, to.isEmpty) {
        case (false, false): return "\(from) → \(to)"
        case (true, false): return "To \(to)"
        case (false, true): return "From \(from)"
        default: return "Drive"
        }
    }
}

/// One GPS sample of a saved drive.
struct TrackPoint: Codable {
    let t: Int64
    let lat: Double
    let lon: Double
    let v: Double?
    let h: Double?
    let a: Double?
    let alt: Double?
    let lim: Double?
}

/// Records drives like the Android app: starts above 8 km/h, ends after 3 minutes parked (or
/// "New trip"), keeps drives of at least 30 fixes and 0.3 km, scores them with the shared engine.
final class TripStore {
    private weak var app: AppState?
    private var points: [TrackPoint] = []
    private var lastMoving = Date.distantPast

    init(app: AppState) { self.app = app }

    private var dir: URL {
        let d = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0].appendingPathComponent("Trips", isDirectory: true)
        try? FileManager.default.createDirectory(at: d, withIntermediateDirectories: true)
        return d
    }

    func load() {
        let files = (try? FileManager.default.contentsOfDirectory(at: dir, includingPropertiesForKeys: nil)) ?? []
        let dec = JSONDecoder()
        app?.trips = files.filter { $0.pathExtension == "json" && !$0.lastPathComponent.contains(".track") }
            .compactMap { try? dec.decode(TripRecord.self, from: Data(contentsOf: $0)) }
            .sorted { $0.start > $1.start }
    }

    func onFix(_ f: Fix, limitKmh: Int?) {
        guard let app = app, app.autoRecord else { return }
        let v = f.speedKmh ?? 0
        if !app.recording {
            if v < 8 { return }
            app.recording = true
            points.removeAll()
            app.carLogic.resetTrip()
        }
        if v >= 3 { lastMoving = f.time }
        points.append(TrackPoint(t: f.millis, lat: f.lat, lon: f.lon, v: f.speedKmh, h: f.course, a: f.accuracy, alt: f.altitude,
                                 lim: limitKmh.flatMap { $0 > 0 ? Double($0) : nil }))
        if f.time.timeIntervalSince(lastMoving) > 180 { finish() }
    }

    /// Ends and saves the current drive.
    func finish() {
        guard let app = app, app.recording else { return }
        app.recording = false
        let copy = points
        points.removeAll()
        save(copy, to: app.nav?.destination.name)
    }

    @discardableResult
    func save(_ pts: [TrackPoint], to: String?) -> TripRecord? {
        guard let app = app, pts.count >= 30 else { return nil }
        let log = TripLog()
        for p in pts {
            log.add(timeMillis: p.t, lat: p.lat, lon: p.lon, speedKmh: p.v ?? .nan, headingDeg: p.h ?? .nan,
                    accuracyM: p.a ?? .nan, altitudeM: p.alt ?? .nan, limitKmh: p.lim ?? .nan)
        }
        let s = log.summary(places: app.placeBook)
        guard s.sampleCount >= 30, s.distanceKm >= 0.3 else { return nil }
        let id = pts[0].t
        let rec = TripRecord(
            id: id, start: Date(timeIntervalSince1970: Double(id) / 1000), end: Date(timeIntervalSince1970: Double(pts[pts.count - 1].t) / 1000),
            distanceKm: s.distanceKm, movingMin: s.movingMin, totalMin: s.totalMin, trafficMin: s.trafficMin,
            avgKmh: s.avgKmh, topKmh: s.topKmh, score: Int(s.score), scoreLabel: s.scoreLabel, control: Int(s.controlScore),
            hardBrakes: Int(s.hardBrakes), headline: s.headline, from: s.startName,
            to: s.endName.isEmpty ? (to ?? "") : s.endName)
        let enc = JSONEncoder()
        try? enc.encode(rec).write(to: dir.appendingPathComponent("\(id).json"))
        try? enc.encode(pts).write(to: dir.appendingPathComponent("\(id).track.data"))
        app.trips = ([rec] + app.trips.filter { $0.id != id }).sorted { $0.start > $1.start }
        return rec
    }

    func track(_ id: Int64) -> [TrackPoint] {
        guard let data = try? Data(contentsOf: dir.appendingPathComponent("\(id).track.data")) else { return [] }
        return (try? JSONDecoder().decode([TrackPoint].self, from: data)) ?? []
    }

    func delete(_ id: Int64) {
        try? FileManager.default.removeItem(at: dir.appendingPathComponent("\(id).json"))
        try? FileManager.default.removeItem(at: dir.appendingPathComponent("\(id).track.data"))
        app?.trips.removeAll { $0.id == id }
    }

    func deleteAll() {
        for t in app?.trips ?? [] { delete(t.id) }
    }

    /// A GPX file of the drive, written by the shared TripExport.
    func gpxFile(_ trip: TripRecord) -> URL? {
        let log = TripLog()
        for p in track(trip.id) {
            log.add(timeMillis: p.t, lat: p.lat, lon: p.lon, speedKmh: p.v ?? .nan, headingDeg: p.h ?? .nan,
                    accuracyM: p.a ?? .nan, altitudeM: p.alt ?? .nan, limitKmh: p.lim ?? .nan)
        }
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("Speedo-\(trip.id).gpx")
        do { try log.gpx(name: trip.title).write(to: url, atomically: true, encoding: .utf8) } catch { return nil }
        return url
    }
}
