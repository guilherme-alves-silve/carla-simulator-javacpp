package org.carla.javacpp.api;

import org.carla.javacpp.binding.CarlaNative;

/**
 * Draws shapes and text in the world of the simulator.
 *
 * <p>The helper sends the shapes to the server, which draws them in the
 * world: they show up in the window of the simulator (the view of the
 * spectator), and <b>not</b> in the images of the sensors, so they never
 * reach the observation of an agent.</p>
 *
 * <p>The class is {@link AutoCloseable}: closing it releases the
 * underlying native handle. Closing it does not remove the shapes that
 * were already drawn: use {@link #clearDebugShapes()} and
 * {@link #clearDebugStrings()} for that.</p>
 *
 * <p><b>Life time.</b> A shape drawn with a negative life time (the
 * default) stays on the server forever, and a shape drawn with a
 * positive one disappears when the time elapses. A persistent shape
 * survives the end of its life time, which is what the default of the
 * client SDK does.</p>
 *
 * <p><b>Reference.</b> The tutorial
 * <a href="https://www.youtube.com/watch?v=xpGfje_HHgI">Self-driving in
 * Carla: Tutorial 4+ — Steering along navigation route</a> (Full Sim
 * Driving) shows the use case this class exists for: the route the
 * agent follows along the navigation route is drawn in the window of
 * the simulator, so a human can watch where the car is supposed to go.
 * The same shapes, in Java, are what
 * {@link org.carla.javacpp.agents.navigation.GlobalRoutePlanner} plans
 * and this helper draws.</p>
 *
 * @see World#getDebugHelper()
 * @see org.carla.javacpp.agents.navigation.GlobalRoutePlanner
 * @see <a href="https://www.youtube.com/watch?v=xpGfje_HHgI">Self-driving in Carla: Tutorial 4+ — Steering along navigation route</a>
 */
public final class DebugHelper extends NativeHandle<CarlaNative.DebugHelperHandle> {

    /**
     * The size of a point, in meters, used by the default of
     * {@link #drawPoint(Location)}.
     */
    public static final float DEFAULT_POINT_SIZE = 0.1f;

    /**
     * The thickness of a line, in meters, used by the default of
     * {@link #drawLine(Location, Location)}.
     */
    public static final float DEFAULT_THICKNESS = 0.1f;

    /**
     * The size of the head of an arrow, in meters, used by the default
     * of {@link #drawArrow(Location, Location)}.
     */
    public static final float DEFAULT_ARROW_SIZE = 0.1f;

    /**
     * The life time used by the default of every drawing method: a
     * negative value keeps the shape on the server forever.
     */
    public static final float FOREVER = -1.0f;

    DebugHelper(CarlaNative.DebugHelperHandle handle) {
        super(handle);
    }

    /**
     * Draws a point in the world.
     *
     * <p>The simulator anchors the point to the screen and takes the size
     * as meters, so the shape it draws is a square of {@code size * 100}
     * pixels: {@code 0.1} is a marker of ten pixels, whatever the distance
     * to the camera. A line, on the other hand, is drawn in the world, with
     * its length and its thickness in meters.</p>
     *
     * @param location where to draw it, in world coordinates.
     * @param size     size of the point, in meters: the simulator draws a
     *                 square of {@code size * 100} pixels.
     * @param color    color of the point.
     * @param lifeTime how long the point stays, in seconds; a negative
     *                 value keeps it forever.
     * @param persistent when {@code true}, the point survives the end
     *                   of its life time.
     * @throws CarlaException if the helper is already closed.
     */
    public void drawPoint(Location location, float size, Color color, float lifeTime, boolean persistent) {
        handle().DrawPoint(location.toNative(), size, color.r(), color.g(), color.b(), lifeTime, persistent);
    }

    /**
     * Draws a point in the world with the default size, color and life
     * time: the point is red, {@value #DEFAULT_POINT_SIZE} meters wide
     * and stays forever.
     *
     * @param location where to draw it, in world coordinates.
     * @throws CarlaException if the helper is already closed.
     */
    public void drawPoint(Location location) {
        drawPoint(location, DEFAULT_POINT_SIZE, Color.red(), FOREVER, true);
    }

