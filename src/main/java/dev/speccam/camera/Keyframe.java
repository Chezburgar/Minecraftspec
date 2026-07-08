package dev.speccam.camera;

import com.google.gson.JsonObject;

/**
 * A single camera keyframe: position, orientation, field of view, and the time
 * (in seconds from path start) at which the camera should reach it.
 */
public final class Keyframe {
    public double x;
    public double y;
    public double z;
    public float yaw;
    public float pitch;
    public double fov;
    public double time;

    public Keyframe(double x, double y, double z, float yaw, float pitch, double fov, double time) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.yaw = yaw;
        this.pitch = pitch;
        this.fov = fov;
        this.time = time;
    }

    public Keyframe copy() {
        return new Keyframe(x, y, z, yaw, pitch, fov, time);
    }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("x", x);
        o.addProperty("y", y);
        o.addProperty("z", z);
        o.addProperty("yaw", yaw);
        o.addProperty("pitch", pitch);
        o.addProperty("fov", fov);
        o.addProperty("time", time);
        return o;
    }

    public static Keyframe fromJson(JsonObject o, Keyframe defaults) {
        Keyframe base = defaults != null ? defaults : new Keyframe(0, 100, 0, 0, 0, 70, 0);
        return new Keyframe(
                o.has("x") ? o.get("x").getAsDouble() : base.x,
                o.has("y") ? o.get("y").getAsDouble() : base.y,
                o.has("z") ? o.get("z").getAsDouble() : base.z,
                o.has("yaw") ? o.get("yaw").getAsFloat() : base.yaw,
                o.has("pitch") ? o.get("pitch").getAsFloat() : base.pitch,
                o.has("fov") ? o.get("fov").getAsDouble() : base.fov,
                o.has("time") ? o.get("time").getAsDouble() : base.time
        );
    }
}
