package org.carla.javacpp.agents.navigation;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.ToDoubleBiFunction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.offset;

/**
 * Pure unit tests for {@link RouteSearcher}. No CARLA, no native
 * code, no mocks -- it uses a synthetic graph so that the algorithm
 * can be exercised in isolation.
 *
 * <p>Note about the fixture: the cost of each edge is read from the
 * graph itself ({@link #costOf(Map)}), and not from a constant
 * function. The previous version of this suite used a constant cost of
 * {@code 1.0} for every edge, which made the fixture's cost column
 * useless and contradicted the file's own comments (for example, the
 * A-D edge costs 4 in the graph but 1 in the test). The A-D edge is
 * precisely the one that gives A->E a unique minimum cost path of 3
 * (A->B->C->E), since A->D->E costs 5.</p>
 */
class RouteSearcherTest {

    // --- synthetic graph fixture -------------------------------------
    //
    // 5 nodes, undirected, all edges with cost 1 except A-D
    // (cost 4):
    //
    //    A --1-- B --1-- C
    //    |                |
    //    4                1
    //    |                |
    //    D -----------1--- E   (D-E cost 1)
    //
    // Consequences (with the real costs of the graph):
    //   * A->C is unique and costs 2 (A->B->C);
    //   * A->E is unique and costs 3 (A->B->C->E) -- A->D->E would
    //     cost 5;
    //   * C->E is unique and costs 1, because the direct edge C->E
    //     exists;
    //   * C->A is unique and costs 2 (C->B->A).

    private record Node(String id) {}

    private static final Map<Node, Map<Node, Double>> GRAPH = new HashMap<>();
    static {
        GRAPH.put(new Node("A"), new HashMap<>(Map.of(new Node("B"), 1.0, new Node("D"), 4.0)));
        GRAPH.put(new Node("B"), new HashMap<>(Map.of(new Node("A"), 1.0, new Node("C"), 1.0)));
        GRAPH.put(new Node("C"), new HashMap<>(Map.of(new Node("B"), 1.0, new Node("E"), 1.0)));
        GRAPH.put(new Node("D"), new HashMap<>(Map.of(new Node("A"), 4.0, new Node("E"), 1.0)));
        GRAPH.put(new Node("E"), new HashMap<>(Map.of(new Node("C"), 1.0, new Node("D"), 1.0)));
    }

    /**
     * Successors of a node in the given graph.
     */
    private static Function<Node, List<Node>> successorsOf(Map<Node, Map<Node, Double>> graph) {
        return node -> graph.getOrDefault(node, Map.of()).keySet().stream().toList();
    }

    /**
     * Cost of the directed edge {@code (u, v)} read from the graph.
     * Non-existent edges cost {@link Double#POSITIVE_INFINITY}.
     */
    private static ToDoubleBiFunction<Node, Node> costOf(Map<Node, Map<Node, Double>> graph) {
        return (u, v) -> graph.getOrDefault(u, Map.of())
            .getOrDefault(v, Double.POSITIVE_INFINITY);
    }

    private static final Function<Node, List<Node>> SUCCESSORS = successorsOf(GRAPH);

    private static final ToDoubleBiFunction<Node, Node> COST = costOf(GRAPH);

    /**
     * Admissible and consistent heuristic (always 1). Every edge in
     * the graph costs at least 1, so {@code h(u) = 1} is a valid
     * lower bound of the real cost to the goal.
     */
    private static final ToDoubleBiFunction<Node, Node> ADMISSIBLE_HEURISTIC =
        (u, v) -> 1.0;

    private static final Node A = new Node("A");
    private static final Node B = new Node("B");
    private static final Node C = new Node("C");
    private static final Node D = new Node("D");
    private static final Node E = new Node("E");

    private RouteSearcher<Node> searcher;

    @BeforeEach
    void setUp() {
        searcher = new RouteSearcher<>();
    }

    @Nested
    @DisplayName("aStar")
    class AStarTests {

        @Test
        @DisplayName("returns the trivial path when start equals goal")
        void returnsTrivialPathWhenStartEqualsGoal() {
            var result = searcher.aStar(A, A, SUCCESSORS, COST,
                ADMISSIBLE_HEURISTIC);
            assertThat(result.path()).containsExactly(A);
            assertThat(result.totalCost()).isEqualTo(0.0);
            assertThat(result.isFound()).isTrue();
        }

        @Test
        @DisplayName("finds the linear path A -> B -> C")
        void findsLinearPath() {
            var result = searcher.aStar(A, C, SUCCESSORS, COST,
                ADMISSIBLE_HEURISTIC);
            assertThat(result.path()).containsExactly(A, B, C);
            assertThat(result.totalCost()).isEqualTo(2.0);
        }

        @Test
        @DisplayName("finds the direct edge C -> E")
        void findsDirectEdgeToBranch() {
            // The fixture has the direct edge C->E (cost 1); the
            // shortest path is C->E, and not C->D->E.
            var result = searcher.aStar(C, E, SUCCESSORS, COST,
                ADMISSIBLE_HEURISTIC);
            assertThat(result.path()).containsExactly(C, E);
            assertThat(result.totalCost()).isEqualTo(1.0);
        }

