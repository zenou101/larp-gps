package com.larpgps.app

import com.larpgps.app.core.*
import com.larpgps.app.sim.*
import org.junit.Assert.*
import org.junit.Test

private class FakeSink : LocationSink {
    var opened = false
    var failWith: Exception? = null
    val pushed = mutableListOf<Fix>()
    override fun open() { failWith?.let { throw it }; opened = true }
    override fun push(fix: Fix) { failWith?.let { throw it }; pushed += fix }
    override fun close() { opened = false }
}

class GeoTest {
    private val sydney = GeoPoint(-33.8688, 151.2093)
    private val melbourne = GeoPoint(-37.8136, 144.9631)

    @Test fun distanceMatchesKnownValue() = assertEquals(713_400.0, Geo.distance(sydney, melbourne), 2_000.0)

    @Test fun destinationRoundTrips() {
        val p = Geo.destination(sydney, 73.0, 1234.0)
        assertEquals(1234.0, Geo.distance(sydney, p), 0.01)
        assertEquals(73.0, Geo.bearing(sydney, p), 0.01)
    }

    @Test fun destinationWrapsAntimeridian() {
        val p = Geo.destination(GeoPoint(0.0, 179.999), 90.0, 1000.0)
        assertTrue(p.isValid && p.lon < 0)
    }

    @Test fun routeSamplingInterpolates() {
        val a = GeoPoint(0.0, 0.0)
        val b = Geo.destination(a, 90.0, 100.0)
        val c = Geo.destination(b, 0.0, 100.0)
        val path = RoutePath(listOf(a, b, b, c))
        assertEquals(200.0, path.length, 0.01)
        assertEquals(50.0, Geo.distance(a, path.sample(50.0).first), 0.01)
        assertEquals(0.0, path.sample(150.0).second, 0.01)
        assertEquals(c, path.sample(999.0).first)
    }

    @Test fun parsesCoordinates() {
        assertEquals(GeoPoint(-33.86, 151.2), CoordinateParser.parse("-33.86, 151.2"))
        assertEquals(GeoPoint(-33.86, -151.2), CoordinateParser.parse("33.86 S, 151.2 W"))
        assertEquals(GeoPoint(10.0, 20.0), CoordinateParser.parse("10 20"))
    }

    @Test fun rejectsBadCoordinates() {
        listOf("", "91, 0", "0, 181", "Sydney", "12", "1,2,3", "NaN, 0").forEach { assertNull(it, CoordinateParser.parse(it)) }
    }

    @Test fun speedUnits() {
        assertEquals(36.0, SpeedUnit.KMH.fromMps(10.0), 1e-9)
        assertEquals(10.0, SpeedUnit.MPH.toMps(SpeedUnit.MPH.fromMps(10.0)), 1e-9)
    }
}

class MotionTest {
    private val origin = GeoPoint(0.0, 0.0)

    @Test fun movesBySpeedTimesTimeAndArrives() {
        val target = Geo.destination(origin, 90.0, 25.0)
        var step = MotionEngine.advance(Fix(origin), Motion.Toward(target), 10.0, 1.0)
        assertEquals(10.0, Geo.distance(origin, step.fix.point), 0.01)
        repeat(2) { step = MotionEngine.advance(step.fix, step.motion, 10.0, 1.0) }
        assertTrue(step.arrived)
        assertEquals(target, step.fix.point)
    }

    private fun path() = RoutePath(listOf(origin, Geo.destination(origin, 0.0, 100.0)))

    @Test fun routeStops() {
        val step = MotionEngine.advance(Fix(origin), Motion.Route(path(), RouteEnd.STOP, travelled = 98.0), 10.0, 1.0)
        assertTrue(step.arrived)
        assertEquals(Motion.Hold, step.motion)
    }

    @Test fun routeLoops() {
        val step = MotionEngine.advance(Fix(origin), Motion.Route(path(), RouteEnd.LOOP, travelled = 95.0), 10.0, 1.0)
        assertEquals(5.0, (step.motion as Motion.Route).travelled, 0.01)
    }

    @Test fun routeBouncesAndReversesHeading() {
        val step = MotionEngine.advance(Fix(origin), Motion.Route(path(), RouteEnd.PING_PONG, travelled = 95.0), 10.0, 1.0)
        assertTrue((step.motion as Motion.Route).reversed)
        assertEquals(95.0, Geo.distance(origin, step.fix.point), 0.01)
        assertEquals(180.0, step.fix.bearing, 0.01)
    }

