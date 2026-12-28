import SwiftUI

extension BridgeLink {
    /// One line for Settings and Diagnostics.
    var summary: String {
        guard let pc else { return "Needs Larp GPS Bridge on a Windows PC" }
        switch state {
        case .off: return "\(pc.name) is paired, turned off"
        case .connecting: return "Connecting to \(pc.name)"
        case .waiting: return "\(pc.name) is not reachable. In-app only"
        case .online: return status?.ready == true ? "Connected through \(pc.name)" : "\(pc.name) is not connected to this iPhone"
        }
    }
}

struct BridgePage: View {
    @Environment(AppModel.self) private var app
    @Environment(\.look) private var look
    @State private var link = ""
    @State private var forgetting = false

    private var bridge: BridgeLink { app.bridge }

    var body: some View {
        if let pc = bridge.pc { paired(pc) } else { unpaired }
        if let problem = bridge.problem {
            Card { Text(problem).font(.footnote).foregroundStyle(look.warning).frame(maxWidth: .infinity, alignment: .leading) }.accessibilityIdentifier("bridge-problem")
        }
        Card {
            VStack(alignment: .leading, spacing: 6) {
                Text("How it works").font(.headline)
                Text("The PC uses Apple's own developer services, so the iPhone needs Developer Mode and iOS 17.4 or newer. Nothing hides that the location is simulated, and apps may notice. The PC keeps a journey going while you use other apps or lock the iPhone. When it stops or loses the iPhone, your real location returns.")
                    .font(.footnote).foregroundStyle(look.muted)
            }.frame(maxWidth: .infinity, alignment: .leading)
        }
    }

    @ViewBuilder private var unpaired: some View {
        Card {
            VStack(alignment: .leading, spacing: 12) {
                Text("Move the location of the whole iPhone").font(.headline)
                step(1, "Open Larp GPS Bridge on your Windows PC and connect this iPhone with a cable.")
                step(2, "In Bridge, choose Phone control, turn it on, then choose Pair an iPhone.")
                step(3, "Scan the code with the iPhone's Camera app and open the link.")
            }.frame(maxWidth: .infinity, alignment: .leading)
        }
        Card {
            VStack(alignment: .leading, spacing: 10) {
                Text("Or paste the pairing link").font(.headline)
                Entry(text: $link, prompt: "larpgps://bridge…").textInputAutocapitalization(.never).autocorrectionDisabled().accessibilityIdentifier("pairing-link")
                Pill(text: bridge.state == .connecting ? "Pairing" : "Pair", icon: "link", kind: .primary) {
                    if let code = PairingCode(link) { bridge.offer = code; link = "" } else { app.toast = "This is not a Bridge pairing link." }
                }.disabled(link.isEmpty || bridge.state == .connecting)
            }
        }
    }

    @ViewBuilder private func paired(_ pc: PairedPC) -> some View {
        Card {
            VStack(alignment: .leading, spacing: 14) {
                HStack(spacing: 8) {
                    Circle().fill(color).frame(width: 9, height: 9).accessibilityHidden(true)
                    Text(bridge.summary).font(.headline).accessibilityIdentifier("bridge-state")
                }
                Toggle("Use Bridge for the whole iPhone", isOn: Binding(get: { pc.on }, set: { bridge.turn($0) })).tint(look.accent)
                if bridge.state == .online, let status = bridge.status {
                    if !status.ready {
                        Text(status.error?.message ?? "Connect the iPhone in Bridge with a cable, or over Wi-Fi once that is set up.").font(.footnote).foregroundStyle(look.muted)
                        Pill(text: status.conn == "connecting" ? "Connecting" : "Connect this iPhone", icon: "iphone") { bridge.connectPhone() }.disabled(status.conn != "none")
                    } else if status.sim != "idle" {
                        Text("\(status.name.isEmpty ? "Simulating" : status.name) · \(status.point?.pretty ?? "")").font(.footnote).foregroundStyle(look.muted)
                        if bridge.runsAlone { Pill(text: "Stop it", icon: "stop.fill", kind: .danger) { bridge.stopAlone() } }
                    } else {
                        Text("Ready. Anything you start in Larp GPS now moves the whole iPhone.").font(.footnote).foregroundStyle(look.muted)
                    }
                } else if pc.on {
                    Text("Simulations stay inside Larp GPS until the PC is back. Larp GPS keeps trying while it is open.").font(.footnote).foregroundStyle(look.muted)
                }
            }.frame(maxWidth: .infinity, alignment: .leading)
        }
        Pill(text: "Remove this PC", icon: "trash", kind: .danger) { forgetting = true }
            .confirmationDialog("Remove this PC?", isPresented: $forgetting, titleVisibility: .visible) {
                Button("Remove", role: .destructive) { bridge.forget() }
            } message: { Text("You can pair again at any time.") }
    }

    private var color: Color {
        switch bridge.state {
        case .online: bridge.status?.ready == true ? look.success : look.warning
        case .connecting, .waiting: look.warning
        case .off: look.muted
        }
    }

    private func step(_ n: Int, _ text: String) -> some View {
        HStack(alignment: .top, spacing: 10) {
            Text("\(n)").font(.footnote.weight(.semibold)).frame(width: 24, height: 24).background(look.accent.opacity(0.22), in: Circle())
            Text(text).font(.subheadline).foregroundStyle(look.muted)
        }.accessibilityElement(children: .combine)
    }
}
