import Foundation
import Observation

/// Moves a simulated position inside this app. iOS gives apps no way to change the location other apps see.
@MainActor
@Observable
final class Simulator {
    enum Status { case idle, active, paused }
    enum Mode: String { case teleport = "Fixed place", move = "Moving", route = "Route", area = "Area", joystick = "Joystick" }

    private(set) var status = Status.idle
    private(set) var mode = Mode.teleport
    private(set) var name = ""
    private(set) var fix: Fix?
    private(set) var motion = Motion.hold
    private(set) var routeLength = 0.0
    private(set) var travelled = 0.0
    private(set) var endsAt: Date?
    var speed = 1.4
    var stick = Stick()
    var deadZone = 0.12
    var sensitivity = 1.0
    /// Seconds between two steps.
    @ObservationIgnored var interval = 0.1

    /// Called when a session ends, with how long it ran and whether the timer ended it.
    @ObservationIgnored var onEnd: (_ seconds: Double, _ byTimer: Bool) -> Void = { _, _ in }

    @ObservationIgnored private var stickSpeed = 0.0
    @ObservationIgnored private var stickBearing = 0.0
    @ObservationIgnored private var startedAt = Date()
    @ObservationIgnored private var loop: Task<Void, Never>?
    @ObservationIgnored private var lastTick = ContinuousClock.now

    var running: Bool { status != .idle }
    /// On the way somewhere, so that Stop first holds the place reached.
    var travelling: Bool { running && motion != .hold }

    func start(at point: GeoPoint, name: String, timerMinutes: Int = 0) {
        begin(point, name, .teleport, .hold, timerMinutes)
    }

    func startRoute(_ path: RoutePath, end: RouteEnd, name: String, speed: Double, cruise: Double = 0, timerMinutes: Int = 0) {
        self.speed = Speed.clamp(speed)
        begin(path.points[0], name, .route, .route(RouteMotion(path: path, end: end, cruise: cruise)), timerMinutes)
        routeLength = path.length
    }

    func startArea(center: GeoPoint, radius: Double, name: String, speed: Double, timerMinutes: Int = 0) {
        self.speed = Speed.clamp(speed)
        begin(center, name, .area, .area(center: center, radius: min(max(radius, 10), 50_000)), timerMinutes)
    }

    private func begin(_ point: GeoPoint, _ name: String, _ mode: Mode, _ motion: Motion, _ minutes: Int) {
        if running { end(byTimer: false) }
        fix = Fix(point: point)
        self.name = name
        self.mode = mode
        self.motion = motion
        routeLength = 0; travelled = 0; stick = Stick(); stickSpeed = 0
        startedAt = Date()
        status = .active
        setTimer(minutes)
        run()
    }

    func jump(to point: GeoPoint, name: String) {
        guard running else { return }
        status = .active; mode = .teleport; self.name = name; motion = .hold; routeLength = 0; travelled = 0; stickSpeed = 0
        fix = Fix(point: point)
    }

    func move(to point: GeoPoint, name: String) {
        guard running else { return }
        status = .active; mode = .move; self.name = name; motion = .toward(point); routeLength = 0; travelled = 0; stickSpeed = 0
    }

    func pause() {
        guard status == .active else { return }
        status = .paused; stick = Stick(); stickSpeed = 0; fix?.speed = 0
    }

    func resume() { if status == .paused { status = .active } }

    /// Ends the journey at the place reached. Returns false if it was already standing still.
    func hold() -> Bool {
        guard travelling else { return false }
        status = .active; mode = .teleport; name = "Stopped place"; motion = .hold; routeLength = 0; travelled = 0; fix?.speed = 0
        return true
    }

    func stop() { if running { end(byTimer: false) } }

    func setTimer(_ minutes: Int) { if running { endsAt = minutes > 0 ? Date().addingTimeInterval(Double(minutes) * 60) : nil } }

    private func end(byTimer: Bool) {
        loop?.cancel(); loop = nil
        let seconds = Date().timeIntervalSince(startedAt)
        status = .idle; fix = nil; motion = .hold; endsAt = nil; stick = Stick(); stickSpeed = 0; routeLength = 0; travelled = 0
        onEnd(seconds, byTimer)
    }

    private func run() {
        lastTick = .now
        loop?.cancel()
        loop = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(self?.interval ?? 0.1))
                guard !Task.isCancelled, let self else { return }
                let now = ContinuousClock.now
                let dt = (now - self.lastTick) / .seconds(1)
                self.lastTick = now
                // iOS suspends the app in the background; the journey carries on from the same spot afterwards.
                self.tick(dt)
            }
        }
    }

    func tick(_ dt: Double) {
        guard running, let fix else { return }
        if let endsAt, Date() >= endsAt { return end(byTimer: true) }
        guard status == .active else { return }
        let push = stick.resolve(deadZone: deadZone, sensitivity: sensitivity)
        if let push { stickBearing = push.bearing }
        let step = min(max(dt, 0), MotionEngine.maxStep)
        stickSpeed = MotionEngine.ease(stickSpeed, to: (push?.throttle ?? 0) * speed, dt: step)
        if push != nil || stickSpeed > 0 {
            // The joystick takes over from any automatic movement.
            mode = .joystick; motion = .hold; routeLength = 0; travelled = 0
            self.fix = Fix(point: Geo.destination(fix.point, bearing: stickBearing, metres: stickSpeed * step), bearing: stickBearing, speed: stickSpeed)
            return
        }
        // Standing still needs no work and no redraw.
        if motion == .hold, fix.speed == 0 { return }
        let next = MotionEngine.advance(fix, motion, speed: speed, dt: step)
        self.fix = next.fix
        motion = next.motion
        if case let .route(route) = next.motion { travelled = route.travelled } else if next.arrived, mode == .route { travelled = routeLength }
    }
}
