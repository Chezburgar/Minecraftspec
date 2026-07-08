package dev.speccam.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Persisted as config/speccam.json in the game directory.
 */
public final class SpecCamConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** Local control-server port the web panel connects to. */
    public int serverPort = 8777;
    /** Whether the control server starts automatically with the game. */
    public boolean enableControlServer = true;
    /** Default free-camera speed in blocks per second. */
    public double defaultSpeed = 12.0;
    /** Default resolution for high-resolution captures. */
    public int captureWidth = 3840;
    public int captureHeight = 2160;

    public static SpecCamConfig load() {
        Path file = path();
        if (Files.exists(file)) {
            try {
                SpecCamConfig config = GSON.fromJson(Files.readString(file), SpecCamConfig.class);
                if (config != null) return config;
            } catch (Exception ignored) {
                // Fall through and rewrite defaults.
            }
        }
        SpecCamConfig config = new SpecCamConfig();
        config.save();
        return config;
    }

    public void save() {
        try {
            Path file = path();
            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(this));
        } catch (IOException ignored) {
        }
    }

    private static Path path() {
        return FabricLoader.getInstance().getConfigDir().resolve("speccam.json");
    }
}
