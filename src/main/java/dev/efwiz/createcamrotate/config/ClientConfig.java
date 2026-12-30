package dev.efwiz.createcamrotate.config;

import net.neoforged.neoforge.common.ModConfigSpec;

public final class ClientConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue ENABLED;
    public static final ModConfigSpec.DoubleValue ROTATION_MULTIPLIER;
    public static final ModConfigSpec.IntValue GRACE_TICKS;
    public static final ModConfigSpec.DoubleValue MAX_DELTA_YAW_PER_FRAME;
    public static final ModConfigSpec.BooleanValue ROTATE_ON_BEARINGS;
    public static final ModConfigSpec.BooleanValue ROTATE_ON_TRAINS;
    public static final ModConfigSpec.BooleanValue ROTATE_ON_MINECARTS;
    public static final ModConfigSpec.BooleanValue DEBUG_LOGGING;
    public static final ModConfigSpec.BooleanValue REVERSE_YAW;
    public static final ModConfigSpec.BooleanValue REVERSE_PITCH;
    public static final ModConfigSpec.BooleanValue REVERSE_ROLL;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.comment("Create Cam Rotate - client-only camera settings").push("camera");
        ENABLED = b.define("enabled", true);
        ROTATION_MULTIPLIER = b.defineInRange("rotationMultiplier", 1.0, 0.0, 5.0);
        GRACE_TICKS = b.defineInRange("graceTicks", 2, 0, 20);
        MAX_DELTA_YAW_PER_FRAME = b.defineInRange("maxDeltaYawPerFrame", 45.0, 0.1, 180.0);
        ROTATE_ON_BEARINGS = b.define("rotateOnBearings", true);
        ROTATE_ON_TRAINS = b.define("rotateOnTrains", true);
        ROTATE_ON_MINECARTS = b.define("rotateOnMinecarts", true);
        DEBUG_LOGGING = b.define("debugLogging", false);

        // Defaults: keep the already-correct compass/world yaw direction,
        // reverse the two aircraft-style tilt axes that were reported backwards.
        REVERSE_YAW = b.define("reverseYaw", false);
        REVERSE_PITCH = b.define("reversePitch", true);
        REVERSE_ROLL = b.define("reverseRoll", true);
        b.pop();
        SPEC = b.build();
    }

    private ClientConfig() {}
}
