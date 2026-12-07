import Foundation
import SpeedoCore

/// Demo drive, as on Android: a simulated GPS that drives Speedo's real pipeline (routing,
/// turn-by-turn, car logic, trip recording and scoring) along the route, MG Road to Lalbagh in
/// Bengaluru. Everything it shows is marked DEMO DATA. Used for screenshots and to try Speedo parked.
final class DemoDrive {
    private weak var app: AppState?
    private var timer: Timer?
    private var along = 0.0
    private var speed = 0.0
    private var simTime = Date()
    private var ticks = 0

    private let origin = (lat: 12.97560, lon: 77.60600)
    private let end = Place(name: "Lalbagh Botanical Garden", subtitle: "Bengaluru", lat: 12.95070, lon: 77.58480)

    init(app: AppState) { self.app = app }

    var running: Bool { timer != nil }

    func start(fastFactor: Double = 4) {
        guard let app = app, timer == nil else { return }
        app.demo = true
        simTime = Date()
        along = 0
        speed = 0
        ticks = 0
        inject(lat: origin.lat, lon: origin.lon, kmh: 0, bearing: 200)
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) { [weak self] in
            guard let self = self else { return }
            self.app?.navigator.start(self.end)
        }
        DispatchQueue.main.asyncAfter(deadline: .now() + 2.5) { [weak self] in
            guard let self = self, self.app?.demo == true else { return }
            self.timer = Timer.scheduledTimer(withTimeInterval: 1 / fastFactor, repeats: true) { [weak self] _ in self?.step() }
        }
    }

    func stop() {
        timer?.invalidate()
        timer = nil
        app?.tripStore.finish()
        app?.demo = false
    }

    private func step() {
        guard let app = app else { return }
        ticks += 1
        simTime = simTime.addingTimeInterval(1)
        guard let nav = app.nav, let path = nav.option?.coords, path.count >= 2 else {
            inject(lat: origin.lat, lon: origin.lon, kmh: 0, bearing: 200)
            return
        }
        // Speed profile: up to ~45 km/h, slower near turns, one hard stop for the brake count.
        let toTurn = nav.state?.distanceToNextM ?? 500
        let target: Double
        if (60...62).contains(ticks) { target = 0 }
        else if toTurn < 60 { target = 22 }
        else if toTurn < 150 { target = 32 }
        else { target = 46 + 6 * sin(Double(ticks) / 9) }
        let up = 2.0 * 3.6
        let down = (60...62).contains(ticks) ? 5.0 * 3.6 : 2.8 * 3.6
        speed = max(0, target > speed ? min(target, speed + up) : max(target, speed - down))
        along += speed / 3.6
        let (lat, lon, bearing, done) = pointAlong(path.map { ($0.latitude, $0.longitude) }, along)
        let alt = 905 + 14 * sin(along / 450) + 6 * sin(along / 130)
        inject(lat: lat, lon: lon, kmh: speed, bearing: bearing, alt: alt)
        if done || app.nav == nil {
            timer?.invalidate()
            timer = nil
            DispatchQueue.main.asyncAfter(deadline: .now() + 1.5) { [weak self] in self?.stop() }
        }
    }

    private func inject(lat: Double, lon: Double, kmh: Double, bearing: Double, alt: Double = 905) {
        app?.onFix(Fix(lat: lat, lon: lon, speedKmh: kmh, course: bearing, altitude: alt, accuracy: 5, time: simTime))
    }

    private func pointAlong(_ path: [(Double, Double)], _ dist: Double) -> (Double, Double, Double, Bool) {
        var left = dist
        for i in 0..<(path.count - 1) {
            let a = path[i], b = path[i + 1]
            let seg = SpeedoKit.shared.distanceM(lat1: a.0, lon1: a.1, lat2: b.0, lon2: b.1)
            if left <= seg && seg > 0 {
                let t = left / seg
                return (a.0 + (b.0 - a.0) * t, a.1 + (b.1 - a.1) * t, bearing(a, b), false)
            }
            left -= seg
        }
        let n = path.count
        return (path[n - 1].0, path[n - 1].1, bearing(path[n - 2], path[n - 1]), true)
    }

    private func bearing(_ a: (Double, Double), _ b: (Double, Double)) -> Double {
        let y = (b.1 - a.1) * cos(a.0 * .pi / 180)
        let x = b.0 - a.0
        return (atan2(y, x) * 180 / .pi + 360).truncatingRemainder(dividingBy: 360)
    }

    /// Saves a few sample commutes (this week, Home ↔ Work) so Trips can be tried without driving.
    func seedTrips() {
        guard let app = app else { return }
        let home = Place(name: "Home", subtitle: "Hebbal", lat: 13.0900, lon: 77.6010)
        let work = Place(name: "Work", subtitle: "Whitefield", lat: 12.9840, lon: 77.7380)
        app.updatePlaces {
            $0.home = home
            $0.work = work
            if !$0.favourites.contains(where: { $0.name == "Cubbon Park" }) {
                $0.favourites.append(Place(name: "Cubbon Park", subtitle: "Kasturba Road", lat: 12.9763, lon: 77.5929))
            }
        }
        let day: Int64 = 86_400_000
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        func commute(_ startMs: Int64, _ from: Place, _ to: Place, brakeAt: Int?, slow: Double, n: Int = 4200) -> [TrackPoint] {
            var out: [TrackPoint] = []
            var v = 0.0
            for i in 0..<n {
                let f = Double(i) / Double(n - 1)
                let wobble = sin(f * 9 * .pi) * 0.004
                let target = sin(Double(i) / 300) < slow ? 8.0 : 55 + 20 * sin(Double(i) / 90)
                v += (target - v) * 0.05
                if let b = brakeAt, (b..<(b + 4)).contains(i) { v = 64 - Double(i - b) * 12.5 }
                out.append(TrackPoint(t: startMs + Int64(i) * 1000, lat: from.lat + (to.lat - from.lat) * f + wobble,
                                      lon: from.lon + (to.lon - from.lon) * f, v: max(0, v), h: nil, a: 6,
                                      alt: 900 + 40 * sin(f * .pi), lim: nil))
            }
            return out
        }
        let hour: Int64 = 3_600_000
        app.tripStore.save(commute(now - 3 * day, home, work, brakeAt: nil, slow: 0.2), to: "Work")
        app.tripStore.save(commute(now - 2 * day, work, home, brakeAt: 2000, slow: 0.0), to: "Home")
        app.tripStore.save(commute(now - day, home, work, brakeAt: nil, slow: -0.2), to: "Work")
        let gym = Place(name: "Gym", lat: 12.9720, lon: 77.7110)
        app.tripStore.save(commute(now - 3 * day + 10 * hour, work, gym, brakeAt: nil, slow: -0.5, n: 900), to: nil)
        app.tripStore.save(commute(now - day + 10 * hour, work, gym, brakeAt: nil, slow: -0.5, n: 900), to: nil)
    }
}
