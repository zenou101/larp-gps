import SwiftUI

struct ScheduleSheet: View {
    @Environment(AppModel.self) private var app
    @Environment(\.look) private var look
    @Environment(\.dismiss) private var dismiss
    @State private var at = Date().addingTimeInterval(3600)
    @State private var daily = false

    var body: some View {
        SheetFrame(title: "Schedule this route") {
            Chips(options: [false, true], selected: daily, label: { $0 ? "Daily" : "Once" }) { daily = $0 }
            if daily { DatePicker("Time", selection: $at, displayedComponents: .hourAndMinute) }
            else { DatePicker("Date and time", selection: $at, in: Date()..., displayedComponents: [.date, .hourAndMinute]) }
            Text("The route is saved to your Library. At that time you get a notification; tap it to start. If Larp GPS is open, the route starts by itself.").font(.footnote).foregroundStyle(look.muted)
            Pill(text: "Schedule", icon: "calendar", kind: .primary) { dismiss(); Task { await app.schedule(at: at, daily: daily) } }
        }
    }
}

struct ScheduleList: View {
    @Environment(AppModel.self) private var app
    @Environment(\.look) private var look
    var body: some View {
        Text("Schedules").font(.headline).padding(.top, 8)
        ForEach(app.schedules) { s in
            let name = app.routeName(s)
            Card {
                HStack {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(name).font(.subheadline.weight(.semibold))
                        Text((s.daily ? "Daily · next " : "Once · ") + s.at.formatted(date: .abbreviated, time: .shortened)).font(.footnote).foregroundStyle(look.muted)
                        if !s.lastResult.isEmpty { Text(s.lastResult).font(.footnote).foregroundStyle(look.muted) }
                    }
                    Spacer(minLength: 8)
                    Toggle("Schedule for \(name)", isOn: Binding(get: { s.enabled }, set: { app.setEnabled(s, $0) })).labelsHidden().tint(look.accent)
                    Button { app.delete(s) } label: { Image(systemName: "trash").foregroundStyle(look.muted).frame(width: 44, height: 44) }.buttonStyle(.plain).accessibilityLabel("Delete schedule for \(name)")
                }
            }
        }
        Text("iPhone does not let an app start by itself, so a schedule sends a notification; tap it to start.").font(.footnote).foregroundStyle(look.muted)
    }
}
