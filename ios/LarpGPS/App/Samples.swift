#if DEBUG
import Foundation

extension AppModel {
    /// Example data for the UI tests' second walk through the app. Not part of release builds.
    func fillWithSamples() {
        settings.onboarded = true
        settings.showZoom = true
        settings.joystick = true
        settings.selection = Place(point: GeoPoint(lat: 48.8584, lon: 2.2945), name: "Eiffel Tower", region: "Paris")
        settings.updates.tag = "v99.0.0"
        settings.updates.iphone = true
        settings.updates.notes = "Example release notes for the tests."
        settings.updates.checkedAt = Date()
        save(SavedPlace(name: "Eiffel Tower", point: GeoPoint(lat: 48.8584, lon: 2.2945), note: "Meet at the south leg", folder: "Paris", icon: "star"))
        save(SavedPlace(name: "Louvre", point: GeoPoint(lat: 48.8606, lon: 2.3376), folder: "Paris", icon: "heart"))
        let route = SavedRoute(name: "Tower to Louvre", stops: [Stop(point: GeoPoint(lat: 48.8584, lon: 2.2945), name: "Eiffel Tower"), Stop(point: GeoPoint(lat: 48.8606, lon: 2.3376), name: "Louvre")], speed: 1.4, mode: .straight)
        save(route)
        schedules = [Schedule(routeId: route.id, at: Schedule.nextDaily(Date(), after: Date()), daily: true)]
    }
}
#endif