        @Test
        @DisplayName("finds the optimal path A -> B -> C -> E")
        void picksOptimalAmongEquallyPricedRoutes() {
            // A->E costs 3 along A->B->C->E; the alternative A->D->E
            // costs 5 (the A-D edge costs 4), so the shortest path is
            // unique.
            var result = searcher.aStar(A, E, SUCCESSORS, COST,
                ADMISSIBLE_HEURISTIC);
            assertThat(result.totalCost()).isEqualTo(3.0);
            assertThat(result.path()).hasSize(4);
            assertThat(result.path().get(0)).isEqualTo(A);
            assertThat(result.path().get(3)).isEqualTo(E);
        }

        @Test
        @DisplayName("returns empty result when goal is unreachable")
        void returnsEmptyWhenGoalUnreachable() {
            var isolated = new Node("Z");
            var graph = new HashMap<>(GRAPH);
            graph.put(isolated, new HashMap<>());
            var result = searcher.aStar(A, isolated, successorsOf(graph), COST,
                ADMISSIBLE_HEURISTIC);
            assertThat(result.isFound()).isFalse();
            assertThat(result.path()).isEmpty();
            assertThat(result.totalCost()).isEqualTo(Double.POSITIVE_INFINITY);
        }

        @Test
        @DisplayName("handles graphs with cycles without infinite looping")
        void handlesCycles() {
            // Inserts a cycle of total cost 1 (A -> X -> A) to verify
            // that the set of closed nodes prevents re-expansion.
            var x = new Node("X");
            var graph = new HashMap<>(GRAPH);
            graph.computeIfAbsent(A, k -> new HashMap<>()).put(x, 0.5);
            graph.put(x, new HashMap<>(Map.of(A, 0.5)));
            var result = searcher.aStar(A, C, successorsOf(graph), costOf(graph),
                ADMISSIBLE_HEURISTIC);
            assertThat(result.totalCost()).isEqualTo(2.0);
            assertThat(result.path().get(0)).isEqualTo(A);
            assertThat(result.path()).doesNotContain(x);
        }

        @Test
        @DisplayName("with zero heuristic, returns same path as Dijkstra")
        void zeroHeuristicBehavesLikeDijkstra() {
            var aStar = searcher.aStar(A, C, SUCCESSORS, COST,
                (u, v) -> 0.0);
            var dijkstra = searcher.dijkstra(A, C, SUCCESSORS, COST);
            assertThat(aStar.path()).isEqualTo(dijkstra.path());
            assertThat(aStar.totalCost()).isEqualTo(dijkstra.totalCost());
        }
    }

    @Nested
    @DisplayName("dijkstra")
    class DijkstraTests {

        @Test
        @DisplayName("finds the linear path A -> B -> C")
        void findsLinearPath() {
            var result = searcher.dijkstra(A, C, SUCCESSORS, COST);
            assertThat(result.path()).containsExactly(A, B, C);
            assertThat(result.totalCost()).isEqualTo(2.0);
        }

        @Test
        @DisplayName("finds the path C -> B -> A going backwards")
        void findsReversePath() {
            var result = searcher.dijkstra(C, A, SUCCESSORS, COST);
            assertThat(result.path()).containsExactly(C, B, A);
            assertThat(result.totalCost()).isEqualTo(2.0);
        }

        @Test
        @DisplayName("returns empty when goal is unreachable")
        void returnsEmptyWhenGoalUnreachable() {
            var isolated = new Node("Z");
            var graph = new HashMap<>(GRAPH);
            graph.put(isolated, new HashMap<>());
            var result = searcher.dijkstra(A, isolated, successorsOf(graph), COST);
            assertThat(result.isFound()).isFalse();
        }
    }

    @Nested
    @DisplayName("consistency between A* and Dijkstra")
    class ConsistencyTests {

        @ParameterizedTest(name = "from {0} to {1}")
        @CsvSource({"A, C", "A, E", "B, D", "C, A", "E, A", "B, E"})
        @DisplayName("both algorithms produce the same cost (A* with admissible heuristic is optimal)")
        void bothAlgorithmsAgreeOnCost(String from, String to) {
            var fromNode = new Node(from);
            var toNode = new Node(to);
            var aStar = searcher.aStar(fromNode, toNode, SUCCESSORS, COST,
                ADMISSIBLE_HEURISTIC);
            var dijkstra = searcher.dijkstra(fromNode, toNode, SUCCESSORS, COST);
            assertThat(aStar.totalCost())
                .as("cost from %s to %s", from, to)
                .isEqualTo(dijkstra.totalCost(), offset(0.0001));
        }
    }

    @Nested
    @DisplayName("regression guards")
    class RegressionTests {

        @Test
        @DisplayName("SearchResult.empty() is a singleton-style empty result")
        void emptyResultIsWellFormed() {
            var empty = RouteSearcher.SearchResult.<Node>empty();
            assertThat(empty.path()).isEmpty();
            assertThat(empty.totalCost()).isEqualTo(Double.POSITIVE_INFINITY);
            assertThat(empty.isFound()).isFalse();
        }
    }
}
