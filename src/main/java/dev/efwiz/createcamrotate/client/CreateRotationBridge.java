package dev.efwiz.createcamrotate.client;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

import dev.efwiz.createcamrotate.config.ClientConfig;
import org.joml.Quaternionf;
import org.slf4j.Logger;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.fml.ModList;

/**
 * Optional Create integration. Create symbols are resolved only after ModList confirms availability.
 * The bridge deliberately uses reflection so Create remains an optional runtime dependency.
 */
final class CreateRotationBridge {
    private static final String CREATE_ID = "create";
    private static final String ABSTRACT = "com.simibubi.create.content.contraptions.AbstractContraptionEntity";
    private static final String CONTROLLED = "com.simibubi.create.content.contraptions.ControlledContraptionEntity";
    private static final String ORIENTED = "com.simibubi.create.content.contraptions.OrientedContraptionEntity";
    private static final String CARRIAGE = "com.simibubi.create.content.trains.entity.CarriageContraptionEntity";
    private static final String BEARING = "com.simibubi.create.content.contraptions.bearing.BearingContraption";
    private static final String CLOCKWORK = "com.simibubi.create.content.contraptions.bearing.ClockworkContraption";
    private static final String PASSENGER_ROTATION =
        "com.simibubi.create.content.contraptions.actors.seat.ContraptionPlayerPassengerRotation";

    private boolean initialized;
    private boolean available;
    private Class<?> abstractClass, controlledClass, orientedClass, carriageClass, bearingClass, clockworkClass;
    private MethodHandle getContraption, getCollisions, getAngle, getAxis, getViewYaw;
    private Field createPassengerRotationActive;

    boolean initialize(Logger logger) {
        if (initialized) return available;
        initialized = true;
        if (!ModList.get().isLoaded(CREATE_ID)) return false;

        try {
            ClassLoader primary = getClass().getClassLoader();
            ClassLoader context = Thread.currentThread().getContextClassLoader();
            abstractClass = load(ABSTRACT, primary, context);
            controlledClass = load(CONTROLLED, primary, context);
            orientedClass = load(ORIENTED, primary, context);
            carriageClass = load(CARRIAGE, primary, context);
            bearingClass = load(BEARING, primary, context);
            clockworkClass = load(CLOCKWORK, primary, context);

            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            getContraption = method(lookup, abstractClass, "getContraption")
                .asType(MethodType.methodType(Object.class, Object.class));
            getCollisions = lookup.unreflectGetter(abstractClass.getField("collidingEntities"))
                .asType(MethodType.methodType(Map.class, Object.class));
            getAngle = method(lookup, controlledClass, "getAngle", float.class)
                .asType(MethodType.methodType(float.class, Object.class, float.class));
            getAxis = method(lookup, controlledClass, "getRotationAxis")
                .asType(MethodType.methodType(Object.class, Object.class));
            getViewYaw = method(lookup, orientedClass, "getViewYRot", float.class)
                .asType(MethodType.methodType(float.class, Object.class, float.class));

            try {
                Class<?> passengerRotation = load(PASSENGER_ROTATION, primary, context);
                createPassengerRotationActive = passengerRotation.getDeclaredField("active");
                createPassengerRotationActive.setAccessible(true);
            } catch (ReflectiveOperationException | LinkageError | SecurityException ignored) {
                createPassengerRotationActive = null;
                logger.debug("Create passenger-rotation state unavailable; assuming enabled.");
            }

            available = true;
            logger.info("Create Cam Rotate: optional Create bridge initialized.");
        } catch (ReflectiveOperationException | LinkageError e) {
            logger.warn("Create API could not be resolved; rotation disabled.", e);
        }
        return available;
    }

    private static Class<?> load(String name, ClassLoader primary, ClassLoader context)
        throws ClassNotFoundException {
        if (primary != null) {
            try { return Class.forName(name, false, primary); }
            catch (ClassNotFoundException ignored) {}
        }
        if (context != null && context != primary) return Class.forName(name, false, context);
        throw new ClassNotFoundException(name);
    }

    private static MethodHandle method(MethodHandles.Lookup lookup, Class<?> type, String name,
                                       Class<?>... parameters) throws ReflectiveOperationException {
        return lookup.unreflect(type.getMethod(name, parameters));
    }

