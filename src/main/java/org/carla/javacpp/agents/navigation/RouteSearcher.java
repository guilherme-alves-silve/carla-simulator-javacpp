package org.carla.javacpp.agents.navigation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.function.Function;
import java.util.function.ToDoubleBiFunction;

/**
 * Generic graph search used by {@link GlobalRoutePlanner}.
 *
 * <p>Provides A* and Dijkstra over an abstract graph, defined by a
 * successor function and (for A*) by a heuristic. Both return a
 * {@link SearchResult} holding the shortest path and the total cost;
 * when no path exists, the path is empty and the cost is
 * {@link Double#POSITIVE_INFINITY}.</p>
 *
 * <p>Extracted from the planner so that the algorithms can be tested
 * with synthetic graphs, without needing a running CARLA
 * simulator.</p>
 *
 * <p>Pure Java implementation; the path search pattern is inspired by
 * {@code agents/navigation/global_route_planner.py} from CARLA 0.9.16
 * (Copyright (c) 2017 Computer Vision Center, MIT License). This file
 * is a clean-room reimplementation, licensed under the Apache License
 * 2.0.</p>
 *
 * @param <N> the node type of the graph
 */
final class RouteSearcher<N> {

    /**
     * Result of a shortest path search.
     *
     * @param path      the shortest path from the start to the goal,
     *                  in order; empty if no path exists
     * @param totalCost the sum of the edge costs of {@code path}, or
     *                  {@link Double#POSITIVE_INFINITY} if no path
     *                  exists
     */
    public record SearchResult<N>(List<N> path, double totalCost) {

        /**
         * Defensive copy of the path: the result is immutable and
         * safe for concurrent use.
         */
        public SearchResult {
            path = List.copyOf(path);
        }

        /** Convenience factory for an empty result (no path). */
        public static <N> SearchResult<N> empty() {
            return new SearchResult<>(List.of(), Double.POSITIVE_INFINITY);
        }

        /** {@code true} if a path was found. */
        public boolean isFound() {
            return !path.isEmpty();
        }
    }

    /**
     * Priority queue entry.
     *
     * <p>The {@code g} field is the cost at insertion time: since the
     * queue is reordered only on insertion (lazy deletion), an entry
     * whose {@code g} has already been superseded is discarded when it
     * is removed from the queue.</p>
     */
    private record Entry<N>(double f, double g, long sequence, N node) {}

