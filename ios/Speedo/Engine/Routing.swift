import Foundation
import MapKit
import SpeedoCore

/// One route offered at the start (fastest first).
struct RouteOption {
    let route: Route
    let tolls: Bool
    let coords: [CLLocationCoordinate2D]
}

enum RouteError: LocalizedError {
    case failed(String)
    var errorDescription: String? {
        switch self { case .failed(let m): return m }
    }
}

/// Driving routes from OSRM on OpenStreetMap data, the same servers and parsing as the Android
/// app: FOSSGIS first, the OSRM demo server as a fallback. Free and keyless.
enum RouteClient {
    private static let servers = [
        "https://routing.openstreetmap.de/routed-car/route/v1/driving/",
        "https://router.project-osrm.org/route/v1/driving/",
    ]

    static func fetch(from: CLLocationCoordinate2D, to: CLLocationCoordinate2D, bearing: Double?, alternatives: Bool,
                      completion: @escaping (Result<[RouteOption], Error>) -> Void) {
        attempt(0, from: from, to: to, bearing: bearing, alternatives: alternatives, last: nil, completion: completion)
    }

    private static func attempt(_ i: Int, from: CLLocationCoordinate2D, to: CLLocationCoordinate2D, bearing: Double?,
                                alternatives: Bool, last: Error?, completion: @escaping (Result<[RouteOption], Error>) -> Void) {
        guard i < servers.count else {
            DispatchQueue.main.async { completion(.failure(last ?? RouteError.failed("No route"))) }
            return
        }
        var s = servers[i] + String(format: "%.6f,%.6f;%.6f,%.6f", from.longitude, from.latitude, to.longitude, to.latitude)
        s += "?overview=full&geometries=polyline6&steps=true&alternatives=\(alternatives ? "3" : "false")"
        if let b = bearing { s += "&bearings=\(((Int(b) % 360) + 360) % 360),45;" }
        guard let url = URL(string: s) else { return }
        var req = URLRequest(url: url, timeoutInterval: 15)
        req.setValue("SpeedoiOS/0.1 (personal car display)", forHTTPHeaderField: "User-Agent")
        URLSession.shared.dataTask(with: req) { data, resp, err in
            do {
                if let err = err { throw err }
                let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
                guard (200..<300).contains(code), let data = data else { throw RouteError.failed("Routing failed (HTTP \(code))") }
                let routes = try parse(data)
                DispatchQueue.main.async { completion(.success(routes)) }
            } catch {
                attempt(i + 1, from: from, to: to, bearing: bearing, alternatives: alternatives, last: error, completion: completion)
            }
        }.resume()
    }

    static func parse(_ data: Data) throws -> [RouteOption] {
        guard let json = try JSONSerialization.jsonObject(with: data) as? [String: Any] else { throw RouteError.failed("Bad answer") }
        guard (json["code"] as? String) == "Ok", let routes = json["routes"] as? [[String: Any]], !routes.isEmpty else {
            throw RouteError.failed((json["message"] as? String) ?? "No route found")
        }
        return try routes.prefix(3).map(parseRoute)
    }

    private static func parseRoute(_ r: [String: Any]) throws -> RouteOption {
        guard let geometry = r["geometry"] as? String else { throw RouteError.failed("No geometry") }
        let builder = RouteBuilder()
        var tolls = false
        for leg in (r["legs"] as? [[String: Any]]) ?? [] {
            for s in (leg["steps"] as? [[String: Any]]) ?? [] {
                let m = (s["maneuver"] as? [String: Any]) ?? [:]
                let loc = (m["location"] as? [Double]) ?? [0, 0]
                var road = (s["name"] as? String) ?? ""
                if road.isEmpty { road = (s["ref"] as? String) ?? "" }
                builder.addStep(
                    type: (m["type"] as? String) ?? "",
                    modifier: (m["modifier"] as? String) ?? "",
                    road: road,
                    exit: Int32((m["exit"] as? Int) ?? -1),
                    distanceM: (s["distance"] as? Double) ?? 0,
                    durationS: (s["duration"] as? Double) ?? 0,
                    lat: loc.count > 1 ? loc[1] : 0,
                    lon: loc.first ?? 0)
                if !tolls, let inters = s["intersections"] as? [[String: Any]] {
                    tolls = inters.contains { (($0["classes"] as? [String]) ?? []).contains("toll") }
                }
            }
        }
        let route = builder.build(polyline6: geometry, distanceM: (r["distance"] as? Double) ?? 0, durationS: (r["duration"] as? Double) ?? 0)
        let coords = route.geometry.map { CLLocationCoordinate2D(latitude: $0.lat, longitude: $0.lon) }
        return RouteOption(route: route, tolls: tolls, coords: coords)
    }
}

