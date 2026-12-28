import Foundation
import Observation

/// Moves a simulated position inside this app. iOS gives apps no way to change the location other apps see;
/// with Larp GPS Bridge, `onOrder` passes everything on to the PC, which can.
@MainActor
@Observable
final class Simulator {
    enum Status { case idle, active, paused }
    enum Mode: String { case teleport = "Fixed place", move = "Moving", route = "Route", area = "Area", joystick = "Joystick" }

    /// Something the user did, in the form Bridge needs to repeat it.
    enum Order: Equatable {
        case place(GeoPoint, String)
        case route([GeoPoint], RouteEnd, String, speed: Double, travelled: Double, reversed: Bool)
        case area(GeoPoint, radius: Double, String, speed: Double)
        case speed(Double), stick(bearing: Double, throttle: Double), timer(Date?)
        case pause, resume, stop
    }

    private(set) var status = Status.idle
    private(set) var mode = Mode.teleport
    private(set) var name = ""
    private(set) var fix: Fix?
    private(set) var motion = Motion.hold
    private(set) var routeLength = 0.0
    private(set) var travelled = 0.0
    private(set) var endsAt: Date?
    var speed = 1.4 { didSet { if running, speed != oldValue { onOrder(.speed(speed)) } } }
    var stick = Stick()
    var deadZone = 0.12
    var sensitivity = 1.0
    /// Seconds between two steps.
    @ObservationIgnored var interval = 0.1

    /// Called when a session ends, with how long it ran and whether the timer ended it.
    @ObservationIgnored var onEnd: (_ seconds: Double, _ byTimer: Bool) -> Void = { _, _ in }

    @ObservationIgnored var onOrder: (Order) -> Void = { _ in }
    @ObservationIgnored private var stickHeld = false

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
        // Bridge replaces one simulation with the next, without showing the real location in between.
        if running { end(byTimer: false, quietly: true) }
        fix = Fix(point: point)
        self.name = name
        self.mode = mode
        self.motion = motion
        routeLength = 0; travelled = 0; stick = Stick(); stickSpeed = 0
        startedAt = Date()
        status = .active
        if let snapshot { onOrder(snapshot) }
        setTimer(minutes)
        run()
    }

    func jump(to point: GeoPoint, name: String) {
        guard running else { return }
        status = .active; mode = .teleport; self.name = name; motion = .hold; routeLength = 0; travelled = 0; stickSpeed = 0
        fix = Fix(point: point)
        onOrder(.place(point, name))
    }

    func move(to point: GeoPoint, name: String) {
        guard running else { return }
        status = .active; mode = .move; self.name = name; motion = .toward(point); routeLength = 0; travelled = 0; stickSpeed = 0
        if let snapshot { onOrder(snapshot) }
    }

    func pause() {
        guard status == .active else { return }
        status = .paused; stick = Stick(); stickSpeed = 0; fix?.speed = 0
        onOrder(.pause)
    }

    func resume() { if status == .paused { status = .active; onOrder(.resume) } }

    /// Ends the journey at the place reached. Returns false if it was already standing still.
    func hold() -> Bool {
        guard travelling else { return false }
        status = .active; mode = .teleport; name = "Stopped place"; motion = .hold; routeLength = 0; travelled = 0; fix?.speed = 0
        if let snapshot { onOrder(snapshot) }
        return true
    }

    /// `quietly` when the PC already ended it.
    func stop(quietly: Bool = false) { if running { end(byTimer: false, quietly: quietly) } }

    func setTimer(_ minutes: Int) {
        guard running else { return }
        endsAt = minutes > 0 ? Date().addingTimeInterval(Double(minutes) * 60) : nil
        onOrder(.timer(endsAt))
    }

    /// Everything Bridge needs to take over from here.
    var snapshot: Order? {
        guard running, let fix else { return nil }
        switch motion {
        case .hold: return .place(fix.point, name)
        case let .toward(target): return Geo.distance(fix.point, target) > 0.5 ? .route([fix.point, target], .stop, name, speed: speed, travelled: 0, reversed: false) : .place(target, name)
        case let .route(route): return .route(route.path.points, route.end, name, speed: speed, travelled: route.travelled, reversed: route.reversed)
        case let .wander(center, radius, _): return .area(center, radius: radius, name, speed: speed)
        }
    }

    /// Takes over what the PC reports. Small differences are network delay and would only make the marker jump.
    func follow(_ point: GeoPoint, bearing: Double, moving: Double, paused: Bool, mode remote: String, travelled remoteTravelled: Double?, reversed: Bool) {
        guard running, let fix, point.isValid else { return }
        status = paused ? .paused : .active
        let off = Geo.distance(fix.point, point) > max(15, speed * 2.5)
        switch (remote, motion) {
        case (_, .hold) where remote == "place" || remote == "joystick":
            if stickHeld || stickSpeed > 0 || !off && moving > 0 { return }
            if Geo.distance(fix.point, point) > 0.5 { self.fix = Fix(point: point, bearing: bearing) }
        case ("route", .route(var route)):
            guard off, let remoteTravelled else { return }
            route.travelled = min(max(remoteTravelled, 0), route.path.length); route.reversed = reversed
            motion = .route(route); travelled = route.travelled
            self.fix = Fix(point: point, bearing: bearing, speed: moving, altitude: fix.altitude)
        case ("route", .toward):
            if off { self.fix = Fix(point: point, bearing: bearing, speed: moving) }
        case let ("area", .wander(center, radius, _)):
            // Both sides pick at random, so this one simply walks to where the PC is.
            motion = .wander(center: center, radius: radius, target: point)
            if off { self.fix = Fix(point: point, bearing: bearing, speed: moving) }
        default:
            // Arrived, or something else was started on the PC.
            motion = .hold; routeLength = 0; travelled = 0
            if mode != .joystick { mode = remote == "place" ? .teleport : .move }
            self.fix = Fix(point: point, bearing: bearing, speed: 0)
        }
    }

    private func end(byTimer: Bool, quietly: Bool = false) {
        loop?.cancel(); loop = nil
        let seconds = Date().timeIntervalSince(startedAt)
        status = .idle; fix = nil; motion = .hold; endsAt = nil; stick = Stick(); stickSpeed = 0; routeLength = 0; travelled = 0; stickHeld = false
        if !quietly { onOrder(.stop) }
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
        if let push { stickBearing = push.bearing; stickHeld = true; onOrder(.stick(bearing: push.bearing, throttle: push.throttle)) }
        else if stickHeld { stickHeld = false; onOrder(.stick(bearing: stickBearing, throttle: 0)) }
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