    @Test fun stickDeadZoneAndDirection() {
        assertNull(Stick(0.05, 0.05).resolve(0.12, 1.0))
        val (bearing, throttle) = Stick(1.0, 0.0).resolve(0.12, 1.0)!!
        assertEquals(90.0, bearing, 1e-9)
        assertEquals(1.0, throttle, 1e-9)
    }
}

class SimulatorTest {
    private val sink = FakeSink()
    private val sim = Simulator(sink) { 1L }
    private val here = GeoPoint(10.0, 10.0)

    @Test fun startPublishesAndStopReleases() {
        assertTrue(sim.start(here, "Here"))
        assertEquals(Status.ACTIVE, sim.state.value.status)
        assertEquals(here, sink.pushed.last().point)
        sim.stop()
        assertFalse(sink.opened)
        assertEquals(Status.IDLE, sim.state.value.status)
    }

    @Test fun unauthorisedStartReportsError() {
        sink.failWith = SecurityException()
        assertFalse(sim.start(here, "Here"))
        assertEquals(Status.ERROR, sim.state.value.status)
    }

    @Test fun failedUpdateBecomesError() {
        sim.start(here, "Here")
        sink.failWith = IllegalStateException("gone")
        sim.tick(1.0)
        assertEquals(Status.ERROR, sim.state.value.status)
    }

    @Test fun pauseFreezesPositionButKeepsPublishing() {
        sim.start(here, "Here", 10.0)
        sim.moveTo(GeoPoint(11.0, 10.0), "North")
        sim.pause()
        val count = sink.pushed.size
        sim.tick(1.0)
        assertEquals(here, sink.pushed.last().point)
        assertEquals(count + 1, sink.pushed.size)
        sim.resume()
        sim.tick(1.0)
        assertEquals(10.0, Geo.distance(here, sim.state.value.fix!!.point), 0.01)
    }

    @Test fun joystickMovesAndStopsOnRelease() {
        sim.start(here, "Here", 10.0)
        sim.stick = Stick(0.0, 1.0)
        repeat(10) { sim.tick(1.0) }
        val moved = sim.state.value.fix!!.point
        assertTrue(Geo.distance(here, moved) > 90)
        sim.stick = Stick()
        repeat(5) { sim.tick(1.0) }
        val rest = sim.state.value.fix!!.point
        sim.tick(1.0)
        assertEquals(rest, sim.state.value.fix!!.point)
    }

    @Test fun speedChangeAffectsMovement() {
        sim.start(here, "Here", 1.0)
        sim.moveTo(GeoPoint(11.0, 10.0), "North")
        sim.setSpeed(20.0)
        sim.tick(1.0)
        assertEquals(20.0, Geo.distance(here, sim.state.value.fix!!.point), 0.01)
    }

    @Test fun routeReportsProgress() {
        val path = RoutePath(listOf(here, Geo.destination(here, 0.0, 100.0)))
        sim.startRoute(path, RouteEnd.STOP, "r", 40.0)
        sim.tick(1.0)
        assertEquals(40.0, sim.state.value.routeTravelled, 0.01)
        repeat(3) { sim.tick(1.0) }
        assertEquals(path.length, sim.state.value.routeTravelled, 0.01)
    }
}

class GpxTest {
    @Test fun roundTrip() {
        val pts = listOf(GeoPoint(1.0, 2.0), GeoPoint(3.0, 4.0))
        val track = Gpx.parse(Gpx.write("A & <B>", pts, pts).byteInputStream())
        assertEquals("A & <B>", track.name)
        assertEquals(pts, track.points)
    }

    @Test fun rejectsInvalidFiles() {
        listOf("nope", "<kml/>", "<gpx><trkpt lat=\"999\" lon=\"0\"/></gpx>", "<gpx/>",
            "<!DOCTYPE gpx [<!ENTITY a \"b\">]><gpx/>").forEach {
            assertThrows(it, IllegalArgumentException::class.java) { Gpx.parse(it.byteInputStream()) }
        }
    }

    @Test fun aPathGrowsFromItsStartToItsEnd() {
        val path = com.larpgps.app.core.RoutePath(listOf(com.larpgps.app.core.GeoPoint(0.0, 0.0), com.larpgps.app.core.GeoPoint(0.0, 1.0), com.larpgps.app.core.GeoPoint(1.0, 1.0)))
        org.junit.Assert.assertEquals(listOf(path.points[0], path.points[0]), path.upTo(0.0))
        val half = path.upTo(path.length * 0.75)
        org.junit.Assert.assertEquals(3, half.size)
        org.junit.Assert.assertEquals(0.5, half.last().lat, 0.01)
        org.junit.Assert.assertEquals(path.points.last(), path.upTo(path.length).last())
    }
}