/// Place search: Apple Maps (MKLocalSearch) and Photon (OpenStreetMap, what the Android app uses)
/// together, anchored to the car: far-away matches drop out when there are near ones.
enum PlaceSearch {
    static func search(_ text: String, near: CLLocationCoordinate2D?, completion: @escaping ([Place]) -> Void) {
        let group = DispatchGroup()
        var apple: [Place] = []
        var nearby: [Place] = []
        var osm: [Place] = []
        group.enter()
        searchApple(text, near: near) { apple = $0; group.leave() }
        if near != nil {
            // Like the Android app: a box of about 60 km around the car first.
            group.enter()
            searchPhoton(text, near: near, box: true) { nearby = $0; group.leave() }
        }
        group.enter()
        searchPhoton(text, near: near, box: false) { osm = $0; group.leave() }
        group.notify(queue: .main) {
            var all: [Place] = []
            for p in nearby + apple + osm where !all.contains(where: { $0.same(p) || ($0.name == p.name && dist($0, p) < 300) }) { all.append(p) }
            if let c = near {
                let d = { (p: Place) in SpeedoKit.shared.distanceM(lat1: c.latitude, lon1: c.longitude, lat2: p.lat, lon2: p.lon) }
                if all.contains(where: { d($0) < 150_000 }) { all.removeAll { d($0) >= 150_000 } }
                all.sort { d($0) < d($1) }
            }
            completion(Array(all.prefix(14)))
        }
    }

    private static func dist(_ a: Place, _ b: Place) -> Double {
        SpeedoKit.shared.distanceM(lat1: a.lat, lon1: a.lon, lat2: b.lat, lon2: b.lon)
    }

    private static func searchPhoton(_ text: String, near: CLLocationCoordinate2D?, box: Bool, completion: @escaping ([Place]) -> Void) {
        var s = "https://photon.komoot.io/api/?limit=10&q=" + (text.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? "")
        if let c = near {
            s += String(format: "&lat=%.4f&lon=%.4f", c.latitude, c.longitude)
            if box { s += String(format: "&bbox=%.4f,%.4f,%.4f,%.4f", c.longitude - 0.3, c.latitude - 0.3, c.longitude + 0.3, c.latitude + 0.3) }
        }
        guard let url = URL(string: s) else { completion([]); return }
        var req = URLRequest(url: url, timeoutInterval: 10)
        req.setValue("SpeedoiOS/0.1 (personal car display)", forHTTPHeaderField: "User-Agent")
        URLSession.shared.dataTask(with: req) { data, _, _ in
            var out: [Place] = []
            if let data = data, let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
               let features = json["features"] as? [[String: Any]] {
                for f in features {
                    guard let g = f["geometry"] as? [String: Any], let c = g["coordinates"] as? [Double], c.count >= 2,
                          let props = f["properties"] as? [String: Any] else { continue }
                    let name = (props["name"] as? String) ?? (props["street"] as? String) ?? ""
                    if name.isEmpty { continue }
                    let sub = ["street", "district", "city", "state"].compactMap { props[$0] as? String }.filter { $0 != name }.joined(separator: ", ")
                    out.append(Place(name: name, subtitle: sub, lat: c[1], lon: c[0]))
                }
            }
            DispatchQueue.main.async { completion(out) }
        }.resume()
    }

    private static func searchApple(_ text: String, near: CLLocationCoordinate2D?, completion: @escaping ([Place]) -> Void) {
        let req = MKLocalSearch.Request()
        req.naturalLanguageQuery = text
        req.resultTypes = [.pointOfInterest, .address]
        if let c = near {
            req.region = MKCoordinateRegion(center: c, latitudinalMeters: 60_000, longitudinalMeters: 60_000)
        }
        MKLocalSearch(request: req).start { resp, _ in
            let items = resp?.mapItems ?? []
            let out: [Place] = items.prefix(12).map { item in
                let p = item.placemark
                let sub = [p.thoroughfare, p.subLocality, p.locality].compactMap { $0 }.joined(separator: ", ")
                return Place(name: item.name ?? sub, subtitle: sub, lat: p.coordinate.latitude, lon: p.coordinate.longitude)
            }
            DispatchQueue.main.async { completion(out) }
        }
    }
}
