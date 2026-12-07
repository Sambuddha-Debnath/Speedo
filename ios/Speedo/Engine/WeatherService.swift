import Foundation
import SpeedoCore

struct Weather {
    let tempC: Double
    let code: Int
    let label: String
    let wet: Bool
    let at: Date
}

/// Weather where the car is, from Open-Meteo (free, keyless): every 15 minutes or 5 km.
final class WeatherService {
    private weak var app: AppState?
    private var last: (lat: Double, lon: Double, at: Date)?
    private var busy = false

    init(app: AppState) { self.app = app }

    func onFix(_ f: Fix) {
        if busy { return }
        if let l = last, Date().timeIntervalSince(l.at) < 900,
           SpeedoKit.shared.distanceM(lat1: l.lat, lon1: l.lon, lat2: f.lat, lon2: f.lon) < 5000 { return }
        busy = true
        last = (f.lat, f.lon, Date())
        let s = String(format: "https://api.open-meteo.com/v1/forecast?latitude=%.3f&longitude=%.3f&current=temperature_2m,weather_code", f.lat, f.lon)
        guard let url = URL(string: s) else { return }
        URLSession.shared.dataTask(with: url) { data, _, _ in
            var w: Weather?
            if let data = data,
               let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
               let cur = json["current"] as? [String: Any],
               let t = (cur["temperature_2m"] as? NSNumber)?.doubleValue {
                let code = (cur["weather_code"] as? NSNumber)?.intValue ?? 3
                w = Weather(tempC: t, code: code, label: SpeedoKit.shared.skyLabel(wmoCode: Int32(code)),
                            wet: SpeedoKit.shared.skyWet(wmoCode: Int32(code)), at: Date())
            }
            DispatchQueue.main.async {
                self.busy = false
                if let w = w { self.app?.weather = w }
            }
        }.resume()
    }
}
