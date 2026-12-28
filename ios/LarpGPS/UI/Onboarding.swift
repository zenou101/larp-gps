import SwiftUI

struct Onboarding: View {
    @Environment(AppModel.self) private var app
    @Environment(\.look) private var look
    @State private var page = 0

    private struct Info { let icon: String; let title: String; let points: [String] }
    private let pages = [
        Info(icon: "location.north.circle", title: "Welcome to Larp GPS", points: ["Plan a route, press start and watch the journey on the map.", "Free. No account, ads, purchases or tracking."]),
        Info(icon: "iphone", title: "What it does on iPhone", points: [
            "The simulated position lives inside this app. Other apps keep seeing your real location.",
            "iOS has no way for an app to change the location of the whole phone.",
            "With an iPhone in Developer Mode, Larp GPS Bridge on a Windows PC can. See Settings, Whole iPhone."]),
        Info(icon: "lock.shield", title: "Your data stays here", points: [
            "Places, routes and history are stored only on this iPhone.",
            "Maps and search come from Apple, road routes from OpenStreetMap's routing service. They see what you look up.",
            "Your real location is asked for only when you tap My location or Recentre. It is not kept as history."]),
    ]

    private func finish() { app.settings.onboarded = true; app.saveNow() }

    var body: some View {
        let info = pages[page]
        ZStack {
            Ambient()
            VStack(spacing: 0) {
                HStack {
                    if page > 0 { GlassButton(icon: "chevron.left", label: "Back") { page -= 1 } }
                    Spacer()
                    Wordmark(font: .headline)
                    Spacer()
                    if page > 0 { Color.clear.frame(width: 46, height: 46) }
                }.frame(minHeight: 46)
                ScrollView {
                    VStack(alignment: .leading, spacing: 18) {
                        Image(systemName: info.icon).font(.system(size: 64, weight: .light)).foregroundStyle(LinearGradient(colors: [look.accentLight, look.accentDeep], startPoint: .top, endPoint: .bottom))
                            .frame(maxWidth: .infinity).padding(.vertical, 40).accessibilityHidden(true)
                        Text(info.title).font(.title.weight(.semibold)).accessibilityAddTraits(.isHeader)
                        ForEach(info.points, id: \.self) { p in
                            HStack(alignment: .firstTextBaseline, spacing: 12) {
                                Image(systemName: "circle.fill").font(.system(size: 6)).foregroundStyle(look.accentLight).accessibilityHidden(true)
                                Text(p).foregroundStyle(look.muted)
                            }
                        }
                    }.id(page).transition(.opacity)
                }.scrollBounceBehavior(.basedOnSize)
                HStack(spacing: 6) {
                    ForEach(pages.indices, id: \.self) { i in Capsule().fill(i == page ? look.accent : look.line).frame(width: i == page ? 22 : 7, height: 7) }
                }.padding(.bottom, 16).accessibilityElement().accessibilityLabel("Page \(page + 1) of \(pages.count)")
                if page < pages.count - 1 {
                    Pill(text: "Continue", kind: .primary) { page += 1 }
                } else {
                    Pill(text: "Show me how it works", kind: .primary) { finish(); app.startTour() }
                    Pill(text: "Skip the tutorial") { finish() }.padding(.top, 8)
                }
            }.padding(20).frame(maxWidth: 560)
        }.animation(look.animation(), value: page)
    }
}
