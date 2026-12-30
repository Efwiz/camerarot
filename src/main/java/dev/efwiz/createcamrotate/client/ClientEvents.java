package dev.efwiz.createcamrotate.client;

import dev.efwiz.createcamrotate.config.ClientConfig;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.common.NeoForge;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.slf4j.Logger;

/** Client-side contact tracking and camera rotation. */
public final class ClientEvents {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final CreateRotationBridge BRIDGE = new CreateRotationBridge();
    private static final KeyMapping TOGGLE_KEY = new KeyMapping(
        "key.createcamrotate.toggle",
        InputConstants.Type.KEYSYM,
        InputConstants.UNKNOWN.getValue(),
        "key.categories.misc"
    );

    private static final float DEG_TO_RAD = (float) (Math.PI / 180.0);
    private static final float RAD_TO_DEG = (float) (180.0 / Math.PI);

    private static boolean sessionEnabled = true;
    private static boolean bridgeChecked;
    private static boolean bridgeAvailable;

    private static LocalPlayer observedPlayer;
    private static ClientLevel observedLevel;
    private static Entity trackedContraption;
    private static boolean seatedMode;
    private static boolean seatedCreateRotationActive;
    private static Quaternionf seatedInitialRotation;
    private static boolean seatedEulerReferenceValid;
    private static float lastSeatedYaw;
    private static float lastSeatedPitch;
    private static float lastSeatedRoll;

    private static boolean requireFreshContact;
    private static boolean lastPlatformYawValid;
    private static int trackedKind;
    private static float lastPlatformYaw;
    private static long lastContactGameTime = Long.MIN_VALUE;
    private static long lastDebugGameTime = Long.MIN_VALUE;
    private static Vec3 previousPlayerPosition;

    private ClientEvents() {}

    public static void register(IEventBus modBus) {
        modBus.addListener(ClientEvents::registerKeyMappings);
        NeoForge.EVENT_BUS.addListener(ClientEvents::onClientTick);
        NeoForge.EVENT_BUS.addListener(ClientEvents::onRenderFrame);
        // This event runs before Camera.setup. Camera Overhaul applies its own camera
        // offsets after Camera.setup, so our quaternion is composed first rather than
        // replacing Camera Overhaul's final camera rotation.
        NeoForge.EVENT_BUS.addListener(ClientEvents::onComputeCameraAngles);
    }

    private static void registerKeyMappings(RegisterKeyMappingsEvent event) {
        event.register(TOGGLE_KEY);
    }

    private static void onClientTick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        ClientLevel level = minecraft.level;

        while (TOGGLE_KEY.consumeClick()) {
            sessionEnabled = !sessionEnabled;
            resetTracking();
            if (player != null) {
                player.displayClientMessage(
                    Component.translatable(sessionEnabled
                        ? "message.createcamrotate.enabled"
                        : "message.createcamrotate.disabled"),
                    true
                );
            }
        }

        if (player == null || level == null || !player.isAlive() || player.isSpectator()
            || !ClientConfig.ENABLED.get() || !sessionEnabled) {
            resetTracking();
            return;
        }

        if (!bridgeChecked) {
            bridgeChecked = true;
            bridgeAvailable = BRIDGE.initialize(LOGGER);
            if (!bridgeAvailable)
                return;
        }
        if (!bridgeAvailable) {
            resetTracking();
            return;
        }

        if (observedPlayer != player || observedLevel != level) {
            resetTracking();
            observedPlayer = player;
            observedLevel = level;
            previousPlayerPosition = player.position();
        }

