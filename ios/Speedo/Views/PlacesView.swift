import SwiftUI

/// Places: Home, Work, favourites and recents, each one tap to drive to (no map on iPhone).
struct PlacesView: View {
    @EnvironmentObject var app: AppState

    var body: some View {
        let p = app.palette
        HStack(spacing: 12) {
            VStack(spacing: 10) {
                HStack {
                    Text("Places").font(.system(size: 30, weight: .bold)).foregroundStyle(p.text)
                    Spacer()
                    Button { app.openSearch(purpose: .favourite) } label: {
                        Label("Add", systemImage: "plus").font(.system(size: 17, weight: .semibold))
                            .padding(.horizontal, 16).frame(height: 44)
                            .background(p.accent, in: Capsule()).foregroundStyle(p.onAccent)
                    }.buttonStyle(.plain)
                }
                .padding(.horizontal, 6)
                ScrollView {
                    VStack(spacing: 8) {
                        fixedRow("house.fill", "Home", app.places.home, .setHome)
                        fixedRow("briefcase.fill", "Work", app.places.work, .setWork)
                        if !app.places.favourites.isEmpty { header("Favourites") }
                        ForEach(app.places.favourites) { f in
                            row(f, symbol: "star.fill") { app.updatePlaces { $0.toggleFavourite(f) } }
                        }
                    }
                }
            }
            .frame(maxWidth: .infinity)

            VStack(spacing: 8) {
                header("Recent")
                ScrollView {
                    VStack(spacing: 8) {
                        if app.places.recents.isEmpty {
                            Text("Places you drive to show up here.").font(.system(size: 16)).foregroundStyle(p.muted)
                                .frame(maxWidth: .infinity, alignment: .leading).padding(8)
                        }
                        ForEach(app.places.recents) { r in
                            row(r, symbol: "clock.arrow.circlepath") { app.updatePlaces { $0.recents.removeAll { $0.id == r.id } } }
                        }
                    }
                }
            }
            .frame(maxWidth: .infinity)
        }
    }

    private func header(_ s: String) -> some View {
        Text(s.uppercased()).font(.system(size: 13, weight: .bold)).foregroundStyle(app.palette.muted)
            .frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 8).padding(.top, 6)
    }

    @ViewBuilder
    private func fixedRow(_ symbol: String, _ label: String, _ place: Place?, _ purpose: SearchPurpose) -> some View {
        if let pl = place {
            row(Place(id: pl.id, name: label, subtitle: pl.subtitle.isEmpty ? pl.name : pl.subtitle, lat: pl.lat, lon: pl.lon), symbol: symbol) {
                app.updatePlaces { if purpose == .setHome { $0.home = nil } else { $0.work = nil } }
            }
        } else {
            Button { app.openSearch(purpose: purpose) } label: {
                HStack(spacing: 14) {
                    Image(systemName: symbol).font(.system(size: 22)).foregroundStyle(app.palette.muted).frame(width: 30)
                    Text("Set \(label)").font(.system(size: 18, weight: .semibold)).foregroundStyle(app.palette.text)
                    Spacer()
                    Image(systemName: "plus.circle").foregroundStyle(app.palette.accent)
                }
                .padding(14)
                .background(app.palette.panel, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            }.buttonStyle(.plain)
        }
    }

    private func row(_ place: Place, symbol: String, remove: @escaping () -> Void) -> some View {
        let p = app.palette
        return HStack(spacing: 14) {
            Image(systemName: symbol).font(.system(size: 22)).foregroundStyle(p.accent).frame(width: 30)
            VStack(alignment: .leading, spacing: 2) {
                Text(place.name).font(.system(size: 18, weight: .semibold)).foregroundStyle(p.text).lineLimit(1)
                if !place.subtitle.isEmpty { Text(place.subtitle).font(.system(size: 14)).foregroundStyle(p.muted).lineLimit(1) }
            }
            Spacer()
            Button { app.go(place) } label: {
                Text("Go").font(.system(size: 17, weight: .bold)).padding(.horizontal, 18).frame(height: 40)
                    .background(p.accent, in: Capsule()).foregroundStyle(p.onAccent)
            }.buttonStyle(.plain)
        }
        .padding(12)
        .background(p.panel, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .contextMenu {
            Button(role: .destructive, action: remove) { Label("Remove", systemImage: "trash") }
        }
    }
}