    Entity findContact(ClientLevel level, Player player, Entity previous, int grace,
                       boolean bearings, boolean trains, boolean minecarts) {
        if (!available) return null;
        List<Entity> nearby = level.getEntitiesOfClass(
            Entity.class, player.getBoundingBox().inflate(2, 2, 2), entity -> true);
        Entity best = null;
        int bestAge = Integer.MAX_VALUE;
        double bestDistance = Double.POSITIVE_INFINITY;
        for (Entity entity : nearby) {
            if (!abstractClass.isInstance(entity) || !entity.isAlive()
                || kind(entity, bearings, trains, minecarts) == 0) continue;
            int age = contactAge(entity, player);
            if (age < 0 || age > grace) continue;
            double distance = entity.distanceToSqr(player);
            if (age < bestAge || (age == bestAge
                && (distance < bestDistance - 1e-6
                || (Math.abs(distance - bestDistance) <= 1e-6 && entity == previous)))) {
                best = entity; bestAge = age; bestDistance = distance;
            }
        }
        return best;
    }

    Entity findSeatedContraption(Player player, boolean bearings, boolean trains, boolean minecarts) {
        if (!available || player == null || !player.isPassenger()) return null;
        Entity vehicle = player.getVehicle();
        for (int depth = 0; vehicle != null && depth < 8; depth++, vehicle = vehicle.getVehicle()) {
            if (abstractClass.isInstance(vehicle) && vehicle.isAlive()
                && kind(vehicle, bearings, trains, minecarts) != 0) return vehicle;
        }
        return null;
    }

    boolean isCreatePassengerRotationActive() {
        if (createPassengerRotationActive == null) return true;
        try { return createPassengerRotationActive.getBoolean(null); }
        catch (IllegalAccessException | RuntimeException ignored) { return true; }
    }

    /**
     * Create's contraption angle is converted to a camera-space quaternion.
     * Each aircraft axis has an independent sign switch in the in-game config screen.
     * X = pitch, Y = yaw, Z = roll.
     */
    Quaternionf getSeatedCameraRotation(Entity entity, int kind, float partialTick,
                                         boolean createAlreadyRotatesYaw) {
        Quaternionf result = new Quaternionf();
        if (!available || entity == null || kind != 1 || !controlledClass.isInstance(entity))
            return result;
        try {
            Object axis = (Object) getAxis.invokeExact((Object) entity);
            float angle = (float) getAngle.invokeExact((Object) entity, partialTick);
            if (!(axis instanceof Enum<?> axisEnum)) return result;
            String axisName = axisEnum.name();
            if (createAlreadyRotatesYaw && "Y".equals(axisName)) return result;

            boolean reverse = switch (axisName) {
                case "X" -> ClientConfig.REVERSE_PITCH.get();
                case "Y" -> ClientConfig.REVERSE_YAW.get();
                case "Z" -> ClientConfig.REVERSE_ROLL.get();
                default -> false;
            };
            float radians = (float) Math.toRadians(-angle * (reverse ? -1.0F : 1.0F));
            switch (axisName) {
                case "X" -> result.rotationX(radians);
                case "Y" -> result.rotationY(radians);
                case "Z" -> result.rotationZ(radians);
                default -> { return new Quaternionf(); }
            }
        } catch (Throwable ignored) {
            return new Quaternionf();
        }
        return result;
    }

    boolean hasRecentContact(Entity entity, Player player, int grace) {
        return available && entity != null && entity.isAlive() && abstractClass.isInstance(entity)
            && contactAge(entity, player) >= 0 && contactAge(entity, player) <= grace;
    }

    int contactAgeForClient(Entity entity, Player player) { return contactAge(entity, player); }

    private int contactAge(Entity entity, Player player) {
        try {
            Map<?, ?> map = (Map<?, ?>) getCollisions.invokeExact((Object) entity);
            Object age = map.get(player);
            return age instanceof Number number ? number.intValue() : -1;
        } catch (Throwable ignored) { return -1; }
    }

    int classify(Entity entity, boolean bearings, boolean trains, boolean minecarts) {
        return kind(entity, bearings, trains, minecarts);
    }

    private int kind(Entity entity, boolean bearings, boolean trains, boolean minecarts) {
        if (carriageClass.isInstance(entity)) return trains ? 2 : 0;
        if (orientedClass.isInstance(entity)) return minecarts ? 3 : 0;
        if (!bearings || !controlledClass.isInstance(entity)) return 0;
        try {
            Object contraption = (Object) getContraption.invokeExact((Object) entity);
            return bearingClass.isInstance(contraption) || clockworkClass.isInstance(contraption) ? 1 : 0;
        } catch (Throwable ignored) { return 0; }
    }

    float getPlatformYaw(Entity entity, int kind, float partialTick) {
        if (!available || entity == null) return 0;
        try {
            if (kind == 2 || kind == 3)
                return (float) getViewYaw.invokeExact((Object) entity, partialTick);
            if (kind == 1) {
                Object axis = (Object) getAxis.invokeExact((Object) entity);
                if (axis instanceof Enum<?> value && "Y".equals(value.name()))
                    return (float) getAngle.invokeExact((Object) entity, partialTick);
            }
        } catch (Throwable ignored) {}
        return 0;
    }
}
