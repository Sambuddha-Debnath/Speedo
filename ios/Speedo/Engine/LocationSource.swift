import CoreLocation

/// The iPhone's GPS, fed into AppState.onFix. Paused while the demo drive supplies fixes.
final class LocationSource: NSObject, CLLocationManagerDelegate {
    private weak var app: AppState?
    private let manager = CLLocationManager()

    init(app: AppState) {
        self.app = app
        super.init()
    }

    func start() {
        manager.delegate = self
        manager.desiredAccuracy = kCLLocationAccuracyBestForNavigation
        manager.activityType = .automotiveNavigation
        manager.distanceFilter = kCLDistanceFilterNone
        manager.pausesLocationUpdatesAutomatically = false
        switch manager.authorizationStatus {
        case .notDetermined: manager.requestWhenInUseAuthorization()
        default: begin()
        }
    }

    private func begin() {
        let status = manager.authorizationStatus
        app?.locationDenied = status == .denied || status == .restricted
        guard status == .authorizedWhenInUse || status == .authorizedAlways else { return }
        // Keep recording the drive with the screen off (Info.plist has the location background mode).
        manager.allowsBackgroundLocationUpdates = true
        manager.showsBackgroundLocationIndicator = true
        manager.startUpdatingLocation()
    }

    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        begin()
    }

    func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard let app = app, !app.demo else { return }
        for l in locations {
            app.onFix(Fix(
                lat: l.coordinate.latitude, lon: l.coordinate.longitude,
                speedKmh: l.speed >= 0 ? l.speed * 3.6 : nil,
                course: l.course >= 0 ? l.course : nil,
                altitude: l.verticalAccuracy >= 0 ? l.altitude : nil,
                accuracy: l.horizontalAccuracy >= 0 ? l.horizontalAccuracy : nil,
                time: l.timestamp))
        }
    }

    func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {}
}
