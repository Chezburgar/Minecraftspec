package dev.speccam.camera;

import dev.speccam.config.SpecCamConfig;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/**
 * Owns all spectator-camera state. Every mutation happens on the client
 * thread; the render mixin only reads the interpolated pose.
 */
public final class CameraController {
    public enum Mode {
        OFF, FREE, PATH, ORBIT, FOLLOW
    }

    private static final CameraController INSTANCE = new CameraController();

    public static CameraController get() {
        return INSTANCE;
    }

    private Mode mode = Mode.OFF;

    // Free-camera pose. prev* values are last tick's pose for render interpolation.
    private double x, y, z;
    private double prevX, prevY, prevZ;
    private float yaw, pitch;

    private Vec3d velocity = Vec3d.ZERO;
    private double speed = 12.0; // blocks per second
    private double fovOverride = -1; // <= 0 means "use game FOV"

    // Continuous clock, advanced once per client tick.
    private long tickCounter = 0;

    // Path playback.
    private final CameraPath path = new CameraPath();
    private boolean pathPlaying = false;
    private double pathStartTime = 0;
    private boolean pathLoop = false;
    private double pathSpeed = 1.0;

    // Orbit mode.
    private Vec3d orbitCenter = Vec3d.ZERO;
    private boolean orbitAroundPlayer = true;
    private double orbitRadius = 8.0;
    private double orbitHeight = 3.0;
    private double orbitDegreesPerSecond = 20.0;
    private double orbitStartAngle = 0.0;
    private double orbitStartTime = 0.0;

    // Follow mode.
    private double followDistance = 6.0;
    private double followHeight = 2.5;
    private double followSmoothing = 0.12; // per-tick lerp factor

    private volatile boolean dirty = true;

    private CameraController() {
    }

    // ------------------------------------------------------------------
    // Queries
    // ------------------------------------------------------------------

    public Mode mode() {
        return mode;
    }

    public boolean isActive() {
        return mode != Mode.OFF;
    }

    /** True when the mouse and movement keys should drive the camera instead of the player. */
    public boolean isControllingInput() {
        return mode == Mode.FREE;
    }

    public CameraPath path() {
        return path;
    }

    public boolean isPathPlaying() {
        return pathPlaying;
    }

    public double speed() {
        return speed;
    }

    public double fovOverride() {
        return fovOverride;
    }

    public double x() { return x; }
    public double y() { return y; }
    public double z() { return z; }
    public float yaw() { return yaw; }
    public float pitch() { return pitch; }

    public boolean consumeDirty() {
        boolean was = dirty;
        dirty = false;
        return was;
    }

    private void markDirty() {
        dirty = true;
    }

    // ------------------------------------------------------------------
    // Mode changes
    // ------------------------------------------------------------------

    public void toggle(MinecraftClient client) {
        if (mode == Mode.OFF) {
            enterFree(client);
        } else {
            setMode(client, Mode.OFF);
        }
    }

    public void setMode(MinecraftClient client, Mode newMode) {
        if (newMode == mode) return;
        if (newMode != Mode.PATH) pathPlaying = false;
        switch (newMode) {
            case OFF -> {
                mode = Mode.OFF;
                fovOverride = -1;
                actionBar(client, "Spectator camera off", Formatting.YELLOW);
            }
            case FREE -> enterFree(client);
            case ORBIT -> {
                snapToPlayerIfUnset(client);
                orbitStartTime = now();
                orbitStartAngle = Math.toRadians(-yawFromCenter(client));
                mode = Mode.ORBIT;
                actionBar(client, "Orbit camera", Formatting.AQUA);
            }
            case FOLLOW -> {
                snapToPlayerIfUnset(client);
                mode = Mode.FOLLOW;
                actionBar(client, "Follow camera", Formatting.AQUA);
            }
            case PATH -> {
                mode = Mode.PATH;
            }
        }
        markDirty();
    }

    private void enterFree(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        if (mode == Mode.OFF && player != null) {
            // Start slightly above and behind the player's eyes for a natural entry.
            Vec3d eyes = player.getEyePos();
            x = prevX = eyes.x;
            y = prevY = eyes.y + 0.5;
            z = prevZ = eyes.z;
            yaw = player.getYaw();
            pitch = player.getPitch();
        } else {
            prevX = x;
            prevY = y;
            prevZ = z;
        }
        velocity = Vec3d.ZERO;
        mode = Mode.FREE;
        actionBar(client, "Free camera — fly with movement keys, F6 to exit", Formatting.GREEN);
        markDirty();
    }

    private void snapToPlayerIfUnset(MinecraftClient client) {
        if (mode == Mode.OFF && client.player != null) {
            Vec3d eyes = client.player.getEyePos();
            x = prevX = eyes.x;
            y = prevY = eyes.y;
            z = prevZ = eyes.z;
        }
    }

