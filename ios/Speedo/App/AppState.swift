import SwiftUI
import CoreLocation
import SpeedoCore

enum Screen: String, CaseIterable, Identifiable {
    case home, location, trips, places, settings
    var id: String { rawValue }
    var label: String {
        switch self {
        case .home: return "Home"
        case .location: return "Location"
        case .trips: return "Trips"
        case .places: return "Places"
        case .settings: return "Settings"
        }
    }
    var symbol: String {
        switch self {
        case .home: return "map.fill"
        case .location: return "mountain.2.fill"
        case .trips: return "road.lanes"
        case .places: return "mappin.and.ellipse"
        case .settings: return "gearshape.fill"
        }
    }
}

/// One GPS fix (real or from the demo drive).
struct Fix {
    let lat: Double
    let lon: Double
    let speedKmh: Double?
    let course: Double?
    let altitude: Double?
    let accuracy: Double?
    let time: Date

    var coordinate: CLLocationCoordinate2D { CLLocationCoordinate2D(latitude: lat, longitude: lon) }
    var millis: Int64 { Int64(time.timeIntervalSince1970 * 1000) }
}

/// A place to drive to or keep.
struct Place: Codable, Identifiable, Equatable, Hashable {
    var id = UUID()
    var name: String
    var subtitle: String = ""
    var lat: Double
    var lon: Double

    var coordinate: CLLocationCoordinate2D { CLLocationCoordinate2D(latitude: lat, longitude: lon) }

    func same(_ o: Place) -> Bool { abs(lat - o.lat) < 0.0002 && abs(lon - o.lon) < 0.0002 }
}

struct AltPoint: Identifiable {
    let id: Int
    let km: Double
    let alt: Double
}

/// What "Where to?" does with the place picked.
enum SearchPurpose { case go, setHome, setWork, favourite }

/// Everything the screens show, in one place (the Android app's Glance). Sources write here;
/// screens read. Used from the main thread only.
final class AppState: ObservableObject {
    // Screens
    @Published var screen: Screen = .home
    @Published var menuOpen = false
    @Published var searchOpen = false
    @Published var searchQuery = ""
    @Published var searchPurpose: SearchPurpose = .go
    @Published var notice: String?

    // Live data
    @Published var fix: Fix?
    @Published var car: CarReading?
    @Published var road: RoadReading?
    @Published var nav: NavModel?
    @Published var weather: Weather?
    @Published var altTrail: [AltPoint] = []
    @Published var startAltitude: Double?
    @Published var demo = false
    @Published var locationDenied = false

    // Saved
    @Published var places = PlaceList()
    @Published var trips: [TripRecord] = []
    @Published var recording = false

    // Settings (saved in UserDefaults)
    @Published var voiceOn: Bool { didSet { d.set(voiceOn, forKey: "voiceOn") } }
    @Published var voiceAccent: String { didSet { d.set(voiceAccent, forKey: "voiceAccent") } }
    @Published var theme: String { didSet { d.set(theme, forKey: "theme") } }
    @Published var accent: String { didSet { d.set(accent, forKey: "accent") } }
    @Published var keepScreenOn: Bool { didSet { d.set(keepScreenOn, forKey: "keepScreenOn"); UIApplication.shared.isIdleTimerDisabled = keepScreenOn } }
    @Published var autoRecord: Bool { didSet { d.set(autoRecord, forKey: "autoRecord") } }
    @Published var speedAlerts: Bool { didSet { d.set(speedAlerts, forKey: "speedAlerts") } }

    @Published private(set) var now = Date()

    private let d = UserDefaults.standard
    let carLogic = CarLogic()
    let placeBook = PlaceBook()
    lazy var location = LocationSource(app: self)
    lazy var navigator = Navigator(app: self)
    lazy var roads = RoadWatcher(app: self)
    lazy var tripStore = TripStore(app: self)
    lazy var demoDrive = DemoDrive(app: self)
    lazy var weatherService = WeatherService(app: self)
    private var clock: Timer?
    private var launched = false
    private var noticeTask: DispatchWorkItem?