    /**
     * A* search from {@code start} to {@code goal}.
     *
     * <p>Uses a priority queue ordered by {@code gScore + hScore},
     * where {@code gScore} is the cost already travelled and
     * {@code hScore} is the heuristic estimate. The heuristic must be
     * <em>admissible</em> (never overestimates the real cost) and
     * <em>consistent</em> for the result to be optimal. If the
     * heuristic is inconsistent, the algorithm reopens nodes that were
     * already closed when it finds a better cost, preserving
     * optimality at the cost of more expansions.</p>
     *
     * <p>Reference form:
     * <pre>{@code
     *   openSet = priority queue ordered by f = g + h
     *   gScore: Map<N, Double>          (gScore[start] = 0)
     *   cameFrom: Map<N, N>             (to reconstruct the path)
     *
     *   while openSet not empty:
     *     n = extract the node with the lowest f
     *     if n == goal:  reconstruct the path, return
     *     for each m in successors(n):
     *       tentativeG = gScore[n] + edgeCost(n, m)
     *       if tentativeG < gScore.getOrDefault(m, +inf):
     *         cameFrom[m] = n
     *         gScore[m]   = tentativeG
     *         fScore       = tentativeG + heuristic(m, goal)
     *         openSet.add(m, fScore)
     *
     *   return SearchResult.empty()
     * }</pre>
     *
     * @param start      the start node (not null)
     * @param goal       the goal node (not null)
     * @param successors function returning all the neighbours of a
     *                   given node
     * @param edgeCost   cost of the directed edge {@code (u, v)};
     *                   must be &ge; 0
     * @param heuristic  admissible estimate of the cost of any node
     *                   to the goal
     * @return the shortest path and its cost; empty path if
     *         {@code goal} is unreachable
     */
    public SearchResult<N> aStar(
            N start,
            N goal,
            Function<N, List<N>> successors,
            ToDoubleBiFunction<N, N> edgeCost,
            ToDoubleBiFunction<N, N> heuristic) {
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(goal, "goal");
        Objects.requireNonNull(successors, "successors");
        Objects.requireNonNull(edgeCost, "edgeCost");
        Objects.requireNonNull(heuristic, "heuristic");

        if (start.equals(goal)) {
            return new SearchResult<>(List.of(start), 0.0);
        }

        // gScore[n]: lowest known cost to reach n.
        var gScore = new HashMap<N, Double>();
        // cameFrom[n]: predecessor of n in the best known path.
        var cameFrom = new HashMap<N, N>();
        // Nodes already expanded (allows reopening when the cost improves).
        var closed = new HashSet<N>();

        var open = new PriorityQueue<Entry<N>>(
            Comparator.comparingDouble(Entry<N>::f)
                .thenComparingLong(Entry<N>::sequence));

        long sequence = 0L;
        gScore.put(start, 0.0);
        open.add(new Entry<>(heuristic.applyAsDouble(start, goal), 0.0, sequence++, start));

        while (!open.isEmpty()) {
            Entry<N> current = open.poll();
            N node = current.node();
            double g = gScore.getOrDefault(node, Double.POSITIVE_INFINITY);

            // Stale entry: the cost of this node was already improved
            // after the entry was inserted into the queue.
            if (current.g() > g) {
                continue;
            }
            if (!closed.add(node)) {
                continue;
            }
            if (node.equals(goal)) {
                return new SearchResult<>(reconstruct(cameFrom, start, goal), g);
            }

            List<N> neighbors = successors.apply(node);
            if (neighbors == null) {
                continue;
            }
            for (N neighbor : neighbors) {
                if (neighbor == null || closed.contains(neighbor)) {
                    continue;
                }
                double tentative = g + edgeCost.applyAsDouble(node, neighbor);
                double best = gScore.getOrDefault(neighbor, Double.POSITIVE_INFINITY);
                if (tentative < best) {
                    cameFrom.put(neighbor, node);
                    gScore.put(neighbor, tentative);
                    // Reopens the node: the cost improved, so a
                    // previous expansion may have been done with a
                    // worse g (inconsistent heuristic).
                    closed.remove(neighbor);
                    open.add(new Entry<>(
                        tentative + heuristic.applyAsDouble(neighbor, goal),
                        tentative,
                        sequence++,
                        neighbor));
                }
            }
        }

        return SearchResult.empty();
    }

    /**
     * Dijkstra's algorithm from {@code start} to {@code goal}.
     *
     * <p>Semantically equivalent to
     * {@code aStar(start, goal, successors, edgeCost, (a, b) -> 0.0)}
     * -- provided separately for clarity and to allow direct
     * comparison in the benchmarks.</p>
     *
     * @return the shortest path and its cost; empty path if
     *         {@code goal} is unreachable
     */
    public SearchResult<N> dijkstra(
            N start,
            N goal,
            Function<N, List<N>> successors,
            ToDoubleBiFunction<N, N> edgeCost) {
        return aStar(start, goal, successors, edgeCost, (a, b) -> 0.0);
    }

    /**
     * Reconstructs the path from the {@code cameFrom} map.
     *
     * @return the list of nodes from the start to the goal, in order.
     */
    private List<N> reconstruct(Map<N, N> cameFrom, N start, N goal) {
        var path = new ArrayList<N>();
        N current = goal;
        path.add(current);
        while (!current.equals(start)) {
            N previous = cameFrom.get(current);
            if (previous == null) {
                // Inconsistent graph: without predecessors the path
                // cannot be reconstructed.
                return List.of();
            }
            path.add(previous);
            current = previous;
        }
        Collections.reverse(path);
        return path;
    }
}