    private float yawFromCenter(MinecraftClient client) {
        Vec3d center = currentOrbitCenter(client);
        double dx = x - center.x;
        double dz = z - center.z;
        return (float) Math.toDegrees(Math.atan2(dz, dx));
    }

    // ------------------------------------------------------------------
    // Direct control (keybinds, web panel)
    // ------------------------------------------------------------------

    public void setPose(double x, double y, double z, Float yaw, Float pitch) {
        this.prevX = this.x = x;
        this.prevY = this.y = y;
        this.prevZ = this.z = z;
        if (yaw != null) this.yaw = MathHelper.wrapDegrees(yaw);
        if (pitch != null) this.pitch = MathHelper.clamp(pitch, -90f, 90f);
        markDirty();
    }

    public void nudge(double dx, double dy, double dz) {
        prevX = x;
        prevY = y;
        prevZ = z;
        x += dx;
        y += dy;
        z += dz;
        markDirty();
    }

    public void rotate(double cursorDeltaX, double cursorDeltaY) {
        yaw = MathHelper.wrapDegrees(yaw + (float) (cursorDeltaX * 0.15));
        pitch = MathHelper.clamp(pitch + (float) (cursorDeltaY * 0.15), -90f, 90f);
    }

    public void setSpeed(double speed) {
        this.speed = MathHelper.clamp(speed, 0.5, 200.0);
        markDirty();
    }

    public void setFovOverride(double fov) {
        this.fovOverride = fov <= 0 ? -1 : MathHelper.clamp(fov, 1.0, 150.0);
        markDirty();
    }

    public void configureOrbit(Vec3d center, boolean aroundPlayer, double radius, double height, double degreesPerSecond) {
        if (center != null) this.orbitCenter = center;
        this.orbitAroundPlayer = aroundPlayer;
        this.orbitRadius = MathHelper.clamp(radius, 1.0, 256.0);
        this.orbitHeight = MathHelper.clamp(height, -64.0, 128.0);
        this.orbitDegreesPerSecond = MathHelper.clamp(degreesPerSecond, -360.0, 360.0);
        markDirty();
    }

    public void configureFollow(double distance, double height, double smoothing) {
        this.followDistance = MathHelper.clamp(distance, 1.0, 64.0);
        this.followHeight = MathHelper.clamp(height, -16.0, 64.0);
        this.followSmoothing = MathHelper.clamp(smoothing, 0.01, 1.0);
        markDirty();
    }

    // ------------------------------------------------------------------
    // Keyframes / path
    // ------------------------------------------------------------------

    /** Adds a keyframe at the current camera pose, 3 seconds after the last one. */
    public void addKeyframeHere(MinecraftClient client) {
        double fov = fovOverride > 0 ? fovOverride
                : (client.options != null ? client.options.getFov().getValue() : 70);
        path.append(new Keyframe(x, y, z, yaw, pitch, fov, 0), 3.0);
        actionBar(client, "Keyframe " + path.size() + " added", Formatting.GREEN);
        markDirty();
    }

    public void playPath(MinecraftClient client, boolean loop, double speedScale) {
        if (path.size() < 2) {
            actionBar(client, "Need at least 2 keyframes to play a path", Formatting.RED);
            return;
        }
        pathLoop = loop;
        pathSpeed = MathHelper.clamp(speedScale, 0.05, 10.0);
        pathStartTime = now();
        pathPlaying = true;
        setMode(client, Mode.PATH);
        actionBar(client, "Playing camera path (" + path.size() + " keyframes)", Formatting.AQUA);
        markDirty();
    }

    public void stopPath(MinecraftClient client) {
        if (!pathPlaying && mode != Mode.PATH) return;
        pathPlaying = false;
        setMode(client, Mode.FREE);
        actionBar(client, "Camera path stopped", Formatting.YELLOW);
        markDirty();
    }

    public void togglePath(MinecraftClient client) {
        if (pathPlaying) {
            stopPath(client);
        } else {
            playPath(client, pathLoop, pathSpeed);
        }
    }

    // ------------------------------------------------------------------
    // Per-tick simulation
    // ------------------------------------------------------------------

    private double now() {
        return tickCounter / 20.0;
    }

    public void clientTick(MinecraftClient client) {
        tickCounter++;
        if (client.player == null) {
            if (mode != Mode.OFF) setMode(client, Mode.OFF);
            return;
        }
        switch (mode) {
            case FREE -> tickFree(client);
            case FOLLOW -> tickFollow(client);
            default -> {
                prevX = x;
                prevY = y;
                prevZ = z;
            }
        }
    }

