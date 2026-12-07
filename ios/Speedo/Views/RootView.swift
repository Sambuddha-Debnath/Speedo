import SwiftUI

/// The frame around every screen: the tab menu behind a tab on the left edge, the screen, the
/// "Where to?" panel, and a short notice pill at the top.
struct RootView: View {
    @EnvironmentObject var app: AppState

    var body: some View {
        let p = app.palette
        ZStack(alignment: .topLeading) {
            p.bg.ignoresSafeArea()
            HStack(spacing: 0) {
                MenuTab()
                Group {
                    switch app.screen {
                    case .home: HomeView()
                    case .location: LocationView()
                    case .trips: TripsView()
                    case .places: PlacesView()
                    case .settings: SettingsView()
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
            .padding(.vertical, 8)
            .padding(.trailing, 8)

            if app.searchOpen {
                SearchPanel()
                    .transition(.opacity.combined(with: .move(edge: .bottom)))
                    .zIndex(2)
            }

            if let n = app.notice {
                HStack(spacing: 10) {
                    Image(systemName: "checkmark.circle.fill").foregroundStyle(.white)
                    Text(n).font(.system(size: 16, weight: .semibold)).foregroundStyle(.white)
                }
                .padding(.horizontal, 16).padding(.vertical, 10)
                .background(Color(hex: 0x1E8E4E), in: Capsule())
                .frame(maxWidth: .infinity)
                .padding(.top, 12)
                .transition(.move(edge: .top).combined(with: .opacity))
                .zIndex(3)
            }

            if app.menuOpen {
                HStack(spacing: 0) {
                    Rail()
                    Color.black.opacity(0.4)
                        .ignoresSafeArea()
                        .onTapGesture { withAnimation(.easeOut(duration: 0.2)) { app.menuOpen = false } }
                }
                .transition(.move(edge: .leading))
                .zIndex(4)
            }
        }
        .preferredColorScheme(p.dark ? .dark : .light)
        .statusBarHidden(true)
        .persistentSystemOverlays(.hidden)
        .animation(.easeOut(duration: 0.2), value: app.searchOpen)
    }
}

/// The arrow tab on the left edge that opens the tab menu.
struct MenuTab: View {
    @EnvironmentObject var app: AppState

    var body: some View {
        let p = app.palette
        VStack {
            Circle().fill(app.demo ? p.warn : (app.fix == nil ? p.muted : p.good)).frame(width: 8, height: 8).padding(.top, 10)
            Spacer()
            Image(systemName: "chevron.right")
                .font(.system(size: 15, weight: .bold))
                .foregroundStyle(p.muted)
                .frame(width: 24, height: 68)
                .background(p.panel, in: UnevenRoundedRectangle(topLeadingRadius: 0, bottomLeadingRadius: 0, bottomTrailingRadius: 14, topTrailingRadius: 14))
            Spacer()
        }
        .frame(width: 30)
        .contentShape(Rectangle())
        .onTapGesture { withAnimation(.easeOut(duration: 0.2)) { app.menuOpen = true } }
    }
}

/// The tab menu.
struct Rail: View {
    @EnvironmentObject var app: AppState

    var body: some View {
        let p = app.palette
        VStack(spacing: 6) {
            Text(Units.clock(app.now)).font(.system(size: 22, weight: .bold)).foregroundStyle(p.text).padding(.top, 8)
            if app.demo { Text("DEMO DATA").font(.system(size: 11, weight: .bold)).foregroundStyle(p.warn) }
            ForEach(Screen.allCases) { s in
                let selected = s == app.screen
                Button {
                    app.screen = s
                    app.searchOpen = false
                    withAnimation(.easeOut(duration: 0.2)) { app.menuOpen = false }
                } label: {
                    HStack(spacing: 10) {
                        Image(systemName: s.symbol).frame(width: 24)
                        Text(s.label).font(.system(size: 17, weight: .semibold))
                        Spacer(minLength: 0)
                    }
                    .foregroundStyle(selected ? p.accent : p.muted)
                    .padding(.horizontal, 14)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(selected ? p.panel2 : p.panel, in: RoundedRectangle(cornerRadius: 12))
                }
                .buttonStyle(.plain)
            }
        }
        .padding(8)
        .frame(width: 170)
        .frame(maxHeight: .infinity)
        .background(p.panel.ignoresSafeArea())
    }
}
