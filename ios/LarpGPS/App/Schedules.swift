import Foundation
import UserNotifications

/// A saved route to be started at a set time.
struct Schedule: Codable, Identifiable, Equatable {
    var id = UUID()
    var routeId: UUID
    var at: Date
    var daily = false
    var enabled = true
    var lastResult = ""

    /// The next time after `now` at the same local time of day, honouring daylight saving.
    static func nextDaily(_ at: Date, after now: Date) -> Date {
        let calendar = Calendar.current
        return calendar.nextDate(after: now, matching: calendar.dateComponents([.hour, .minute], from: at), matchingPolicy: .nextTime) ?? now.addingTimeInterval(86_400)
    }
}

/// Notifications for schedules. iOS lets no app start by itself, so one tap is needed, as on Android 14.
final class Alerts: NSObject, UNUserNotificationCenterDelegate {
    static let shared = Alerts()
    @MainActor weak var app: AppModel?

    static func allowed() async -> Bool { (try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound])) ?? false }

    static func arm(_ s: Schedule, _ name: String) {
        let center = UNUserNotificationCenter.current()
        center.removePendingNotificationRequests(withIdentifiers: [s.id.uuidString])
        guard s.enabled else { return }
        let content = UNMutableNotificationContent()
        content.title = "\(name) is scheduled now"
        content.body = "Tap to start it in Larp GPS."
        content.sound = .default
        let parts: Set<Calendar.Component> = s.daily ? [.hour, .minute] : [.year, .month, .day, .hour, .minute]
        let trigger = UNCalendarNotificationTrigger(dateMatching: Calendar.current.dateComponents(parts, from: s.at), repeats: s.daily)
        center.add(UNNotificationRequest(identifier: s.id.uuidString, content: content, trigger: trigger))
    }

    /// The app is already open: the route starts by itself, without a banner.
    func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification,
                                withCompletionHandler done: @escaping (UNNotificationPresentationOptions) -> Void) {
        let id = notification.request.identifier
        Task { @MainActor in self.app?.fire(id) }
        done([])
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse, withCompletionHandler done: @escaping () -> Void) {
        let id = response.notification.request.identifier
        Task { @MainActor in self.app?.fire(id) }
        done()
    }
}

extension AppModel {
    func schedule(at chosen: Date, daily: Bool) async {
        // Notifications work in whole minutes.
        var at = Date(timeIntervalSince1970: (chosen.timeIntervalSince1970 / 60).rounded(.down) * 60)
        if at <= Date() {
            guard daily else { toast = "Pick a time in the future"; return }
            at = Schedule.nextDaily(at, after: Date())
        }
        guard let route = planner.saved() else { return }
        guard await askAlerts() else { toast = "Notifications are off for Larp GPS. A schedule needs them; allow them in iPhone Settings."; return }
        // Reuse an identical saved route rather than piling up copies.
        let same = routes.first { $0.name == route.name && $0.stops == route.stops && $0.road == route.road && $0.speed == route.speed && $0.mode == route.mode && $0.radius == route.radius }
        if same == nil { save(route) }
        let new = Schedule(routeId: (same ?? route).id, at: at, daily: daily)
        schedules = (schedules + [new]).sorted { $0.at < $1.at }
        keep(schedules, "schedules")
        armAlert(new, route.name)
        toast = "Scheduled"
    }

    func setEnabled(_ s: Schedule, _ on: Bool) {
        guard let i = schedules.firstIndex(where: { $0.id == s.id }) else { return }
        if on, s.at <= Date() {
            guard s.daily else { toast = "That time has passed. Create a new schedule."; return }
            schedules[i].at = Schedule.nextDaily(s.at, after: Date())
        }
        schedules[i].enabled = on
        keep(schedules, "schedules")
        armAlert(schedules[i], routeName(s))
    }

    func delete(_ s: Schedule) {
        var off = s
        off.enabled = false
        armAlert(off, "")
        schedules.removeAll { $0.id == s.id }
        keep(schedules, "schedules")
    }

    func routeName(_ s: Schedule) -> String { routes.first { $0.id == s.routeId }?.name ?? "Deleted route" }

    /// Runs one due schedule and records what happened.
    func fire(_ id: String) {
        guard let i = schedules.firstIndex(where: { $0.id.uuidString == id }) else { return }
        let result: String
        if let route = routes.first(where: { $0.id == schedules[i].routeId }) {
            if simulator.running { result = "Skipped: another simulation was running" }
            else { result = startSaved(route) ? "Started" : "Could not start: the saved route has no path" }
        } else { result = "Could not start: the saved route was deleted" }
        if result != "Started" { toast = result }
        advance(i, result)
    }

    /// Notes schedules that passed without a tap and prepares the next daily time.
    func reviewSchedules(now: Date = Date()) {
        // A minute of grace leaves room for a tap that is just opening the app.
        for i in schedules.indices where schedules[i].enabled && schedules[i].at.addingTimeInterval(60) <= now { advance(i, "Not started: the notification was not tapped", now) }
    }

    private func advance(_ i: Int, _ result: String, _ now: Date = Date()) {
        schedules[i].lastResult = result
        if schedules[i].daily { schedules[i].at = Schedule.nextDaily(schedules[i].at, after: now) } else { schedules[i].enabled = false }
        keep(schedules, "schedules")
    }

    /// Plays a saved route at once, leaving the route being planned alone.
    @discardableResult
    func startSaved(_ route: SavedRoute) -> Bool {
        if route.mode == .area {
            guard let center = route.stops.last?.point else { return false }
            simulator.startArea(center: center, radius: route.radius > 0 ? route.radius : settings.areaRadius, name: route.name, speed: route.speed, timerMinutes: settings.timerMinutes)
            record(route.name, center, "Area")
        } else {
            guard let path = RoutePath(Planner.line(route.mode, route.stops, route.road, roads: route.mode.profile != nil || route.road.count > 1)), path.length > 0 else { return false }
            simulator.startRoute(path, end: settings.routeEnd, name: route.name, speed: route.speed, cruise: route.mode == .flight ? MotionEngine.cruiseAltitude : 0, timerMinutes: settings.timerMinutes)
            record(route.name, path.points[0], "Route")
        }
        tab = .map
        follow = true
        if let point = simulator.fix?.point { camera = CameraRequest(kind: .go(point, metres: 1500)) }
        return true
    }
}
