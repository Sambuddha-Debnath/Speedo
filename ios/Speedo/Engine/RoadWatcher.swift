import Foundation
import SpeedoCore

/// Speed limits and speed cameras around the car from OpenStreetMap (Overpass), refreshed when
/// the car has moved 600 m from the last area fetched. Lookup is the shared RoadRules.
final class RoadWatcher {
    private weak var app: AppState?
    private let book = RoadBook()
    private var center: Fix?
    private var busy = false
    private var lastAttempt = Date.distantPast
    private var wait: TimeInterval = 30
    private var preferred = 0
    private var cameraWarned = false

    private let servers = [
        "https://overpass-api.de/api/interpreter",
        "https://lz4.overpass-api.de/api/interpreter",
        "https://z.overpass-api.de/api/interpreter",
        "https://overpass.kumi.systems/api/interpreter",
        "https://overpass.private.coffee/api/interpreter",
    ]

    init(app: AppState) { self.app = app }

    func onFix(_ f: Fix) {
        let far = center.map { SpeedoKit.shared.distanceM(lat1: $0.lat, lon1: $0.lon, lat2: f.lat, lon2: f.lon) > 600 } ?? true
        if far && !busy && Date().timeIntervalSince(lastAttempt) > wait {
            fetch(f)
        }
        let heading = (f.speedKmh ?? 0) > 5 ? (f.course ?? .nan) : .nan
        let info = book.lookup(lat: f.lat, lon: f.lon, headingDeg: heading)
        app?.road = info
        if info.cameraAheadM >= 0 {
            if !cameraWarned, app?.speedAlerts == true { app?.navigator.say("Speed camera ahead") }
            cameraWarned = true
        } else {
            cameraWarned = false
        }
    }

    private func fetch(_ at: Fix) {
        busy = true
        lastAttempt = Date()
        let q = String(format: "[out:json][timeout:15];(way(around:900,%.5f,%.5f)[highway][highway!~\"footway|path|cycleway|steps|pedestrian|track|bridleway|corridor\"];node(around:1500,%.5f,%.5f)[highway=speed_camera];);out tags geom;",
                       at.lat, at.lon, at.lat, at.lon)
        let order = [preferred] + servers.indices.filter { $0 != preferred }
        attempt(order, 0, query: q, at: at)
    }

    private func attempt(_ order: [Int], _ k: Int, query: String, at: Fix) {
        guard k < order.count else {
            busy = false
            wait = min(wait * 2, 300)
            return
        }
        let i = order[k]
        let encoded = query.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? ""
        guard let url = URL(string: servers[i] + "?data=" + encoded) else { return }
        var req = URLRequest(url: url, timeoutInterval: 20)
        req.setValue("SpeedoiOS/0.1 (personal car display)", forHTTPHeaderField: "User-Agent")
        URLSession.shared.dataTask(with: req) { data, resp, _ in
            let ok = (resp as? HTTPURLResponse)?.statusCode == 200
            let json = ok ? data.flatMap { try? JSONSerialization.jsonObject(with: $0) as? [String: Any] } : nil
            DispatchQueue.main.async {
                guard let json = json, let elements = json["elements"] as? [[String: Any]] else {
                    self.attempt(order, k + 1, query: query, at: at)
                    return
                }
                self.use(elements)
                self.preferred = i
                self.center = at
                self.wait = 30
                self.busy = false
            }
        }.resume()
    }

    private func use(_ elements: [[String: Any]]) {
        book.begin()
        for e in elements {
            let tags = (e["tags"] as? [String: String]) ?? [:]
            switch e["type"] as? String {
            case "way":
                guard let g = e["geometry"] as? [[String: Any]] else { continue }
                let id = (e["id"] as? NSNumber)?.int64Value ?? 0
                book.beginWay(id: id, maxspeed: tags["maxspeed"] ?? "", highway: tags["highway"] ?? "", name: tags["name"] ?? "")
                for p in g {
                    if let la = p["lat"] as? Double, let lo = p["lon"] as? Double { book.point(lat: la, lon: lo) }
                }
                book.endWay()
            case "node":
                if let la = e["lat"] as? Double, let lo = e["lon"] as? Double { book.camera(lat: la, lon: lo, maxspeed: tags["maxspeed"] ?? "") }
            default: break
            }
        }
        book.commit()
    }
}
