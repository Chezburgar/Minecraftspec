package dev.speccam.camera;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.speccam.util.Easing;
import dev.speccam.util.Interpolation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * An ordered list of keyframes sampled with Catmull-Rom splines for position
 * and unwrapped-angle splines for orientation. Time between keyframes is
 * remapped through the configured easing per segment.
 */
public final class CameraPath {
    private final List<Keyframe> keyframes = new ArrayList<>();
    private Easing easing = Easing.EASE_IN_OUT;

    public synchronized List<Keyframe> keyframes() {
        List<Keyframe> copy = new ArrayList<>(keyframes.size());
        for (Keyframe k : keyframes) copy.add(k.copy());
        return copy;
    }

    public synchronized int size() {
        return keyframes.size();
    }

    public synchronized double duration() {
        return keyframes.isEmpty() ? 0 : keyframes.get(keyframes.size() - 1).time;
    }

    public Easing easing() {
        return easing;
    }

    public void setEasing(Easing easing) {
        this.easing = easing;
    }

    public synchronized void add(Keyframe keyframe) {
        keyframes.add(keyframe);
        sortByTime();
    }

    /** Appends a keyframe {@code gapSeconds} after the current last keyframe. */
    public synchronized void append(Keyframe keyframe, double gapSeconds) {
        keyframe.time = keyframes.isEmpty() ? 0 : duration() + gapSeconds;
        keyframes.add(keyframe);
    }

    public synchronized boolean update(int index, Keyframe replacement) {
        if (index < 0 || index >= keyframes.size()) return false;
        keyframes.set(index, replacement);
        sortByTime();
        return true;
    }

    public synchronized boolean remove(int index) {
        if (index < 0 || index >= keyframes.size()) return false;
        keyframes.remove(index);
        return true;
    }

    public synchronized void clear() {
        keyframes.clear();
    }

    private void sortByTime() {
        keyframes.sort(Comparator.comparingDouble(k -> k.time));
    }

    /**
     * Samples the path at {@code time} seconds. Returns a keyframe holding the
     * interpolated camera state, or null when the path has fewer than two frames.
     */
    public synchronized Keyframe sample(double time) {
        if (keyframes.size() < 2) {
            return keyframes.size() == 1 ? keyframes.get(0).copy() : null;
        }
        double duration = duration();
        double t = Math.max(0, Math.min(time, duration));

        int segment = 0;
        while (segment < keyframes.size() - 2 && t > keyframes.get(segment + 1).time) {
            segment++;
        }

        Keyframe k1 = keyframes.get(segment);
        Keyframe k2 = keyframes.get(segment + 1);
        Keyframe k0 = keyframes.get(Math.max(0, segment - 1));
        Keyframe k3 = keyframes.get(Math.min(keyframes.size() - 1, segment + 2));

        double span = Math.max(1.0e-6, k2.time - k1.time);
        double local = easing.apply(Math.max(0, Math.min(1, (t - k1.time) / span)));

        double x = Interpolation.catmullRom(k0.x, k1.x, k2.x, k3.x, local);
        double y = Interpolation.catmullRom(k0.y, k1.y, k2.y, k3.y, local);
        double z = Interpolation.catmullRom(k0.z, k1.z, k2.z, k3.z, local);

        // Unwrap yaw progressively so the spline never takes the long way around.
        float yaw0 = k0.yaw;
        float yaw1 = Interpolation.unwrapDegrees(k1.yaw, yaw0);
        float yaw2 = Interpolation.unwrapDegrees(k2.yaw, yaw1);
        float yaw3 = Interpolation.unwrapDegrees(k3.yaw, yaw2);
        float yaw = (float) Interpolation.catmullRom(yaw0, yaw1, yaw2, yaw3, local);
        float pitch = (float) Interpolation.catmullRom(k0.pitch, k1.pitch, k2.pitch, k3.pitch, local);
        double fov = Interpolation.lerp(k1.fov, k2.fov, local);

        return new Keyframe(x, y, z, yaw, pitch, fov, t);
    }

    public synchronized JsonArray toJson() {
        JsonArray array = new JsonArray();
        for (Keyframe k : keyframes) array.add(k.toJson());
        return array;
    }

    public synchronized void loadJson(JsonArray array) {
        keyframes.clear();
        for (JsonElement element : array) {
            if (element.isJsonObject()) {
                JsonObject o = element.getAsJsonObject();
                keyframes.add(Keyframe.fromJson(o, null));
            }
        }
        sortByTime();
    }
}