    init() {
        let d = UserDefaults.standard
        d.register(defaults: [
            "voiceOn": true, "voiceAccent": "en-IN", "theme": "auto", "accent": "blue",
            "keepScreenOn": true, "autoRecord": true, "speedAlerts": true,
        ])
        voiceOn = d.bool(forKey: "voiceOn")
        voiceAccent = d.string(forKey: "voiceAccent") ?? "en-IN"
        theme = d.string(forKey: "theme") ?? "auto"
        accent = d.string(forKey: "accent") ?? "blue"
        keepScreenOn = d.bool(forKey: "keepScreenOn")
        autoRecord = d.bool(forKey: "autoRecord")
        speedAlerts = d.bool(forKey: "speedAlerts")
        places = PlaceList.load()
        syncPlaceBook()
    }

    /// Starts GPS and the clock, then applies any launch arguments (used by the simulator tour):
    /// -screen home|location|trips|places|settings, -demo drive|trips, -search "text", -theme day|night.
    func launch() {
        guard !launched else { return }
        launched = true
        UIApplication.shared.isIdleTimerDisabled = keepScreenOn
        tripStore.load()
        clock = Timer.scheduledTimer(withTimeInterval: 10, repeats: true) { [weak self] _ in self?.now = Date() }
        location.start()

        let args = UserDefaults.standard
        if let t = args.volatileDomain(forName: UserDefaults.argumentDomain)["theme"] as? String { theme = t }
        if let s = args.volatileDomain(forName: UserDefaults.argumentDomain)["screen"] as? String, let sc = Screen(rawValue: s) { screen = sc }
        switch args.volatileDomain(forName: UserDefaults.argumentDomain)["demo"] as? String {
        case "drive": demoDrive.start()
        case "trips": demoDrive.seedTrips()
        case "all": demoDrive.seedTrips(); demoDrive.start()
        default: break
        }
        if let q = args.volatileDomain(forName: UserDefaults.argumentDomain)["search"] as? String {
            openSearch(q)
        }
    }

    // MARK: Look

    var night: Bool {
        switch theme {
        case "night": return true
        case "day": return false
        default:
            let hour = Calendar.current.component(.hour, from: now)
            if let f = fix {
                return SpeedoKit.shared.isNight(atMillis: Int64(now.timeIntervalSince1970 * 1000), lat: f.lat, lon: f.lon, localHour: Int32(hour))
            }
            return hour >= 19 || hour < 6
        }
    }

    var palette: Palette { Palette.of(accent: accent, night: night) }

    // MARK: GPS

    /// Every fix, real or demo, goes through here: car logic, roads, navigation, trips.
    func onFix(_ f: Fix) {
        fix = f
        if !demo {
            UserDefaults.standard.set(f.lat, forKey: "lastLat")
            UserDefaults.standard.set(f.lon, forKey: "lastLon")
        }
        now = f.time
        let reading = carLogic.feed(
            timeMillis: f.millis, lat: f.lat, lon: f.lon,
            speedKmh: f.speedKmh ?? .nan, headingDeg: f.course ?? .nan,
            altitudeM: f.altitude ?? .nan, accuracyM: f.accuracy ?? .nan)
        car = reading
        roads.onFix(f)
        navigator.onFix(f)
        tripStore.onFix(f, limitKmh: road.map { Int($0.limitKmh) })
        weatherService.onFix(f)
        if let alt = reading.altitudeM.known {
            if startAltitude == nil { startAltitude = alt }
            let km = reading.tripKm
            if altTrail.last.map({ km - $0.km >= 0.03 }) ?? true {
                altTrail.append(AltPoint(id: (altTrail.last?.id ?? 0) + 1, km: km, alt: alt))
                if altTrail.count > 400 { altTrail.removeFirst(altTrail.count - 400) }
            }
        }
    }

