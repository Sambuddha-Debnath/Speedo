import SwiftUI
import SpeedoCore

/// "Where to?": typing while parked (locked above 10 km/h, like the Android app), saved places
/// always one tap away.
struct SearchPanel: View {
    @EnvironmentObject var app: AppState
    @State private var text = ""
    @State private var results: [Place] = []
    @State private var searching = false
    @FocusState private var focused: Bool

    private var locked: Bool { app.speedKmh > 10 && !app.demo }

    var body: some View {
        let p = app.palette
        VStack(spacing: 12) {
            HStack(spacing: 12) {
                Button { app.searchOpen = false; app.searchPurpose = .go } label: {
                    Image(systemName: "chevron.left").font(.system(size: 22, weight: .semibold))
                        .frame(width: 54, height: 54).background(p.panel, in: Circle())
                }.buttonStyle(.plain).foregroundStyle(p.text)
                HStack {
                    Image(systemName: "magnifyingglass").foregroundStyle(p.muted)
                    TextField(title, text: $text)
                        .font(.system(size: 20))
                        .focused($focused)
                        .submitLabel(.search)
                        .onSubmit(run)
                        .disabled(locked)
                    if searching { ProgressView() }
                }
                .padding(.horizontal, 16)
                .frame(height: 54)
                .background(p.panel, in: Capsule())
            }
            if locked {
                Text("Typing is locked while driving. Pick a saved place.")
                    .font(.system(size: 16)).foregroundStyle(p.warn)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
            HStack(alignment: .top, spacing: 12) {
                ScrollView {
                    VStack(spacing: 8) {
                        if results.isEmpty && !searching {
                            Text(text.isEmpty ? "Type a place, an address or a business." : "No places found.")
                                .font(.system(size: 16)).foregroundStyle(p.muted)
                                .frame(maxWidth: .infinity, alignment: .leading).padding(8)
                        }
                        ForEach(results) { r in row(r, symbol: "mappin.circle.fill") }
                    }
                }
                .frame(maxWidth: .infinity)
                ScrollView {
                    VStack(spacing: 8) {
                        if let h = app.places.home { row(h, symbol: "house.fill") }
                        if let w = app.places.work { row(w, symbol: "briefcase.fill") }
                        ForEach(app.places.favourites) { row($0, symbol: "star.fill") }
                        ForEach(app.places.recents.prefix(6)) { row($0, symbol: "clock.arrow.circlepath") }
                    }
                }
                .frame(width: 320)
            }
        }
        .padding(16)
        .background(p.bg.ignoresSafeArea())
        .onAppear {
            text = app.searchQuery
            if !text.isEmpty { run() } else if !locked { focused = true }
        }
    }

    private var title: String {
        switch app.searchPurpose {
        case .go: return "Where to?"
        case .setHome: return "Find your home address"
        case .setWork: return "Find your work address"
        case .favourite: return "Find a place to save"
        }
    }

    private func run() {
        let q = text.trimmingCharacters(in: .whitespaces)
        guard !q.isEmpty else { return }
        if app.searchPurpose == .go, let saved = app.places.match(q) { app.go(saved); return }
        searching = true
        PlaceSearch.search(q, near: app.fix?.coordinate) { found in
            searching = false
            results = found
        }
    }

    private func row(_ place: Place, symbol: String) -> some View {
        let p = app.palette
        var distance = ""
        if let f = app.fix {
            let m = SpeedoKitDistance.metres(f.lat, f.lon, place.lat, place.lon)
            distance = m < 1000 ? "\(Int(m)) m" : "\(Units.km(m / 1000)) km"
        }
        return Button { app.picked(place) } label: {
            HStack(spacing: 14) {
                Image(systemName: symbol).font(.system(size: 22)).foregroundStyle(p.accent).frame(width: 30)
                VStack(alignment: .leading, spacing: 2) {
                    Text(place.name).font(.system(size: 18, weight: .semibold)).foregroundStyle(p.text).lineLimit(1)
                    if !place.subtitle.isEmpty {
                        Text(place.subtitle).font(.system(size: 14)).foregroundStyle(p.muted).lineLimit(1)
                    }
                }
                Spacer()
                Text(distance).font(.system(size: 15)).foregroundStyle(p.muted)
            }
            .padding(.horizontal, 14).padding(.vertical, 10)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(p.panel, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        }
        .buttonStyle(.plain)
    }
}

enum SpeedoKitDistance {
    static func metres(_ lat1: Double, _ lon1: Double, _ lat2: Double, _ lon2: Double) -> Double {
        SpeedoKit.shared.distanceM(lat1: lat1, lon1: lon1, lat2: lat2, lon2: lon2)
    }
}