        if (player.isPassenger()) {
            Entity candidate = BRIDGE.findSeatedContraption(
                player,
                ClientConfig.ROTATE_ON_BEARINGS.get(),
                ClientConfig.ROTATE_ON_TRAINS.get(),
                ClientConfig.ROTATE_ON_MINECARTS.get()
            );
            if (candidate == null) {
                resetTargetOnly();
                previousPlayerPosition = player.position();
                return;
            }

            boolean createRotationActive = BRIDGE.isCreatePassengerRotationActive();
            if (!seatedMode || candidate != trackedContraption
                || createRotationActive != seatedCreateRotationActive) {
                resetTargetOnly();
                trackedContraption = candidate;
                trackedKind = BRIDGE.classify(
                    candidate,
                    ClientConfig.ROTATE_ON_BEARINGS.get(),
                    ClientConfig.ROTATE_ON_TRAINS.get(),
                    ClientConfig.ROTATE_ON_MINECARTS.get()
                );
                seatedMode = true;
                seatedCreateRotationActive = createRotationActive;
                seatedInitialRotation = BRIDGE.getSeatedCameraRotation(
                    candidate, trackedKind, 1.0F, createRotationActive
                );
                if (ClientConfig.DEBUG_LOGGING.get()) {
                    LOGGER.info("Create Cam Rotate: seated on {} (entity id {}, kind {}).",
                        candidate.getType(), candidate.getId(), trackedKind);
                }
            }

            lastContactGameTime = level.getGameTime();
            previousPlayerPosition = player.position();
            return;
        }

        if (seatedMode) {
            resetTargetOnly();
            previousPlayerPosition = player.position();
            return;
        }

        if (trackedContraption != null && !trackedContraption.isAlive())
            resetTargetOnly();

        Vec3 position = player.position();
        if (previousPlayerPosition != null && previousPlayerPosition.distanceToSqr(position) > 16.0) {
            resetTargetOnly();
            requireFreshContact = true;
        }

        if (minecraft.options.keyJump.isDown() && player.getDeltaMovement().y > 0.18) {
            resetTargetOnly();
            requireFreshContact = true;
            previousPlayerPosition = position;
            return;
        }

        if (!player.onGround()) {
            if (trackedContraption != null) {
                long elapsed = level.getGameTime() - lastContactGameTime;
                if (lastContactGameTime == Long.MIN_VALUE || elapsed > ClientConfig.GRACE_TICKS.get())
                    resetTargetOnly();
            }
            previousPlayerPosition = position;
            return;
        }

        int grace = requireFreshContact ? 0 : ClientConfig.GRACE_TICKS.get();
        Entity candidate = BRIDGE.findContact(
            level,
            player,
            trackedContraption,
            grace,
            ClientConfig.ROTATE_ON_BEARINGS.get(),
            ClientConfig.ROTATE_ON_TRAINS.get(),
            ClientConfig.ROTATE_ON_MINECARTS.get()
        );

        if (candidate != null) {
            int age = Math.max(0, BRIDGE.contactAgeForClient(candidate, player));
            if (requireFreshContact && age == 0)
                requireFreshContact = false;

            if (candidate != trackedContraption) {
                trackedContraption = candidate;
                trackedKind = BRIDGE.classify(
                    candidate,
                    ClientConfig.ROTATE_ON_BEARINGS.get(),
                    ClientConfig.ROTATE_ON_TRAINS.get(),
                    ClientConfig.ROTATE_ON_MINECARTS.get()
                );
                lastPlatformYawValid = false;
                if (ClientConfig.DEBUG_LOGGING.get()) {
                    LOGGER.info("Create Cam Rotate: contact with {} (entity id {}).",
                        candidate.getType(), candidate.getId());
                }
            }
            lastContactGameTime = level.getGameTime() - age;
        } else if (trackedContraption != null) {
            long elapsed = level.getGameTime() - lastContactGameTime;
            if (lastContactGameTime == Long.MIN_VALUE || elapsed > ClientConfig.GRACE_TICKS.get())
                resetTargetOnly();
        }

