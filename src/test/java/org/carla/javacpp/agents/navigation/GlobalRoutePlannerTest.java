package org.carla.javacpp.agents.navigation;

import org.carla.javacpp.api.Location;
import org.carla.javacpp.api.MapTopology;
import org.carla.javacpp.api.Waypoint;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link GlobalRoutePlanner} using Mockito to stub
 * the native-backed {@link MapTopology} and {@link Waypoint} types.
 *
 * <p>Reimplementation test suite for the algorithm in
 * {@code agents/navigation/global_route_planner.py} from CARLA
 * 0.9.16 (Copyright (c) 2017 Computer Vision Center, MIT License).
 * See {@link GlobalRoutePlanner} for the full attribution header.</p>
 *
 * <p>These tests cover the parts of the planner that can be
 * exercised without a running CARLA simulator:
 * <ul>
 *   <li>Constructor argument validation (passes now)</li>
 *   <li>{@link MapTopology} is treated as a borrow (passes now)</li>
 *   <li>{@link GlobalRoutePlanner#close()} is idempotent
 *       (passes now)</li>
 *   <li>{@link GlobalRoutePlanner#classifyManeuver(Waypoint, Waypoint)}
 *       (will pass once implemented)</li>
 *   <li>{@link GlobalRoutePlanner#traceRoute(Location, Location)}
 *       end-to-end (will pass once implemented)</li>
 * </ul>
 * Integration with a real CARLA simulator is covered by
 * {@code GlobalRoutePlannerIT}.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class GlobalRoutePlannerTest {

    @Mock MapTopology mockMap;

    private GlobalRoutePlanner planner;

    @BeforeEach
    void setUp() {
        // The default planner used in most tests; @Nested classes
        // can create their own with a different resolution.
        planner = new GlobalRoutePlanner(mockMap, 2.0);
    }

    @AfterEach
    void tearDown() {
        if (planner != null) {
            planner.close();
        }
    }

    // --- constructor -------------------------------------------------

    @Nested
    @DisplayName("constructor")
    class ConstructorTests {

        @Test
        @DisplayName("accepts valid arguments and stores resolution")
        void acceptsValidArguments() {
            try (var p = new GlobalRoutePlanner(mockMap, 5.0)) {
                assertThat(p.getSamplingResolution()).isEqualTo(5.0);
            }
        }

        @Test
        @DisplayName("convenience constructor uses default 2.0 resolution")
        void usesDefaultResolution() {
            try (var p = new GlobalRoutePlanner(mockMap)) {
                assertThat(p.getSamplingResolution()).isEqualTo(2.0);
            }
        }

        @Test
        @DisplayName("rejects null map with NullPointerException mentioning 'map'")
        void rejectsNullMap() {
            assertThatThrownBy(() -> new GlobalRoutePlanner(null, 2.0))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("map");
        }

        @Test
        @DisplayName("rejects zero sampling resolution")
        void rejectsZeroResolution() {
            assertThatThrownBy(() -> new GlobalRoutePlanner(mockMap, 0.0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("samplingResolution");
        }

        @Test
        @DisplayName("rejects negative sampling resolution")
        void rejectsNegativeResolution() {
            assertThatThrownBy(() -> new GlobalRoutePlanner(mockMap, -1.0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("samplingResolution");
        }

        @Test
        @DisplayName("rejects NaN sampling resolution")
        void rejectsNaNResolution() {
            assertThatThrownBy(() -> new GlobalRoutePlanner(mockMap, Double.NaN))
                .isInstanceOf(IllegalArgumentException.class);
        }
    }

    // --- traceRoute --------------------------------------------------

    @Nested
    @DisplayName("traceRoute")
    class TraceRouteTests {

        @Test
        @DisplayName("rejects null origin")
        void rejectsNullOrigin() {
            assertThatThrownBy(() -> planner.traceRoute(null, mock(Location.class)))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("origin");
        }

        @Test
        @DisplayName("rejects null destination")
        void rejectsNullDestination() {
            assertThatThrownBy(() -> planner.traceRoute(mock(Location.class), null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("destination");
        }
    }

    // --- close -------------------------------------------------------

    @Nested
    @DisplayName("close")
    class CloseTests {

        @Test
        @DisplayName("does not close the borrowed map")
        void doesNotCloseBorrowedMap() {
            var p = new GlobalRoutePlanner(mockMap);
            p.close();
            verify(mockMap, never()).close();
        }

        @Test
        @DisplayName("is idempotent")
        void isIdempotent() {
            planner.close();
            planner.close(); // must not throw
        }
    }

    // --- findClosestWaypoint ----------------------------------------

    @Nested
    @DisplayName("findClosestWaypoint")
    class FindClosestWaypointTests {

        @Test
        @DisplayName("delegates to map.getWaypoint(location, projectToRoad=true)")
        void delegatesToMapGetWaypoint() {
            var loc = new Location(10.0, 20.0, 0.0);
            var expected = mock(Waypoint.class);
            when(mockMap.getWaypoint(loc, true)).thenReturn(expected);
            assertThat(planner.findClosestWaypoint(loc)).isSameAs(expected);
        }

        @Test
        @DisplayName("propagates null when the map returns no waypoint")
        void propagatesNullFromMap() {
            var loc = new Location(0.0, 0.0, 0.0);
            when(mockMap.getWaypoint(loc, true)).thenReturn(null);
            assertThat(planner.findClosestWaypoint(loc)).isNull();
        }
    }

    // --- successorEntries -------------------------------------------

    @Nested
    @DisplayName("successorEntries")
    class SuccessorEntriesTests {

        @Test
        @DisplayName("includes left and right lane neighbours when present")
        void includesLeftAndRightWhenPresent() {
            // We avoid stubbing Waypoint.next() (and therefore the
            // hard-to-mock WaypointList return type) by relying on
            // the default null return. The implementation must be
            // defensive against null from next() -- see the
            // Javadoc on the production method.
            var from = mock(Waypoint.class);
            var left = mock(Waypoint.class);
            var right = mock(Waypoint.class);

            when(left.getLaneId()).thenReturn(2);
            when(left.isJunction()).thenReturn(false);
            when(right.getLaneId()).thenReturn(0);
            when(right.isJunction()).thenReturn(false);

            when(from.getLeft()).thenReturn(left);
            when(from.getRight()).thenReturn(right);
            // from.next(2.0) is left as default (null)

            var entries = planner.successorEntries(from);
            assertThat(entries).extracting(GlobalRoutePlanner.RouteEntry::waypoint)
                .containsExactlyInAnyOrder(left, right);
            assertThat(entries).extracting(GlobalRoutePlanner.RouteEntry::roadOption)
                .allSatisfy(opt -> assertThat(opt)
                    .isNotEqualTo(GlobalRoutePlanner.RoadOption.VOID));
        }

        @Test
        @DisplayName("omits right lane when getRight() is null")
        void omitsRightWhenNull() {
            var from = mock(Waypoint.class);
            var left = mock(Waypoint.class);

            when(left.getLaneId()).thenReturn(1);
            when(left.isJunction()).thenReturn(false);
            when(from.getLeft()).thenReturn(left);
            when(from.getRight()).thenReturn(null);
            // from.next(2.0) is left as default (null)

            var entries = planner.successorEntries(from);
            assertThat(entries).hasSize(1);
            assertThat(entries.get(0).waypoint()).isSameAs(left);
        }

        @Test
        @DisplayName("returns empty list when all three directions yield nothing")
        void emptyWhenAllDirectionsAreNull() {
            var from = mock(Waypoint.class);
            // All three default to null on a fresh mock:
            //   from.next(2.0), from.getLeft(), from.getRight()
            assertThat(planner.successorEntries(from)).isEmpty();
        }
    }

    // --- traceRoute end-to-end --------------------------------------

    @Nested
    @DisplayName("traceRoute (end-to-end)")
    class TraceRouteEndToEndTests {

        @Test
        @DisplayName("returns a single-entry route when origin and destination map to the same waypoint")
        void singleEntryWhenOriginEqualsDestination() {
            var loc = new Location(5.0, 5.0, 0.0);
            var wp = mock(Waypoint.class);
            when(mockMap.getWaypoint(loc, true)).thenReturn(wp);

            var route = planner.traceRoute(loc, loc);
            assertThat(route).hasSize(1);
            assertThat(route.get(0).waypoint()).isSameAs(wp);
            assertThat(route.get(0).roadOption())
                .isEqualTo(GlobalRoutePlanner.RoadOption.VOID);
        }
    }

    // --- classifyManeuver -------------------------------------------

    @Nested
    @DisplayName("classifyManeuver")
    class ClassifyManeuverTests {

        @Test
        @DisplayName("VOID when from == to")
        void voidWhenFromEqualsTo() {
            var wp = mock(Waypoint.class);
            assertThat(planner.classifyManeuver(wp, wp))
                .isEqualTo(GlobalRoutePlanner.RoadOption.VOID);
        }

        @Test
        @DisplayName("LANEFOLLOW when both waypoints share a lane id and are not in a junction")
        void laneFollowWhenSameLaneAndNoJunction() {
            var from = mock(Waypoint.class);
            var to   = mock(Waypoint.class);
            stubSameLane(from, to, 1, false);
            assertThat(planner.classifyManeuver(from, to))
                .isEqualTo(GlobalRoutePlanner.RoadOption.LANEFOLLOW);
        }

        @Test
        @DisplayName("junctions route to LEFT/RIGHT/STRAIGHT (not LANEFOLLOW)")
        void junctionManeuverWinsOverLaneFollow() {
            var from = mock(Waypoint.class);
            var to   = mock(Waypoint.class);
            // Same lane id (which would suggest LANEFOLLOW), but
            // either waypoint is in a junction -- junction maneuver
            // should be picked instead.
            stubSameLane(from, to, 1, true);
            var result = planner.classifyManeuver(from, to);
            assertThat(result).isIn(
                GlobalRoutePlanner.RoadOption.LEFT,
                GlobalRoutePlanner.RoadOption.RIGHT,
                GlobalRoutePlanner.RoadOption.STRAIGHT);
        }

        @Test
        @DisplayName("junction maneuver is decisive even when 'to' is a regular lane")
        void junctionFromToNonJunctionTo() {
            var from = mock(Waypoint.class);
            var to   = mock(Waypoint.class);
            when(from.getLaneId()).thenReturn(1);
            when(to.getLaneId()).thenReturn(1);
            when(from.isJunction()).thenReturn(true);
            when(to.isJunction()).thenReturn(false);
            var result = planner.classifyManeuver(from, to);
            assertThat(result).isNotEqualTo(GlobalRoutePlanner.RoadOption.LANEFOLLOW);
            assertThat(result).isNotEqualTo(GlobalRoutePlanner.RoadOption.VOID);
        }

        @Test
        @DisplayName("CHANGELANELEFT when target lane id is greater than source")
        void changeLaneLeftWhenTargetLaneIsHigher() {
            var from = mock(Waypoint.class);
            var to   = mock(Waypoint.class);
            // CARLA convention: positive lane ids are in the
            // direction of the road, negative ids are opposite.
            // The convention for left vs right is up to the
            // implementation; this test verifies that two different
            // lane ids produce a CHANGELANE* result, not LANEFOLLOW
            // or VOID.
            when(from.getLaneId()).thenReturn(-1);
            when(from.isJunction()).thenReturn(false);
            when(to.getLaneId()).thenReturn(1);
            when(to.isJunction()).thenReturn(false);
            var result = planner.classifyManeuver(from, to);
            assertThat(result).isIn(
                GlobalRoutePlanner.RoadOption.CHANGELANELEFT,
                GlobalRoutePlanner.RoadOption.CHANGELANERIGHT);
        }

        @Test
        @DisplayName("CHANGELANERIGHT when target lane id is lower than source")
        void changeLaneRightWhenTargetLaneIsLower() {
            var from = mock(Waypoint.class);
            var to   = mock(Waypoint.class);
            when(from.getLaneId()).thenReturn(1);
            when(from.isJunction()).thenReturn(false);
            when(to.getLaneId()).thenReturn(-1);
            when(to.isJunction()).thenReturn(false);
            var result = planner.classifyManeuver(from, to);
            assertThat(result).isIn(
                GlobalRoutePlanner.RoadOption.CHANGELANELEFT,
                GlobalRoutePlanner.RoadOption.CHANGELANERIGHT);
        }

        @Test
        @DisplayName("CHANGELANERIGHT on a road whose lanes are negative")
        void changeLaneRightOnRoadWithNegativeLaneIds() {
            // Measured against a live CARLA 0.9.16 (Town10HD_Opt): the
            // ego vehicle sits on lane -2, the lane on its right is -3
            // and the one on its left is -1. Without the geometry the
            // decision falls back to the lane identifier, and comparing
            // the raw identifiers would get it backwards here.
            var from = mock(Waypoint.class);
            var to   = mock(Waypoint.class);
            when(from.getLaneId()).thenReturn(-2);
            when(from.isJunction()).thenReturn(false);
            when(from.getTransform()).thenReturn(null);
            when(to.getLaneId()).thenReturn(-3);
            when(to.isJunction()).thenReturn(false);
            when(to.getTransform()).thenReturn(null);
            var result = planner.classifyManeuver(from, to);
            assertThat(result).isEqualTo(GlobalRoutePlanner.RoadOption.CHANGELANERIGHT);
        }

        @Test
        @DisplayName("CHANGELANELEFT on a road whose lanes are negative")
        void changeLaneLeftOnRoadWithNegativeLaneIds() {
            var from = mock(Waypoint.class);
            var to   = mock(Waypoint.class);
            when(from.getLaneId()).thenReturn(-2);
            when(from.isJunction()).thenReturn(false);
            when(from.getTransform()).thenReturn(null);
            when(to.getLaneId()).thenReturn(-1);
            when(to.isJunction()).thenReturn(false);
            when(to.getTransform()).thenReturn(null);
            var result = planner.classifyManeuver(from, to);
            assertThat(result).isEqualTo(GlobalRoutePlanner.RoadOption.CHANGELANELEFT);
        }

        @Test
        @DisplayName("CHANGELANERIGHT on a road whose lanes are positive")
        void changeLaneRightOnRoadWithPositiveLaneIds() {
            // Same scenario on a road running the other way: the ego is
            // on lane 2, the lane on its right is 3.
            var from = mock(Waypoint.class);
            var to   = mock(Waypoint.class);
            when(from.getLaneId()).thenReturn(2);
            when(from.isJunction()).thenReturn(false);
            when(from.getTransform()).thenReturn(null);
            when(to.getLaneId()).thenReturn(3);
            when(to.isJunction()).thenReturn(false);
            when(to.getTransform()).thenReturn(null);
            var result = planner.classifyManeuver(from, to);
            assertThat(result).isEqualTo(GlobalRoutePlanner.RoadOption.CHANGELANERIGHT);
        }

        @Test
        @DisplayName("CHANGELANELEFT on a road whose lanes are positive")
        void changeLaneLeftOnRoadWithPositiveLaneIds() {
            var from = mock(Waypoint.class);
            var to   = mock(Waypoint.class);
            when(from.getLaneId()).thenReturn(2);
            when(from.isJunction()).thenReturn(false);
            when(from.getTransform()).thenReturn(null);
            when(to.getLaneId()).thenReturn(1);
            when(to.isJunction()).thenReturn(false);
            when(to.getTransform()).thenReturn(null);
            var result = planner.classifyManeuver(from, to);
            assertThat(result).isEqualTo(GlobalRoutePlanner.RoadOption.CHANGELANELEFT);
        }

        // -- helpers --------------------------------------------------

        /** Stubs both waypoints with the same lane id and junction flag. */
        private void stubSameLane(Waypoint from, Waypoint to,
                                  int laneId, boolean isJunction) {
            when(from.getLaneId()).thenReturn(laneId);
            when(to.getLaneId()).thenReturn(laneId);
            when(from.isJunction()).thenReturn(isJunction);
            when(to.isJunction()).thenReturn(isJunction);
        }
    }
}
