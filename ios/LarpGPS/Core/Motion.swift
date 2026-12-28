import Foundation

struct Fix: Equatable, Sendable {
    var point: GeoPoint
    var bearing = 0.0
    var speed = 0.0
    var altitude = 0.0
}

/// How the simulated position changes over time.
enum Motion: Equatable, Sendable {
    case hold
    case toward(GeoPoint)
    case route(RouteMotion)
    case wander(center: GeoPoint, radius: Double, target: GeoPoint)

    static func area(center: GeoPoint, radius: Double) -> Motion {
        .wander(center: center, radius: radius, target: pick(center, radius))
    }

    /// Evenly spread over the circle, not bunched in the middle.
    static func pick(_ center: GeoPoint, _ radius: Double) -> GeoPoint {
        Geo.destination(center, bearing: .random(in: 0..<360), metres: radius * Double.random(in: 0...1).squareRoot())
    }
}

struct RouteMotion: Equatable, Sendable {
    let path: RoutePath
    let end: RouteEnd
    var travelled = 0.0
    var reversed = false
    var cruise = 0.0
}

struct MotionStep {
    var fix: Fix
    var motion: Motion
    var arrived = false
}

enum MotionEngine {
    /// Longest step honoured after a stall, so a suspended app cannot cause a huge jump.
    static let maxStep = 5.0
    static let cruiseAltitude = 10_600.0

    static func advance(_ current: Fix, _ motion: Motion, speed: Double, dt raw: Double) -> MotionStep {
        let dt = min(max(raw, 0), maxStep)
        let budget = max(speed, 0) * dt
        switch motion {
        case .hold:
            var fix = current
            fix.speed = 0
            return MotionStep(fix: fix, motion: motion)

        case let .wander(center, radius, target):
            let step = advance(current, .toward(target), speed: speed, dt: dt)
            guard step.arrived else { return MotionStep(fix: step.fix, motion: motion) }
            var fix = step.fix
            fix.speed = speed
            return MotionStep(fix: fix, motion: .wander(center: center, radius: radius, target: Motion.pick(center, radius)))

        case let .toward(target):
            let remaining = Geo.distance(current.point, target)
            let bearing = remaining > 0.01 ? Geo.bearing(current.point, target) : current.bearing
            if remaining <= budget || remaining < 0.05 {
                return MotionStep(fix: Fix(point: target, bearing: bearing), motion: .hold, arrived: true)
            }
            return MotionStep(fix: Fix(point: Geo.destination(current.point, bearing: bearing, metres: budget), bearing: bearing, speed: speed), motion: motion)

        case var .route(route):
            let length = route.path.length
            var travelled = route.travelled + budget
            var arrived = false
            if travelled >= length {
                if route.end == .stop || length < 1 {
                    travelled = length
                    arrived = true
                } else {
                    let legs = Int(travelled / length)
                    travelled = travelled.truncatingRemainder(dividingBy: length)
                    if route.end == .pingPong, legs % 2 == 1 { route.reversed.toggle() }
                }
            }
            let along = route.reversed ? length - travelled : travelled
            let sample = route.path.sample(along)
            let bearing = route.reversed ? Geo.normalizeBearing(sample.heading + 180) : sample.heading
            route.travelled = travelled
            // Flights climb from the start and descend into the end at roughly a 6% gradient.
            let altitude = max(0, min(route.cruise, along * 0.06, (length - along) * 0.06))
            return MotionStep(fix: Fix(point: sample.point, bearing: bearing, speed: arrived ? 0 : speed, altitude: altitude),
                              motion: arrived ? .hold : .route(route), arrived: arrived)
        }
    }

    /// Eases `speed` toward `target` so joystick movement accelerates and brakes smoothly.
    static func ease(_ speed: Double, to target: Double, dt: Double, time: Double = 0.25) -> Double {
        let next = speed + (target - speed) * min(max(dt / time, 0), 1)
        return abs(next - target) < 0.05 ? target : next
    }
}

/// Joystick deflection: x is east, y is north, each in -1...1 before the dead zone.
struct Stick: Equatable, Sendable {
    var x = 0.0
    var y = 0.0

    /// Bearing and throttle (0...1) after removing the dead zone, or nil when idle.
    func resolve(deadZone: Double, sensitivity: Double) -> (bearing: Double, throttle: Double)? {
        let raw = min(1, hypot(x, y))
        guard raw > deadZone, raw > 0 else { return nil }
        let scaled = min(max((raw - deadZone) / (1 - deadZone), 0), 1)
        return (Geo.normalizeBearing(Geo.deg(atan2(x, y))), pow(scaled, 1 / min(max(sensitivity, 0.25), 4)))
    }
}
