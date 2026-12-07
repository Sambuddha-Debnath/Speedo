import SwiftUI

/// Settings: sections on the left, the chosen section on the right (as on Android).
struct SettingsView: View {
    @EnvironmentObject var app: AppState
    @State private var section = "Voice"
    @State private var confirmDelete = false

    private let sections: [(String, String)] = [
        ("Voice", "speaker.wave.2.fill"), ("Display", "sun.max.fill"), ("Trips", "road.lanes"),
        ("Alerts", "exclamationmark.triangle.fill"), ("Demo", "play.circle.fill"), ("About", "info.circle.fill"),
    ]

    var body: some View {
        let p = app.palette
        HStack(spacing: 12) {
            VStack(spacing: 6) {
                Text("Settings").font(.system(size: 30, weight: .bold)).foregroundStyle(p.text)
                    .frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 6).padding(.bottom, 4)
                ForEach(sections.indices, id: \.self) { i in
                    let s = sections[i]
                    Button { section = s.0 } label: {
                        HStack(spacing: 12) {
                            Image(systemName: s.1).frame(width: 26)
                            Text(s.0).font(.system(size: 18, weight: .semibold))
                            Spacer()
                        }
                        .foregroundStyle(section == s.0 ? p.accent : p.text)
                        .padding(.horizontal, 14).frame(height: 50)
                        .background(section == s.0 ? p.panel2 : p.panel, in: RoundedRectangle(cornerRadius: 14))
                    }.buttonStyle(.plain)
                }
                Spacer()
            }
            .frame(width: 250)

            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    switch section {
                    case "Voice": voice
                    case "Display": display
                    case "Trips": trips
                    case "Alerts": alerts
                    case "Demo": demo
                    default: about
                    }
                }
            }
        }
        .onAppear {
            if let s = UserDefaults.standard.volatileDomain(forName: UserDefaults.argumentDomain)["settings"] as? String, sections.contains(where: { $0.0 == s }) { section = s }
        }
        .confirmationDialog("Delete all saved drives?", isPresented: $confirmDelete) {
            Button("Delete all drives", role: .destructive) { app.tripStore.deleteAll() }
        }
    }

    private var voice: some View {
        Group {
            Card {
                Toggle("Spoken directions", isOn: $app.voiceOn).font(.system(size: 18, weight: .semibold))
                Text("Turn prompts duck your music and give it back afterwards.").font(.system(size: 15)).foregroundStyle(app.palette.muted)
            }
            Card {
                Text("Accent").font(.system(size: 18, weight: .semibold))
                Picker("Accent", selection: $app.voiceAccent) {
                    Text("English (India)").tag("en-IN")
                    Text("English (UK)").tag("en-GB")
                    Text("English (US)").tag("en-US")
                }
                .pickerStyle(.segmented)
                Button("Test the voice") { app.navigator.speak("In 200 metres, turn right onto Queen's Road.") }
                    .font(.system(size: 17, weight: .semibold))
            }
        }
        .foregroundStyle(app.palette.text)
    }

    private var display: some View {
        Group {
            Card {
                Text("Day and night").font(.system(size: 18, weight: .semibold))
                Picker("Theme", selection: $app.theme) {
                    Text("Automatic (sunset)").tag("auto")
                    Text("Night").tag("night")
                    Text("Day").tag("day")
                }
                .pickerStyle(.segmented)
            }
            Card {
                Text("Accent colour").font(.system(size: 18, weight: .semibold))
                HStack(spacing: 14) {
                    ForEach(Palette.accents.map { $0.key }, id: \.self) { key in
                        let c = Palette.of(accent: key, night: app.night).accent
                        Button { app.accent = key } label: {
                            Circle().fill(c).frame(width: 46, height: 46)
                                .overlay(Circle().stroke(app.palette.text, lineWidth: app.accent == key ? 3 : 0).padding(-4))
                        }.buttonStyle(.plain)
                    }
                }
                .padding(.vertical, 4)
            }
            Card {
                Toggle("Keep the screen on", isOn: $app.keepScreenOn).font(.system(size: 18, weight: .semibold))
                Text("Keep the iPhone on a charger in the car.").font(.system(size: 15)).foregroundStyle(app.palette.muted)
            }
        }
        .foregroundStyle(app.palette.text)
    }

    private var trips: some View {
        Group {
            Card {
                Toggle("Record drives automatically", isOn: $app.autoRecord).font(.system(size: 18, weight: .semibold))
                Text("A drive starts above 8 km/h and is saved after 3 minutes parked. Drives stay on this iPhone.")
                    .font(.system(size: 15)).foregroundStyle(app.palette.muted)
            }
            Card {
                HStack(spacing: 12) {
                    Button("End this drive now") { app.tripStore.finish(); app.show("Drive saved") }
                        .buttonStyle(.borderedProminent).disabled(!app.recording)
                    Button("Delete all drives", role: .destructive) { confirmDelete = true }
                        .buttonStyle(.bordered)
                }
                Text("\(app.trips.count) drives saved").font(.system(size: 15)).foregroundStyle(app.palette.muted)
            }
        }
        .foregroundStyle(app.palette.text)
    }

    private var alerts: some View {
        Card {
            Toggle("Speed camera warnings", isOn: $app.speedAlerts).font(.system(size: 18, weight: .semibold))
            Text("Speed limits and cameras come from OpenStreetMap. The speed turns red above the limit.")
                .font(.system(size: 15)).foregroundStyle(app.palette.muted)
        }
        .foregroundStyle(app.palette.text)
    }

    private var demo: some View {
        Group {
            Card {
                Text("Demo drive").font(.system(size: 18, weight: .semibold))
                Text("A simulated drive from MG Road to Lalbagh, Bengaluru, through Speedo's real routing, turn-by-turn, car logic and trip scoring. Marked DEMO DATA.")
                    .font(.system(size: 15)).foregroundStyle(app.palette.muted)
                HStack(spacing: 12) {
                    Button(app.demo ? "Stop demo" : "Start demo drive") {
                        if app.demo { app.demoDrive.stop() } else { app.screen = .home; app.demoDrive.start() }
                    }.buttonStyle(.borderedProminent)
                    Button("Add sample trips") { app.demoDrive.seedTrips(); app.show("Sample trips added") }
                        .buttonStyle(.bordered)
                }
            }
        }
        .foregroundStyle(app.palette.text)
    }

    private var about: some View {
        let v = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "?"
        let b = Bundle.main.infoDictionary?["CFBundleVersion"] as? String ?? "?"
        return Group {
            Card {
                Text("Speedo for iPhone \(v) (build \(b))").font(.system(size: 18, weight: .semibold))
                Text("Same engine as the Android head unit: routing guidance, car logic, driver score and trip insights are shared Kotlin code. Place search by Apple; routes by OSRM on OpenStreetMap; speed limits from OpenStreetMap; weather from Open-Meteo. GPL-3.0-or-later.")
                    .font(.system(size: 15)).foregroundStyle(app.palette.muted)
            }
            Card {
                Text("Not on iPhone (yet)").font(.system(size: 18, weight: .semibold))
                Text("Maps and music controls (left out by choice), the iPhone link tab (it is the iPhone now), call/message banners from another phone, the on-phone AI assistant, the OBD tab, and waking up when the car's USB powers on. iOS doesn't let one app read or control another app's music or notifications.")
                    .font(.system(size: 15)).foregroundStyle(app.palette.muted)
            }
        }
        .foregroundStyle(app.palette.text)
    }
}
