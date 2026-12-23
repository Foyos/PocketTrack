package app.pockettrack;

final class WalkingTrack {
    interface StepSink {
        void step(double x, double y, long timestamp);
    }

    private final double stride;
    private final StepSink sink;
    private final float[] previousRotation = new float[9];
    private long rotationTime;
    private long accelerationTime;
    private double filtered;
    private double baseline;
    private long peakTime;
    private long candidateTime;
    private double candidateHeading;
    private boolean followingSteps;
    private double heading;
    private double initialHeading = Double.NaN;
    private double x;
    private double y;

    WalkingTrack(double stride, StepSink sink) {
        this.stride = stride;
        this.sink = sink;
    }

    void rotate(float[] matrix, long timestamp) {
        if (timestamp <= rotationTime) return;
        if (rotationTime != 0) {
            double trace = 0;
            double skew = 0;
            for (int column = 0; column < 3; column++) {
                trace += matrix[column] * previousRotation[column]
                        + matrix[column + 3] * previousRotation[column + 3];
                skew += matrix[column] * previousRotation[column + 3]
                        - matrix[column + 3] * previousRotation[column];
            }
            // Estimate yaw around world vertical without choosing a phone axis.
            heading += Math.atan2(skew, trace);
        }
        System.arraycopy(matrix, 0, previousRotation, 0, 9);
        rotationTime = timestamp;
    }

    void acceleration(double magnitude, long timestamp) {
        if (timestamp <= accelerationTime) return;
        double seconds = (timestamp - accelerationTime) / 1e9;
        if (accelerationTime == 0 || seconds > 0.4) {
            filtered = magnitude;
            baseline = magnitude;
            peakTime = 0;
            candidateTime = 0;
            followingSteps = false;
            accelerationTime = timestamp;
            return;
        }
        accelerationTime = timestamp;
        filtered += (magnitude - filtered) * (1 - Math.exp(-seconds / 0.055));
        baseline += (filtered - baseline) * (1 - Math.exp(-seconds / 0.75));
        double aboveBaseline = filtered - baseline;
        if (aboveBaseline > 0.85 && peakTime == 0) peakTime = timestamp;
        if (peakTime == 0 || aboveBaseline > 0.15) return;
        long width = timestamp - peakTime;
        peakTime = 0;
        if (width < 40_000_000L || width > 380_000_000L || rotationTime == 0
                || Math.abs(timestamp - rotationTime) > 300_000_000L) return;
        acceptCandidate(timestamp);
    }

    private void acceptCandidate(long timestamp) {
        long gap = timestamp - candidateTime;
        if (candidateTime != 0 && gap < 280_000_000L) return;
        if (candidateTime == 0 || gap > 1_450_000_000L) {
            // shortcut: assume consecutive walking steps, revisit after pocket recordings.
            followingSteps = false;
        } else {
            if (!followingSteps) append(candidateHeading, candidateTime);
            append(heading, timestamp);
            followingSteps = true;
        }
        candidateTime = timestamp;
        candidateHeading = heading;
    }

    private void append(double yaw, long timestamp) {
        // shortcut: assume the phone stays oriented in one pocket, add reorientation detection if needed.
        if (Double.isNaN(initialHeading)) initialHeading = yaw;
        x += stride * Math.sin(yaw - initialHeading);
        y += stride * Math.cos(yaw - initialHeading);
        sink.step(x, y, timestamp);
    }
}
