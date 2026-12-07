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

/// Place search with Apple Maps (MKLocalSearch), near the car first.
enum PlaceSearch {
    static func search(_ text: String, near: CLLocationCoordinate2D?, completion: @escaping ([Place]) -> Void) {
        let req = MKLocalSearch.Request()
        req.naturalLanguageQuery = text
        req.resultTypes = [.pointOfInterest, .address]
        if let c = near {
            req.region = MKCoordinateRegion(center: c, latitudinalMeters: 60_000, longitudinalMeters: 60_000)
        }
        MKLocalSearch(request: req).start { resp, _ in
            let items = resp?.mapItems ?? []
            var out: [Place] = items.prefix(12).map { item in
                let p = item.placemark
                let sub = [p.thoroughfare, p.subLocality, p.locality].compactMap { $0 }.joined(separator: ", ")
                return Place(name: item.name ?? sub, subtitle: sub, lat: p.coordinate.latitude, lon: p.coordinate.longitude)
            }
            if let c = near {
                let here = CLLocation(latitude: c.latitude, longitude: c.longitude)
                out.sort { here.distance(from: CLLocation(latitude: $0.lat, longitude: $0.lon)) < here.distance(from: CLLocation(latitude: $1.lat, longitude: $1.lon)) }
            }
            DispatchQueue.main.async { completion(out) }
        }
    }
}