    private void tickFree(MinecraftClient client) {
        prevX = x;
        prevY = y;
        prevZ = z;

        double forward = 0, sideways = 0, vertical = 0;
        var options = client.options;
        if (options.forwardKey.isPressed()) forward++;
        if (options.backKey.isPressed()) forward--;
        if (options.leftKey.isPressed()) sideways++;
        if (options.rightKey.isPressed()) sideways--;
        if (options.jumpKey.isPressed()) vertical++;
        if (options.sneakKey.isPressed()) vertical--;

        double perTick = speed / 20.0;
        if (options.sprintKey.isPressed()) perTick *= 2.5;

        double yawRad = Math.toRadians(yaw);
        double dx = (-Math.sin(yawRad) * forward - Math.cos(yawRad) * sideways) * perTick;
        double dz = (Math.cos(yawRad) * forward - Math.sin(yawRad) * sideways) * perTick;
        double dy = vertical * perTick;

        // Exponential smoothing gives the camera a weighted, cinematic glide.
        velocity = new Vec3d(
                MathHelper.lerp(0.35, velocity.x, dx),
                MathHelper.lerp(0.35, velocity.y, dy),
                MathHelper.lerp(0.35, velocity.z, dz)
        );
        x += velocity.x;
        y += velocity.y;
        z += velocity.z;
    }

    private void tickFollow(MinecraftClient client) {
        prevX = x;
        prevY = y;
        prevZ = z;
        ClientPlayerEntity player = client.player;
        if (player == null) return;

        double yawRad = Math.toRadians(player.getBodyYaw());
        Vec3d target = player.getPos().add(
                Math.sin(yawRad) * followDistance,
                followHeight,
                -Math.cos(yawRad) * followDistance
        );
        x = MathHelper.lerp(followSmoothing, x, target.x);
        y = MathHelper.lerp(followSmoothing, y, target.y);
        z = MathHelper.lerp(followSmoothing, z, target.z);

        Vec3d eyes = player.getEyePos();
        double dx = eyes.x - x;
        double dy = eyes.y - y;
        double dz = eyes.z - z;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        pitch = (float) -Math.toDegrees(Math.atan2(dy, horizontal));
    }

    private Vec3d currentOrbitCenter(MinecraftClient client) {
        if (orbitAroundPlayer && client.player != null) {
            return client.player.getEyePos();
        }
        return orbitCenter;
    }

    // ------------------------------------------------------------------
    // Render-time pose (called from the Camera mixin)
    // ------------------------------------------------------------------

    /** Immutable pose handed to the render mixin. */
    public record Pose(double x, double y, double z, float yaw, float pitch) {
    }

    public Pose renderPose(float tickDelta) {
        MinecraftClient client = MinecraftClient.getInstance();
        double time = (tickCounter + tickDelta) / 20.0;

        switch (mode) {
            case PATH -> {
                if (pathPlaying) {
                    double duration = path.duration();
                    double t = (time - pathStartTime) * pathSpeed;
                    if (duration > 0 && t > duration) {
                        if (pathLoop) {
                            t %= duration;
                        } else {
                            t = duration;
                            // Finish on the client thread; render thread == client thread in MC.
                            pathPlaying = false;
                            mode = Mode.FREE;
                            markDirty();
                        }
                    }
                    Keyframe sample = path.sample(t);
                    if (sample != null) {
                        x = prevX = sample.x;
                        y = prevY = sample.y;
                        z = prevZ = sample.z;
                        yaw = MathHelper.wrapDegrees(sample.yaw);
                        pitch = MathHelper.clamp(sample.pitch, -90f, 90f);
                        fovOverride = sample.fov;
                    }
                }
                return new Pose(x, y, z, yaw, pitch);
            }
            case ORBIT -> {
                Vec3d center = currentOrbitCenter(client);
                double angle = orbitStartAngle + Math.toRadians(orbitDegreesPerSecond) * (time - orbitStartTime);
                double ox = center.x + Math.cos(angle) * orbitRadius;
                double oy = center.y + orbitHeight;
                double oz = center.z + Math.sin(angle) * orbitRadius;
                x = prevX = ox;
                y = prevY = oy;
                z = prevZ = oz;
                double dx = center.x - ox;
                double dy = center.y - oy;
                double dz = center.z - oz;
                double horizontal = Math.sqrt(dx * dx + dz * dz);
                yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                pitch = (float) -Math.toDegrees(Math.atan2(dy, horizontal));
                return new Pose(ox, oy, oz, yaw, pitch);
            }
            default -> {
                double ix = MathHelper.lerp(tickDelta, prevX, x);
                double iy = MathHelper.lerp(tickDelta, prevY, y);
                double iz = MathHelper.lerp(tickDelta, prevZ, z);
                return new Pose(ix, iy, iz, yaw, pitch);
            }
        }
    }

    // ------------------------------------------------------------------

    public void applyConfigDefaults(SpecCamConfig config) {
        this.speed = config.defaultSpeed;
    }

    private static void actionBar(MinecraftClient client, String message, Formatting color) {
        if (client.player != null) {
            client.player.sendMessage(Text.literal("[SpecCam] " + message).formatted(color), true);
        }
    }
}
