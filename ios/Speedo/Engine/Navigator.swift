import Foundation
import AVFoundation
import MapKit
import SpeedoCore

enum NavPhase { case routing, waitingForGPS, guiding, rerouting, arrived, failed }

struct NavModel {
    var destination: Place
    var phase: NavPhase
    var option: RouteOption?
    var state: GuideState?
    var message: String?
    var arrival: Date?
    var options: [RouteOption] = []
    var chosen = 0
}

/// Speedo's own turn-by-turn, as on Android: OSRM route, progress from each GPS fix through the
/// shared RouteTracker, spoken prompts from the shared VoiceAnnouncer, automatic reroute.
final class Navigator: NSObject, AVSpeechSynthesizerDelegate {
    private weak var app: AppState?
    private var guide: Guide?
    private var generation = 0
    private var lastRouteRequest = Date.distantPast
    private let speech = AVSpeechSynthesizer()

    init(app: AppState) {
        self.app = app
        super.init()
        speech.delegate = self
    }

    func start(_ dest: Place) {
        guard let app = app else { return }
        generation += 1
        guide = nil
        app.nav = NavModel(destination: dest, phase: .routing, message: "Finding a route…")
        guard let fix = app.fix else {
            app.nav?.phase = .waitingForGPS
            app.nav?.message = "Waiting for GPS…"
            return
        }
        route(from: fix, to: dest, reroute: false)
    }

    func stop() {
        generation += 1
        guide = nil
        app?.nav = nil
        speech.stopSpeaking(at: .immediate)
    }

    func choose(_ i: Int) {
        guard let app = app, var nav = app.nav, i < nav.options.count, i != nav.chosen else { return }
        let opt = nav.options[i]
        guide = Guide(route: opt.route)
        nav.option = opt
        nav.chosen = i
        nav.state = nil
        app.nav = nav
        if let f = app.fix { follow(f) }
    }

    func onFix(_ f: Fix) {
        guard let nav = app?.nav else { return }
        switch nav.phase {
        case .waitingForGPS: route(from: f, to: nav.destination, reroute: false)
        case .guiding: follow(f)
        default: break
        }
    }

    private func route(from f: Fix, to dest: Place, reroute: Bool) {
        if reroute && Date().timeIntervalSince(lastRouteRequest) < 15 { return }
        lastRouteRequest = Date()
        let gen = generation
        app?.nav?.phase = reroute ? .rerouting : .routing
        app?.nav?.message = reroute ? "Rerouting…" : "Finding a route…"
        if reroute { say("Rerouting") }
        RouteClient.fetch(from: f.coordinate, to: dest.coordinate, bearing: f.course, alternatives: !reroute) { [weak self] result in
            guard let self = self, let app = self.app, gen == self.generation else { return }
            switch result {
            case .success(let all):
                guard let best = all.first else { return }
                let g = Guide(route: best.route)
                if reroute { g.markJoined() }
                self.guide = g
                var nav = app.nav ?? NavModel(destination: dest, phase: .guiding)
                nav.phase = .guiding
                nav.option = best
                nav.message = nil
                nav.state = nil
                if !reroute { nav.options = all; nav.chosen = 0 } else { nav.chosen = -1 }
                app.nav = nav
                if !reroute {
                    let first = g.firstInstruction()
                    self.say(first.isEmpty ? "Starting route." : "Starting route. \(first).")
                }
                if let fix = app.fix { self.follow(fix) }
            case .failure(let e):
                app.nav?.phase = reroute ? .guiding : .failed
                app.nav?.message = "No route: \(e.localizedDescription)"
            }
        }
    }

    private func follow(_ f: Fix) {
        guard let app = app, let g = guide else { return }
        let st = g.update(lat: f.lat, lon: f.lon, accuracyM: f.accuracy ?? .nan, speedKmh: f.speedKmh ?? .nan,
                          headingDeg: f.course ?? .nan, timeMillis: f.millis)
        let arrival = Date().addingTimeInterval(st.remainingS)
        if !st.say.isEmpty { say(st.say) }
        if st.arrived {
            app.nav?.phase = .arrived
            app.nav?.state = st
            app.nav?.message = "You have arrived"
            app.nav?.arrival = arrival
            let gen = generation
            DispatchQueue.main.asyncAfter(deadline: .now() + 20) { [weak self] in
                if self?.generation == gen, self?.app?.nav?.phase == .arrived { self?.stop() }
            }
            return
        }
        app.nav?.state = st
        app.nav?.arrival = arrival
        if st.offRoute, let dest = app.nav?.destination {
            route(from: f, to: dest, reroute: true)
        }
    }

    // MARK: Voice

    func say(_ text: String) {
        guard let app = app, app.voiceOn, !text.isEmpty else { return }
        speak(text)
    }

    /// Speaks regardless of the mute (Settings → Voice → Test).
    func speak(_ text: String) {
        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(.playback, mode: .voicePrompt, options: [.duckOthers, .interruptSpokenAudioAndMixWithOthers])
        try? session.setActive(true)
        let u = AVSpeechUtterance(string: text)
        u.voice = AVSpeechSynthesisVoice(language: app?.voiceAccent ?? "en-IN") ?? AVSpeechSynthesisVoice(language: "en-GB")
        speech.stopSpeaking(at: .word)
        speech.speak(u)
    }

    func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didFinish utterance: AVSpeechUtterance) {
        // Give the music its volume back.
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }
}
