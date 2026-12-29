import MapKit
import SwiftUI

/// Apple's map view with Larp GPS markers and route. UIKit is used because its markers can be dragged reliably.
struct MapCanvas: UIViewRepresentable {
    var look: Look
    var mapLook: MapLook
    var pin: GeoPoint?
    var active: GeoPoint?
    var markers: [Marker]
    var draft: Marker?
    var line: [GeoPoint]
    var road: Bool
    var area: Area?
    var follow: Bool
    /// Space covered by controls, so routes and Apple's legal label stay visible.
    var top: CGFloat
    var bottom: CGFloat
    /// The same at the left edge, with the phone on its side.
    var leading: CGFloat = 0
    var camera: CameraRequest?
    /// Address template of the user's own satellite tiles, or empty.
    var tiles: String
    var onTap: (GeoPoint) -> Void
    var onDrag: (GeoPoint) -> Void
    var onPan: () -> Void
    var onHeading: (Double) -> Void
    /// Centre and camera height, once the map has come to rest.
    var onRest: (GeoPoint, Double) -> Void

    struct Area: Equatable { let center: GeoPoint; let radius: Double }

    func makeCoordinator() -> Coordinator { Coordinator(self) }

    func makeUIView(context: Context) -> MKMapView {
        let map = MKMapView()
        map.delegate = context.coordinator
        map.showsCompass = false
        map.isPitchEnabled = false
        map.accessibilityIdentifier = "map"
        let tap = UITapGestureRecognizer(target: context.coordinator, action: #selector(Coordinator.tapped))
        tap.delegate = context.coordinator
        // A double tap zooms and must not also place a marker.
        for recognizer in map.subviews.first?.gestureRecognizers ?? [] {
            if let double = recognizer as? UITapGestureRecognizer, double.numberOfTapsRequired == 2 { tap.require(toFail: double) }
        }
        map.addGestureRecognizer(tap)
        return map
    }

    func updateUIView(_ map: MKMapView, context: Context) { context.coordinator.update(map, self) }

    static func dismantleUIView(_ map: MKMapView, coordinator: Coordinator) { coordinator.stopDrawing() }

    final class Pin: MKPointAnnotation {
        enum Kind { case place, marker, draft, active }
        let kind: Kind
        let label: String
        init(_ kind: Kind, _ label: String, _ point: GeoPoint) {
            self.kind = kind; self.label = label
            super.init()
            coordinate = point.coordinate
        }
    }

    @MainActor
    final class Coordinator: NSObject, MKMapViewDelegate, UIGestureRecognizerDelegate {
        private var view: MapCanvas
        private var shown: MapCanvas?
        private var pin: Pin?
        private var activePin: Pin?
        private var draftPin: Pin?
        private var markerPins: [Pin] = []
        private var lines: [MKPolyline] = []
        private var circle: MKCircle?
        private var tiles: MKTileOverlay?
        private var drawn = 1.0
        private var drawing: Timer?
        private var lastCamera: UUID?
        private weak var map: MKMapView?

        init(_ view: MapCanvas) { self.view = view }

        func update(_ map: MKMapView, _ new: MapCanvas) {
            self.map = map
            view = new
            let old = shown
            shown = new
            let recolour = old?.look != new.look

            if old?.mapLook != new.mapLook || old?.look.palette.light != new.look.palette.light {
                switch new.mapLook {
                case .themed: map.preferredConfiguration = MKStandardMapConfiguration(elevationStyle: .flat, emphasisStyle: .muted)
                case .standard: map.preferredConfiguration = MKStandardMapConfiguration(elevationStyle: .flat)
                case .satellite: map.preferredConfiguration = MKHybridMapConfiguration(elevationStyle: .flat)
                }
                // The standard map stays light, as on Android; the themed one follows the theme.
                map.overrideUserInterfaceStyle = new.mapLook == .themed && !new.look.palette.light ? .dark : .light
            }
            let source = new.mapLook == .satellite ? new.tiles : ""
            if (tiles?.urlTemplate ?? "") != source {
                if let tiles { map.removeOverlay(tiles) }
                tiles = source.isEmpty ? nil : MKTileOverlay(urlTemplate: source)
                tiles?.maximumZ = 19
                if let tiles { map.insertOverlay(tiles, at: 0, level: .aboveRoads) }
            }
            if old?.top != new.top || old?.bottom != new.bottom || old?.leading != new.leading {
                map.insetsLayoutMarginsFromSafeArea = false
                map.layoutMargins = UIEdgeInsets(top: new.top, left: 14 + new.leading, bottom: new.bottom, right: 14)
            }

            if recolour || old?.pin != new.pin { pin = replace(pin, on: map, with: new.pin.map { Pin(.place, "", $0) }) }
            if recolour || old?.markers != new.markers {
                map.removeAnnotations(markerPins)
                markerPins = new.markers.map { Pin(.marker, $0.label, $0.point) }
                map.addAnnotations(markerPins)
            }
            if !recolour, let draftPin, let draft = new.draft, draftPin.label == draft.label {
                if old?.draft != new.draft { draftPin.coordinate = draft.point.coordinate }
            } else if recolour || old?.draft != new.draft {
                draftPin = replace(draftPin, on: map, with: new.draft.map { Pin(.draft, $0.label, $0.point) })
            }
            showActive(map, new, recolour)

            if recolour || old?.line != new.line || old?.road != new.road { showLine(map, new, animate: old != nil && !recolour && new.draft == nil && new.look.motion > 0) }
            if recolour || old?.area != new.area {
                if let circle { map.removeOverlay(circle) }
                circle = new.area.map { MKCircle(center: $0.center.coordinate, radius: $0.radius) }
                if let circle { map.addOverlay(circle) }
            }
            applyCamera(map, animated: old != nil && new.look.motion > 0)
        }

        private func applyCamera(_ map: MKMapView, animated: Bool) {
            guard let request = view.camera, request.id != lastCamera, map.bounds.height > 0 else { return }
            lastCamera = request.id
            move(map, request.kind, animated: animated)
        }

        private func turn(_ map: MKMapView, animated: Bool, _ change: (MKMapCamera) -> Void) {
            guard let camera = map.camera.copy() as? MKMapCamera else { return }
            change(camera)
            map.setCamera(camera, animated: animated)
        }

        private func replace(_ old: Pin?, on map: MKMapView, with new: Pin?) -> Pin? {
            if let old { map.removeAnnotation(old) }
            if let new { map.addAnnotation(new) }
            return new
        }

        private func showActive(_ map: MKMapView, _ new: MapCanvas, _ recolour: Bool) {
            guard let point = new.active else {
                activePin = replace(activePin, on: map, with: nil)
                return
            }
            if recolour || activePin == nil {
                activePin = replace(activePin, on: map, with: Pin(.active, "", point))
            } else if let activePin, GeoPoint(activePin.coordinate) != point {
                activePin.coordinate = point.coordinate
            } else { return }
            // Following re-centres only when the marker has moved a little, which keeps the map calm.
            if new.follow {
                let at = map.convert(point.coordinate, toPointTo: map)
                let open = map.bounds.inset(by: map.layoutMargins), middle = CGPoint(x: open.midX, y: open.midY)
                if hypot(at.x - middle.x, at.y - middle.y) > 3 { map.setCenter(point.coordinate, animated: false) }
            }
        }

        private func showLine(_ map: MKMapView, _ new: MapCanvas, animate: Bool) {
            stopDrawing()
            map.removeOverlays(lines)
            lines = []
            guard new.line.count > 1 else { return }
            let points = new.line.map(\.coordinate)
            // A wide faint line under a thin bright one gives the glow.
            lines = (0..<2).map { _ in MKPolyline(coordinates: points, count: points.count) }
            drawn = animate ? 0 : 1
            map.addOverlays(lines)
            guard animate else { return }
            let started = Date()
            drawing = Timer.scheduledTimer(withTimeInterval: 1 / 30, repeats: true) { [weak self] timer in
                MainActor.assumeIsolated {
                    guard let self, let map = self.map else { return timer.invalidate() }
                    let k = min(Date().timeIntervalSince(started) / 0.9, 1)
                    self.drawn = k * k * (3 - 2 * k)
                    for line in self.lines {
                        guard let renderer = map.renderer(for: line) as? MKPolylineRenderer else { continue }
                        renderer.strokeEnd = self.drawn
                        renderer.setNeedsDisplay()
                    }
                    if k >= 1 { self.stopDrawing() }
                }
            }
        }

        func stopDrawing() { drawing?.invalidate(); drawing = nil }

        private func move(_ map: MKMapView, _ kind: CameraRequest.Kind, animated: Bool) {
            switch kind {
            case let .zoom(factor): turn(map, animated: animated) { $0.centerCoordinateDistance *= factor }
            case .north: turn(map, animated: animated) { $0.heading = 0 }
            case let .restore(point, distance): turn(map, animated: false) { $0.centerCoordinate = point.coordinate; $0.centerCoordinateDistance = distance }
            case let .go(point, metres):
                let current = map.region.span.latitudeDelta * 111_000
                let size = metres ?? min(current, 8000)
                map.setRegion(MKCoordinateRegion(center: point.coordinate, latitudinalMeters: size, longitudinalMeters: size), animated: animated)
            case let .fit(points):
                let rect = points.map { MKMapRect(origin: MKMapPoint($0.coordinate), size: MKMapSize(width: 1, height: 1)) }.reduce(MKMapRect.null) { $0.union($1) }
                guard !rect.isNull else { return }
                let smallest = 800 * MKMapPointsPerMeterAtLatitude(points[0].lat)
                let shown = rect.insetBy(dx: min(0, (rect.width - smallest) / 2), dy: min(0, (rect.height - smallest) / 2))
                // The map adds this to its layout margins, which already keep clear of the bars and panels.
                map.setVisibleMapRect(shown, edgePadding: UIEdgeInsets(top: 44, left: 22, bottom: 20, right: 22), animated: animated)
            }
        }

        // MARK: Drawing

        func mapView(_ mapView: MKMapView, viewFor annotation: MKAnnotation) -> MKAnnotationView? {
            guard let pin = annotation as? Pin else { return nil }
            let result = MKAnnotationView(annotation: pin, reuseIdentifier: nil)
            result.displayPriority = .required
            if pin.kind == .active {
                result.image = Self.dot(view.look)
                result.zPriority = .max
                result.isAccessibilityElement = true
                result.accessibilityLabel = "Simulated position"
                return result
            }
            let image = Self.pinImage(pin.kind == .place ? nil : pin.label, view.look, scale: pin.kind == .draft ? 1.25 : 1)
            result.image = image
            result.centerOffset = CGPoint(x: 0, y: -image.size.height / 2)
            result.isAccessibilityElement = true
            result.accessibilityLabel = pin.label.isEmpty ? "Chosen place" : "Point \(pin.label)"
            if pin.kind == .draft {
                result.zPriority = .max
                let drag = UIPanGestureRecognizer(target: self, action: #selector(dragged))
                drag.maximumNumberOfTouches = 1
                drag.delegate = self
                result.addGestureRecognizer(drag)
            }
            return result
        }

        func mapView(_ mapView: MKMapView, rendererFor overlay: MKOverlay) -> MKOverlayRenderer {
            if let line = overlay as? MKPolyline {
                let renderer = MKPolylineRenderer(polyline: line)
                let glow = line === lines.first
                renderer.strokeColor = UIColor(glow ? view.look.accent.opacity(0.28) : view.look.accentLight)
                renderer.lineWidth = glow ? 11 : 4.5
                renderer.lineCap = .round
                renderer.lineJoin = .round
                if !view.road, !glow { renderer.lineDashPattern = [2, 8] }
                renderer.strokeEnd = drawn
                return renderer
            }
            if let tiles = overlay as? MKTileOverlay { return MKTileOverlayRenderer(tileOverlay: tiles) }
            if let circle = overlay as? MKCircle {
                let renderer = MKCircleRenderer(circle: circle)
                renderer.fillColor = UIColor(view.look.accent.opacity(0.14))
                renderer.strokeColor = UIColor(view.look.accentLight)
                renderer.lineWidth = 1.5
                return renderer
            }
            return MKOverlayRenderer(overlay: overlay)
        }

        func mapView(_ mapView: MKMapView, regionWillChangeAnimated animated: Bool) {
            // Only a finger on the map turns following off.
            let touching = mapView.subviews.first?.gestureRecognizers?.contains { $0.state == .began || $0.state == .changed } ?? false
            if touching { Task { @MainActor in self.view.onPan() } }
        }

        func mapViewDidChangeVisibleRegion(_ mapView: MKMapView) {
            // The first request can arrive before the map has a size.
            applyCamera(mapView, animated: false)
            let heading = mapView.camera.heading
            Task { @MainActor in self.view.onHeading(heading) }
        }

        func mapView(_ mapView: MKMapView, regionDidChangeAnimated animated: Bool) {
            guard mapView.bounds.height > 0, view.camera == nil || view.camera?.id == lastCamera else { return }
            let point = GeoPoint(mapView.camera.centerCoordinate), distance = mapView.camera.centerCoordinateDistance
            Task { @MainActor in self.view.onRest(point, distance) }
        }

        // MARK: Touch

        @objc func tapped(_ tap: UITapGestureRecognizer) {
            guard let map, tap.state == .ended else { return }
            view.onTap(GeoPoint(map.convert(tap.location(in: map), toCoordinateFrom: map)))
        }

        private var grab = CGPoint.zero

        @objc func dragged(_ pan: UIPanGestureRecognizer) {
            guard let map, let draftPin else { return }
            let finger = pan.location(in: map)
            if pan.state == .began {
                let tip = map.convert(draftPin.coordinate, toPointTo: map)
                grab = CGPoint(x: finger.x - tip.x, y: finger.y - tip.y)
            }
            let point = map.convert(CGPoint(x: finger.x - grab.x, y: finger.y - grab.y), toCoordinateFrom: map)
            draftPin.coordinate = point
            if pan.state == .ended { view.onDrag(GeoPoint(point)) }
        }

        func gestureRecognizer(_ recognizer: UIGestureRecognizer, shouldBeRequiredToFailBy other: UIGestureRecognizer) -> Bool {
            // The map must not scroll while the marker is being dragged.
            recognizer is UIPanGestureRecognizer
        }

        func gestureRecognizer(_ recognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool {
            recognizer is UITapGestureRecognizer
        }

        // MARK: Images

        private static func dot(_ look: Look) -> UIImage {
            UIGraphicsImageRenderer(size: CGSize(width: 40, height: 40)).image { c in
                UIColor(look.accent.opacity(0.25)).setFill()
                c.cgContext.fillEllipse(in: CGRect(x: 0, y: 0, width: 40, height: 40))
                UIColor(look.ink).setFill()
                c.cgContext.fillEllipse(in: CGRect(x: 9, y: 9, width: 22, height: 22))
                UIColor(look.accent).setFill()
                c.cgContext.fillEllipse(in: CGRect(x: 12, y: 12, width: 16, height: 16))
            }
        }

        /// A plain pin, or a filled one carrying a letter or number for route points.
        private static func pinImage(_ label: String?, _ look: Look, scale: CGFloat) -> UIImage {
            let size = CGSize(width: 34, height: 44)
            return UIGraphicsImageRenderer(size: CGSize(width: size.width * scale, height: size.height * scale)).image { c in
                c.cgContext.scaleBy(x: scale, y: scale)
                let r: CGFloat = 14, middle = CGPoint(x: 17, y: 17)
                let path = UIBezierPath()
                path.move(to: CGPoint(x: 17, y: 43))
                path.addCurve(to: CGPoint(x: middle.x - r, y: middle.y), controlPoint1: CGPoint(x: 8, y: 32), controlPoint2: CGPoint(x: middle.x - r, y: 25))
                path.addArc(withCenter: middle, radius: r, startAngle: .pi, endAngle: 0, clockwise: true)
                path.addCurve(to: CGPoint(x: 17, y: 43), controlPoint1: CGPoint(x: middle.x + r, y: 25), controlPoint2: CGPoint(x: 26, y: 32))
                path.close()
                UIColor(label == nil ? look.surface : look.accent).setFill()
                path.fill()
                UIColor(look.accentLight).setStroke()
                path.lineWidth = 2.5
                path.stroke()
                if let label, !label.isEmpty {
                    let font = UIFont.systemFont(ofSize: label.count > 1 ? 13 : 16, weight: .bold)
                    let text = NSAttributedString(string: label, attributes: [.font: font, .foregroundColor: UIColor(look.onAccent)])
                    let box = text.size()
                    text.draw(at: CGPoint(x: middle.x - box.width / 2, y: middle.y - box.height / 2))
                } else {
                    UIColor(label == nil ? look.accent : look.onAccent).setFill()
                    c.cgContext.fillEllipse(in: CGRect(x: middle.x - 5, y: middle.y - 5, width: 10, height: 10))
                }
            }
        }
    }
}
