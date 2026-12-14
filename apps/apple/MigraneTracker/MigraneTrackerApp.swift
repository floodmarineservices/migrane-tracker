import SwiftUI
import MigraneCore

@main
struct MigraneTrackerApp: App {
    @StateObject private var store = DiaryStore()
    var body: some Scene {
        WindowGroup {
            RootView().environmentObject(store).preferredColorScheme(.dark)
        }
    }
}

/// Saves locally first and confirms at once. The sync outbox (milestone 02) uploads later.
@MainActor
final class DiaryStore: ObservableObject {
    private let core = PhoneFacade(zoneId: TimeZone.current.identifier, newId: { UUID().uuidString })
    @Published private(set) var revision = 0
    @Published private(set) var lastSaved: String?
    @Published var linkOffer: [String] = []

    let favourites: [(String, String)] = [
        ("neck_stiffness", "Stiff neck"), ("fatigue", "Fatigue"), ("yawning", "Yawning"),
        ("light_sensitivity", "Light sensitivity"), ("sound_sensitivity", "Sound sensitivity"),
        ("visual_disturbance", "Visual changes"), ("nausea", "Nausea"), ("dizziness", "Dizziness"),
    ]

    private var nowMs: Int64 { Int64(Date().timeIntervalSince1970 * 1000) }
    private func saved(_ s: String) { lastSaved = s; revision += 1 }

    var openEpisode: PhoneFacade.OpenEpisode? { core.openEpisode() }

    func logSymptom(_ code: String, _ label: String) { _ = core.logSymptom(code: code, atMillis: nowMs); saved("\(label) saved") }
    func headache() { _ = core.startHeadache(atMillis: nowMs); saved("Headache started") }
    func migraineNow() { linkOffer = core.migraineNow(atMillis: nowMs); saved("Migraine started") }
    func linkAll() { core.link(symptomIds: linkOffer, atMillis: nowMs); linkOffer = []; saved("Symptoms linked") }
    func end() { core.endOpen(atMillis: nowMs); saved("Ended") }
    func undo() { if core.undo() { saved("Undone") } }

    var timeline: [PhoneFacade.Row] { core.timeline() }

    func monthSummary() -> [String] {
        let c = Calendar.current.dateComponents([.year, .month], from: Date())
        return core.monthSummary(year: Int32(c.year!), month: Int32(c.month!), nowMillis: nowMs)
    }
}