        previousPlayerPosition = position;
    }

    private static void onRenderFrame(RenderFrameEvent.Pre event) {
        if (seatedMode || !ClientConfig.ENABLED.get() || !sessionEnabled || trackedContraption == null)
            return;

        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        ClientLevel level = minecraft.level;
        if (player == null || level == null || player != observedPlayer || level != observedLevel
            || !player.isAlive() || player.isPassenger() || player.isSpectator()) {
            resetTargetOnly();
            return;
        }

        if (!trackedContraption.isAlive()) {
            resetTargetOnly();
            return;
        }

        if ((trackedKind == 1 && !ClientConfig.ROTATE_ON_BEARINGS.get())
            || (trackedKind == 2 && !ClientConfig.ROTATE_ON_TRAINS.get())
            || (trackedKind == 3 && !ClientConfig.ROTATE_ON_MINECARTS.get())) {
            resetTargetOnly();
            return;
        }

        if (!player.onGround() || !BRIDGE.hasRecentContact(
            trackedContraption, player, ClientConfig.GRACE_TICKS.get())) {
            long elapsed = level.getGameTime() - lastContactGameTime;
            if (lastContactGameTime == Long.MIN_VALUE || elapsed > ClientConfig.GRACE_TICKS.get()) {
                resetTargetOnly();
                return;
            }
        }

        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        float platformYaw = BRIDGE.getPlatformYaw(trackedContraption, trackedKind, partialTick);
        if (!Float.isFinite(platformYaw)) {
            resetTargetOnly();
            return;
        }

        if (!lastPlatformYawValid) {
            lastPlatformYaw = platformYaw;
            lastPlatformYawValid = true;
            return;
        }

        float delta = -Mth.wrapDegrees(platformYaw - lastPlatformYaw);
        lastPlatformYaw = platformYaw;
        delta *= ClientConfig.ROTATION_MULTIPLIER.get().floatValue();
        float max = ClientConfig.MAX_DELTA_YAW_PER_FRAME.get().floatValue();
        delta = Mth.clamp(delta, -max, max);
        if (Math.abs(delta) < 0.0001F)
            return;

        player.setYRot(player.getYRot() + delta);
        player.yRotO += delta;
        player.yHeadRot += delta;
        player.yHeadRotO += delta;

        if (ClientConfig.DEBUG_LOGGING.get()) {
            long time = level.getGameTime();
            if (lastDebugGameTime == Long.MIN_VALUE || time - lastDebugGameTime >= 40) {
                LOGGER.debug("Create Cam Rotate: deltaYaw={} deg, platformYaw={} deg.", delta, platformYaw);
                lastDebugGameTime = time;
            }
        }
    }

    private static void onComputeCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (!seatedMode || !ClientConfig.ENABLED.get() || !sessionEnabled || trackedContraption == null)
            return;

        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        ClientLevel level = minecraft.level;
        if (player == null || level == null || player != observedPlayer || level != observedLevel
            || !player.isAlive() || !player.isPassenger() || !trackedContraption.isAlive()) {
            resetTargetOnly();
            return;
        }

        if (trackedKind != 1)
            return;

        boolean createRotationActive = BRIDGE.isCreatePassengerRotationActive();
        if (createRotationActive != seatedCreateRotationActive) {
            seatedCreateRotationActive = createRotationActive;
            seatedInitialRotation = BRIDGE.getSeatedCameraRotation(
                trackedContraption, trackedKind, 1.0F, createRotationActive
            );
            return;
        }

        float partialTick = (float) event.getPartialTick();
        Quaternionf currentRotation = BRIDGE.getSeatedCameraRotation(
            trackedContraption, trackedKind, partialTick, seatedCreateRotationActive
        );
        if (seatedInitialRotation == null)
            seatedInitialRotation = new Quaternionf(currentRotation);

        Quaternionf platformDelta = new Quaternionf(currentRotation)
            .mul(new Quaternionf(seatedInitialRotation).invert())
            .normalize();

        float multiplier = ClientConfig.ROTATION_MULTIPLIER.get().floatValue();
        if (Math.abs(multiplier - 1.0F) > 0.0001F) {
            platformDelta = new Quaternionf().slerp(platformDelta, multiplier).normalize();
        }

        if (platformDelta.w > 0.999999F
            && Math.abs(platformDelta.x) < 0.0001F
            && Math.abs(platformDelta.y) < 0.0001F
            && Math.abs(platformDelta.z) < 0.0001F) {
            return;
        }

        // Match Camera.setup's YXZ convention. We transform its incoming orientation
        // instead of setting the player's yaw/pitch, preserving mouse-look and other mods.
        Quaternionf cameraRotation = new Quaternionf().rotationYXZ(
            (float) Math.PI - event.getYaw() * DEG_TO_RAD,
            -event.getPitch() * DEG_TO_RAD,
            -event.getRoll() * DEG_TO_RAD
        );
        Quaternionf result = new Quaternionf(platformDelta).mul(cameraRotation).normalize();
        // Decompose relative to the seat frame without allowing Euler's equivalent
        // solutions to jump by 180 degrees when the seat passes through upside-down.
        // Both YXZ solutions represent the same quaternion; choose the one nearest
        // the previous rendered frame. This keeps local pitch limits tied to the
        // seat's own "floor", even when that floor is vertical or upside-down.
        Vector3f euler = result.getEulerAnglesYXZ(new Vector3f());
        float yawA = (float) Math.PI - euler.y;
        float pitchA = -euler.x;
        float rollA = -euler.z;

        float pitchB = pitchA >= 0.0F
            ? (float) Math.PI - pitchA
            : -(float) Math.PI - pitchA;
        float yawB = yawA + (float) Math.PI;
        float rollB = rollA + (float) Math.PI;

        float referenceYaw = seatedEulerReferenceValid
            ? lastSeatedYaw : event.getYaw() * DEG_TO_RAD;
        float referencePitch = seatedEulerReferenceValid
            ? lastSeatedPitch : event.getPitch() * DEG_TO_RAD;
        float referenceRoll = seatedEulerReferenceValid
            ? lastSeatedRoll : event.getRoll() * DEG_TO_RAD;

        yawA = unwrapNear(yawA, referenceYaw);
        pitchA = unwrapNear(pitchA, referencePitch);
        rollA = unwrapNear(rollA, referenceRoll);
        yawB = unwrapNear(yawB, referenceYaw);
        pitchB = unwrapNear(pitchB, referencePitch);
        rollB = unwrapNear(rollB, referenceRoll);

        float costA = angleDistanceSquared(yawA, referenceYaw)
            + angleDistanceSquared(pitchA, referencePitch)
            + angleDistanceSquared(rollA, referenceRoll);
        float costB = angleDistanceSquared(yawB, referenceYaw)
            + angleDistanceSquared(pitchB, referencePitch)
            + angleDistanceSquared(rollB, referenceRoll);

        float yaw = costA <= costB ? yawA : yawB;
        float pitch = costA <= costB ? pitchA : pitchB;
        float roll = costA <= costB ? rollA : rollB;

        seatedEulerReferenceValid = true;
        lastSeatedYaw = yaw;
        lastSeatedPitch = pitch;
        lastSeatedRoll = roll;

        event.setYaw(yaw * RAD_TO_DEG);
        event.setPitch(pitch * RAD_TO_DEG);
        event.setRoll(roll * RAD_TO_DEG);
    }

    private static float unwrapNear(float angle, float reference) {
        return angle + (float) (Math.PI * 2.0)
            * Math.round((reference - angle) / (float) (Math.PI * 2.0));
    }

    private static float angleDistanceSquared(float a, float b) {
        float delta = a - b;
        return delta * delta;
    }

    private static void resetTargetOnly() {
        trackedContraption = null;
        trackedKind = 0;
        lastPlatformYawValid = false;
        lastContactGameTime = Long.MIN_VALUE;
        seatedMode = false;
        seatedInitialRotation = null;
        seatedCreateRotationActive = false;
        seatedEulerReferenceValid = false;
    }

    private static void resetTracking() {
        resetTargetOnly();
        observedPlayer = null;
        observedLevel = null;
        previousPlayerPosition = null;
        requireFreshContact = false;
        lastDebugGameTime = Long.MIN_VALUE;
    }
}