    /// Where the car is for searching: this fix, else the last one saved, else central Bengaluru
    /// (the Android app's Here.best order).
    var here: CLLocationCoordinate2D {
        if let f = fix { return f.coordinate }
        let d = UserDefaults.standard
        if d.object(forKey: "lastLat") != nil {
            return CLLocationCoordinate2D(latitude: d.double(forKey: "lastLat"), longitude: d.double(forKey: "lastLon"))
        }
        return CLLocationCoordinate2D(latitude: 12.9716, longitude: 77.5946)
    }

    var speedKmh: Double { car?.speedKmh.known ?? fix?.speedKmh ?? 0 }

    // MARK: Places

    func syncPlaceBook() {
        placeBook.clear()
        if let h = places.home { placeBook.setHome(lat: h.lat, lon: h.lon, name: h.name) }
        if let w = places.work { placeBook.setWork(lat: w.lat, lon: w.lon, name: w.name) }
        for f in places.favourites { placeBook.addFavourite(lat: f.lat, lon: f.lon, name: f.name) }
    }

    func updatePlaces(_ change: (inout PlaceList) -> Void) {
        change(&places)
        places.save()
        syncPlaceBook()
    }

    func go(_ p: Place) {
        updatePlaces { $0.addRecent(p) }
        searchOpen = false
        screen = screen == .places || screen == .settings || screen == .trips ? .home : screen
        navigator.start(p)
    }

    func picked(_ p: Place) {
        switch searchPurpose {
        case .go: go(p)
        case .setHome: updatePlaces { $0.home = Place(name: "Home", subtitle: p.name, lat: p.lat, lon: p.lon) }; searchOpen = false; show("Home saved")
        case .setWork: updatePlaces { $0.work = Place(name: "Work", subtitle: p.name, lat: p.lat, lon: p.lon) }; searchOpen = false; show("Work saved")
        case .favourite: updatePlaces { $0.toggleFavourite(p) }; searchOpen = false; show("Saved to favourites")
        }
        searchPurpose = .go
    }

    func openSearch(_ q: String = "", purpose: SearchPurpose = .go) {
        searchQuery = q
        searchPurpose = purpose
        searchOpen = true
        menuOpen = false
    }

    /// A short line at the top of every screen for a few seconds.
    func show(_ text: String) {
        noticeTask?.cancel()
        withAnimation { notice = text }
        let task = DispatchWorkItem { [weak self] in withAnimation { self?.notice = nil } }
        noticeTask = task
        DispatchQueue.main.asyncAfter(deadline: .now() + 3.5, execute: task)
    }
}

/// Home, Work, favourites and recent places, kept in UserDefaults.
struct PlaceList: Codable {
    var home: Place?
    var work: Place?
    var favourites: [Place] = []
    var recents: [Place] = []

    static func load() -> PlaceList {
        guard let data = UserDefaults.standard.data(forKey: "places"),
              let p = try? JSONDecoder().decode(PlaceList.self, from: data) else { return PlaceList() }
        return p
    }

    func save() {
        if let data = try? JSONEncoder().encode(self) { UserDefaults.standard.set(data, forKey: "places") }
    }

    mutating func addRecent(_ p: Place) {
        recents.removeAll { $0.same(p) }
        recents.insert(p, at: 0)
        if recents.count > 12 { recents.removeLast(recents.count - 12) }
    }

    func isFavourite(_ p: Place) -> Bool { favourites.contains { $0.same(p) } }

    mutating func toggleFavourite(_ p: Place) {
        if isFavourite(p) { favourites.removeAll { $0.same(p) } } else { favourites.append(p) }
    }

    /// "home", "take me to work", or a favourite's name.
    func match(_ query: String) -> Place? {
        let q = query.lowercased().trimmingCharacters(in: .whitespaces)
        if q.isEmpty { return nil }
        if q == "home" { return home }
        if q == "work" || q == "office" { return work }
        return favourites.first { $0.name.lowercased() == q }
    }
}
