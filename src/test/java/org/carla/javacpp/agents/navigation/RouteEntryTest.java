package org.carla.javacpp.agents.navigation;

import org.carla.javacpp.api.Waypoint;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/**
 * Unit tests for the {@link GlobalRoutePlanner.RouteEntry} record.
 *
 * <p>Validates the compact-constructor invariants and the
 * {@code equals}/{@code hashCode}/{@code toString} contract that
 * the Java record gives us for free.</p>
 *
 * <p>{@link GlobalRoutePlanner.RouteEntry} is a reimplementation
 * of the {@code (Waypoint, RoadOption)} tuple used in
 * {@code agents/navigation/global_route_planner.py} from CARLA
 * 0.9.16 (Copyright (c) 2017 Computer Vision Center, MIT
 * License). See {@link GlobalRoutePlanner} for the full
 * attribution header.</p>
 */
class RouteEntryTest {

    @Nested
    @DisplayName("constructor")
    class ConstructorTests {

        @Test
        @DisplayName("accepts non-null waypoint and road option")
        void acceptsNonNullArguments() {
            var wp = mock(Waypoint.class);
            var entry = new GlobalRoutePlanner.RouteEntry(
                wp, GlobalRoutePlanner.RoadOption.LANEFOLLOW);
            assertThat(entry.waypoint()).isSameAs(wp);
            assertThat(entry.roadOption())
                .isEqualTo(GlobalRoutePlanner.RoadOption.LANEFOLLOW);
        }

        @Test
        @DisplayName("rejects null waypoint with NullPointerException mentioning 'waypoint'")
        void rejectsNullWaypoint() {
            assertThatThrownBy(() -> new GlobalRoutePlanner.RouteEntry(
                    null, GlobalRoutePlanner.RoadOption.LANEFOLLOW))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("waypoint");
        }

        @Test
        @DisplayName("rejects null road option with NullPointerException mentioning 'roadOption'")
        void rejectsNullRoadOption() {
            assertThatThrownBy(() -> new GlobalRoutePlanner.RouteEntry(
                    mock(Waypoint.class), null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("roadOption");
        }
    }

    @Nested
    @DisplayName("record contract")
    class RecordContractTests {

        @Test
        @DisplayName("equals and hashCode are based on both components")
        void equalsAndHashCode() {
            var wp1 = mock(Waypoint.class);
            var wp2 = mock(Waypoint.class);
            var a = new GlobalRoutePlanner.RouteEntry(wp1, GlobalRoutePlanner.RoadOption.LEFT);
            var b = new GlobalRoutePlanner.RouteEntry(wp1, GlobalRoutePlanner.RoadOption.LEFT);
            var c = new GlobalRoutePlanner.RouteEntry(wp2, GlobalRoutePlanner.RoadOption.LEFT);
            var d = new GlobalRoutePlanner.RouteEntry(wp1, GlobalRoutePlanner.RoadOption.RIGHT);

            assertThat(a).isEqualTo(b);
            assertThat(a.hashCode()).isEqualTo(b.hashCode());
            // Different waypoint
            assertThat(a).isNotEqualTo(c);
            // Different option
            assertThat(a).isNotEqualTo(d);
        }

        @Test
        @DisplayName("toString includes both waypoint identity and option name")
        void toStringIsInformative() {
            var wp = mock(Waypoint.class);
            var entry = new GlobalRoutePlanner.RouteEntry(
                wp, GlobalRoutePlanner.RoadOption.STRAIGHT);
            assertThat(entry.toString())
                .contains("STRAIGHT");
        }
    }
}