    /**
     * Draws a line between two points of the world.
     *
     * @param begin      start of the line, in world coordinates.
     * @param end        end of the line, in world coordinates.
     * @param thickness  thickness of the line, in meters.
     * @param color      color of the line.
     * @param lifeTime   how long the line stays, in seconds; a negative
     *                   value keeps it forever.
     * @param persistent when {@code true}, the line survives the end of
     *                   its life time.
     * @throws CarlaException if the helper is already closed.
     */
    public void drawLine(Location begin, Location end, float thickness, Color color, float lifeTime, boolean persistent) {
        handle().DrawLine(begin.toNative(), end.toNative(), thickness, color.r(), color.g(), color.b(), lifeTime, persistent);
    }

    /**
     * Draws a line between two points of the world with the default
     * thickness, color and life time: the line is red,
     * {@value #DEFAULT_THICKNESS} meters thick and stays forever.
     *
     * @param begin start of the line, in world coordinates.
     * @param end   end of the line, in world coordinates.
     * @throws CarlaException if the helper is already closed.
     */
    public void drawLine(Location begin, Location end) {
        drawLine(begin, end, DEFAULT_THICKNESS, Color.red(), FOREVER, true);
    }

    /**
     * Draws an arrow between two points of the world.
     *
     * @param begin      start of the arrow, in world coordinates.
     * @param end        end of the arrow, in world coordinates.
     * @param thickness  thickness of the arrow, in meters.
     * @param arrowSize  size of the head of the arrow, in meters.
     * @param color      color of the arrow.
     * @param lifeTime   how long the arrow stays, in seconds; a
     *                   negative value keeps it forever.
     * @param persistent when {@code true}, the arrow survives the end
     *                   of its life time.
     * @throws CarlaException if the helper is already closed.
     */
    public void drawArrow(Location begin, Location end, float thickness, float arrowSize, Color color, float lifeTime,
            boolean persistent) {
        handle().DrawArrow(begin.toNative(), end.toNative(), thickness, arrowSize, color.r(), color.g(), color.b(), lifeTime,
                persistent);
    }

    /**
     * Draws an arrow between two points of the world with the default
     * thickness, head size, color and life time: the arrow is red and
     * stays forever.
     *
     * @param begin start of the arrow, in world coordinates.
     * @param end   end of the arrow, in world coordinates.
     * @throws CarlaException if the helper is already closed.
     */
    public void drawArrow(Location begin, Location end) {
        drawArrow(begin, end, DEFAULT_THICKNESS, DEFAULT_ARROW_SIZE, Color.red(), FOREVER, true);
    }

    /**
     * Draws a string of text in the world.
     *
     * @param location   where to center the text, in world coordinates.
     * @param text       the text to draw.
     * @param drawShadow when {@code true}, the text casts a shadow.
     * @param color      color of the text.
     * @param lifeTime   how long the text stays, in seconds; a negative
     *                   value keeps it forever.
     * @param persistent when {@code true}, the text survives the end of
     *                   its life time.
     * @throws CarlaException if the helper is already closed.
     */
    public void drawString(Location location, String text, boolean drawShadow, Color color, float lifeTime, boolean persistent) {
        handle().DrawString(location.toNative(), text, drawShadow, color.r(), color.g(), color.b(), lifeTime, persistent);
    }

    /**
     * Draws a string of text in the world with the default color and
     * life time: the text is red and stays forever.
     *
     * @param location where to center the text, in world coordinates.
     * @param text     the text to draw.
     * @throws CarlaException if the helper is already closed.
     */
    public void drawString(Location location, String text) {
        drawString(location, text, false, Color.red(), FOREVER, true);
    }

    /**
     * Removes every shape drawn on the server: the points, the lines
     * and the arrows.
     *
     * @throws CarlaException if the helper is already closed.
     */
    public void clearDebugShapes() {
        handle().ClearDebugShape();
    }

    /**
     * Removes every string of text drawn on the server.
     *
     * @throws CarlaException if the helper is already closed.
     */
    public void clearDebugStrings() {
        handle().ClearDebugString();
    }

    @Override
    protected void release(CarlaNative.DebugHelperHandle handle) {
        handle.deallocate(false);
        CarlaNative.DeleteDebugHelperHandle(handle);
    }
}
