import SwiftUI
import MigraneCore

struct RootView: View {
    var body: some View {
        TabView {
            TodayView().tabItem { Label("Today", systemImage: "sun.max") }
            DiaryView().tabItem { Label("Diary", systemImage: "list.bullet") }
            ReportView().tabItem { Label("Patterns", systemImage: "chart.bar") }
            ReportView().tabItem { Label("Reports", systemImage: "doc.text") }
            Text("Account, subscription, free days remaining, privacy, delete account and (for staff) Administration live here.")
                .padding().tabItem { Label("Settings", systemImage: "gear") }
        }
    }
}

struct TodayView: View {
    @EnvironmentObject var store: DiaryStore
    @State private var picking = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                let _ = store.revision
                if let saved = store.lastSaved {
                    HStack { Text("\(saved) · saved on this phone"); Spacer(); Button("Undo", action: store.undo) }
                }
                if let open = store.openEpisode {
                    Text("\(open.kind.capitalized) in progress").font(.title2)
                    Text(Date(timeIntervalSince1970: Double(open.startedEpochMillis) / 1000), style: .timer).font(.largeTitle.monospacedDigit())
                    if !store.linkOffer.isEmpty {
                        Text("Link your \(store.linkOffer.count) earlier symptom(s)?")
                        HStack { Button("Link", action: store.linkAll).buttonStyle(.borderedProminent); Button("Leave separate") { store.linkOffer = [] } }
                    }
                    BigButton("End", action: store.end)
                    if open.kind != "migraine" { BigButton("Migraine now", action: store.migraineNow) }
                } else {
                    BigButton("Log symptoms") { picking.toggle() }
                    if picking {
                        LazyVGrid(columns: [GridItem(.adaptive(minimum: 140))], spacing: 8) {
                            ForEach(store.favourites, id: \.0) { code, label in
                                Button(label) { store.logSymptom(code, label) }.buttonStyle(.bordered).frame(minHeight: 44)
                            }
                        }
                    }
                    BigButton("I have a headache", action: store.headache)
                    BigButton("Migraine now", action: store.migraineNow)
                }
                Text("More: Log medicine · Possible trigger · Daily check-in · Log earlier · Help").foregroundStyle(.secondary)
            }.padding()
        }
    }
}

struct BigButton: View {
    let title: String; let action: () -> Void
    init(_ title: String, action: @escaping () -> Void) { self.title = title; self.action = action }
    var body: some View {
        Button(action: action) { Text(title).font(.title3).frame(maxWidth: .infinity, minHeight: 56) }.buttonStyle(.borderedProminent)
    }
}

struct DiaryView: View {
    @EnvironmentObject var store: DiaryStore
    var body: some View {
        let _ = store.revision
        List(store.timeline, id: \.epochMillis) { row in
            VStack(alignment: .leading) { Text(row.title); Text(row.localText + (row.linked ? " · linked" : "")).font(.caption).foregroundStyle(.secondary) }
        }.overlay { if store.timeline.isEmpty { Text("Nothing logged yet.") } }
    }
}

struct ReportView: View {
    @EnvironmentObject var store: DiaryStore
    var body: some View {
        let _ = store.revision
        List(store.monthSummary(), id: \.self) { Text($0) }
    }
}
