package app.pockettrack;

import java.util.ArrayList;
import java.util.List;

public final class WalkingTrackCheck {
    private static final long TICK_NS = 20_000_000L;
    private final List<double[]> points = new ArrayList<>();
    private final WalkingTrack track = new WalkingTrack(0.7,
            (x, y, timestamp) -> points.add(new double[]{x, y}));
    private long time = 1_000_000_000L;

    public static void main(String[] args) {
        WalkingTrackCheck check = new WalkingTrackCheck();
        check.stationary(50, 0);
        check.step(0);
        check.stationary(100, 0);
        require(check.points.isEmpty(), "Isolated motion must not count as walking");
        for (int i = 0; i < 5; i++) check.step(0);
        require(check.points.size() == 5, "Five steps on the straight leg");
        check.endpoint(0, 3.5);
        check.stationary(100, 90);
        require(check.points.size() == 5, "Turning in place must not move the route");
        for (int i = 0; i < 4; i++) check.step(90);
        require(check.points.size() == 9, "Four steps after a pause");
        check.endpoint(2.8, 3.5);
        check.stationary(100, 180);
        for (int i = 0; i < 3; i++) check.step(180);
        check.endpoint(2.8, 1.4);
        check.time += 3_000_000_000L;
        check.stationary(35, 180);
        require(check.points.size() == 12, "Sampling gap must not create phantom steps");
        System.out.println("WalkingTrack checks passed");
    }

    private void stationary(int ticks, double yaw) {
        for (int i = 0; i < ticks; i++) sample(9.81, yaw);
    }

    private void step(double yaw) {
        for (int i = 0; i < 30; i++) {
            double pulse = i >= 4 && i <= 12 ? 3.8 : i > 12 && i <= 18 ? -1.3 : 0;
            sample(9.81 + pulse, yaw);
        }
    }

    private void sample(double acceleration, double yaw) {
        double angle = Math.toRadians(-yaw);
        float c = (float) Math.cos(angle);
        float s = (float) Math.sin(angle);
        track.rotate(new float[]{c, -s, 0, s, c, 0, 0, 0, 1}, time);
        track.acceleration(acceleration, time);
        time += TICK_NS;
    }

    private void endpoint(double x, double y) {
        double[] last = points.get(points.size() - 1);
        require(Math.hypot(last[0] - x, last[1] - y) < 0.000001, "Unexpected route endpoint");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
