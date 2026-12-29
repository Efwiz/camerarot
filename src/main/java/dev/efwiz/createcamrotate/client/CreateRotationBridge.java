package dev.efwiz.createcamrotate.client;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

import org.joml.Quaternionf;
import org.slf4j.Logger;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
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

    private Class<?> abstractClass;
    private Class<?> controlledClass;
    private Class<?> orientedClass;
    private Class<?> carriageClass;
    private Class<?> bearingClass;
    private Class<?> clockworkClass;

    private MethodHandle getContraption;
    private MethodHandle getCollisions;
    private MethodHandle getAngle;
    private MethodHandle getAxis;
    private MethodHandle getViewYaw;

    private Field createPassengerRotationActive;

    boolean initialize(Logger logger) {
        if (initialized)
            return available;
        initialized = true;

        if (!ModList.get().isLoaded(CREATE_ID))
            return false;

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
            Field collisions = abstractClass.getField("collidingEntities");
            getCollisions = lookup.unreflectGetter(collisions)
                .asType(MethodType.methodType(Map.class, Object.class));
            getAngle = method(lookup, controlledClass, "getAngle", float.class)
                .asType(MethodType.methodType(float.class, Object.class, float.class));
            getAxis = method(lookup, controlledClass, "getRotationAxis")
                .asType(MethodType.methodType(Object.class, Object.class));
            getViewYaw = method(lookup, orientedClass, "getViewYRot", float.class)
                .asType(MethodType.methodType(float.class, Object.class, float.class));

            // This field is optional. If it is unavailable, assume Create's passenger
            // rotation is enabled so that we do not apply its yaw rotation twice.
            try {
                Class<?> passengerRotation = load(PASSENGER_ROTATION, primary, context);
                createPassengerRotationActive = passengerRotation.getDeclaredField("active");
                createPassengerRotationActive.setAccessible(true);
            } catch (ReflectiveOperationException | LinkageError | SecurityException ignored) {
                createPassengerRotationActive = null;
                logger.debug("Create passenger-rotation state could not be inspected; assuming it is enabled.");
            }

            available = true;
            logger.info("Create Cam Rotate: optional Create bridge initialized.");
        } catch (ReflectiveOperationException | LinkageError e) {
            logger.warn("Create is present but its expected API could not be resolved; rotation disabled.", e);
        }
        return available;
    }

    private static Class<?> load(String name, ClassLoader primary, ClassLoader context)
        throws ClassNotFoundException {
        if (primary != null) {
            try {
                return Class.forName(name, false, primary);
            } catch (ClassNotFoundException ignored) {
            }
        }
        if (context != null && context != primary)
            return Class.forName(name, false, context);
        throw new ClassNotFoundException(name);
    }

    private static MethodHandle method(MethodHandles.Lookup lookup, Class<?> type, String name,
                                        Class<?>... parameters) throws ReflectiveOperationException {
        Method method = type.getMethod(name, parameters);
        return lookup.unreflect(method);
    }

    Entity findContact(ClientLevel level, Player player, Entity previous, int grace,
                       boolean bearings, boolean trains, boolean minecarts) {
        if (!available)
            return null;

        List<Entity> nearby = level.getEntitiesOfClass(
            Entity.class, player.getBoundingBox().inflate(2, 2, 2), entity -> true
        );
        Entity best = null;
        int bestAge = Integer.MAX_VALUE;
        double bestDistance = Double.POSITIVE_INFINITY;

        for (Entity entity : nearby) {
            if (!abstractClass.isInstance(entity) || !entity.isAlive()
                || kind(entity, bearings, trains, minecarts) == 0)
                continue;

            int age = contactAge(entity, player);
            if (age < 0 || age > grace)
                continue;

            double distance = entity.distanceToSqr(player);
            if (age < bestAge || (age == bestAge
                && (distance < bestDistance - 1e-6
                || (Math.abs(distance - bestDistance) <= 1e-6 && entity == previous)))) {
                best = entity;
                bestAge = age;
                bestDistance = distance;
            }
        }
        return best;
    }

    Entity findSeatedContraption(Player player, boolean bearings, boolean trains, boolean minecarts) {
        if (!available || player == null || !player.isPassenger())
            return null;

        Entity vehicle = player.getVehicle();
        // Create seats on moving contraptions normally mount the player directly on
        // the AbstractContraptionEntity. Walking the chain also covers nested vehicles.
        for (int depth = 0; vehicle != null && depth < 8; depth++, vehicle = vehicle.getVehicle()) {
            if (!abstractClass.isInstance(vehicle) || !vehicle.isAlive())
                continue;
            if (kind(vehicle, bearings, trains, minecarts) != 0)
                return vehicle;
        }
        return null;
    }

    boolean isCreatePassengerRotationActive() {
        if (createPassengerRotationActive == null)
            return true;
        try {
            return createPassengerRotationActive.getBoolean(null);
        } catch (IllegalAccessException | RuntimeException ignored) {
            return true;
        }
    }

    /**
     * Returns only the extra bearing rotation not already applied by Create's
     * own "Rotate When Seated" feature. The camera uses the inverse angle because
     * Camera.setup builds a world-facing camera quaternion from Minecraft view angles.
     */
    Quaternionf getSeatedCameraRotation(Entity entity, int kind, float partialTick,
                                         boolean createAlreadyRotatesYaw) {
        Quaternionf result = new Quaternionf();
        if (!available || entity == null || kind != 1 || !controlledClass.isInstance(entity))
            return result;

        try {
            Object axis = (Object) getAxis.invokeExact((Object) entity);
            float angle = (float) getAngle.invokeExact((Object) entity, partialTick);
            if (!(axis instanceof Enum<?> axisEnum))
                return result;

            String axisName = axisEnum.name();
            if (createAlreadyRotatesYaw && "Y".equals(axisName))
                return result;

            float radians = (float) Math.toRadians(-angle);
            switch (axisName) {
                case "X" -> result.rotationX(radians);
                case "Y" -> result.rotationY(radians);
                case "Z" -> result.rotationZ(radians);
                default -> {
                    return new Quaternionf();
                }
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

    int contactAgeForClient(Entity entity, Player player) {
        return contactAge(entity, player);
    }

    private int contactAge(Entity entity, Player player) {
        try {
            Map<?, ?> map = (Map<?, ?>) getCollisions.invokeExact((Object) entity);
            Object age = map.get(player);
            return age instanceof Number number ? number.intValue() : -1;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    int classify(Entity entity, boolean bearings, boolean trains, boolean minecarts) {
        return kind(entity, bearings, trains, minecarts);
    }

    private int kind(Entity entity, boolean bearings, boolean trains, boolean minecarts) {
        if (carriageClass.isInstance(entity))
            return trains ? 2 : 0;
        if (orientedClass.isInstance(entity))
            return minecarts ? 3 : 0;
        if (!bearings || !controlledClass.isInstance(entity))
            return 0;

        try {
            Object contraption = (Object) getContraption.invokeExact((Object) entity);
            return bearingClass.isInstance(contraption) || clockworkClass.isInstance(contraption) ? 1 : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    float getPlatformYaw(Entity entity, int kind, float partialTick) {
        if (!available || entity == null)
            return 0;
        try {
            if (kind == 2 || kind == 3)
                return (float) getViewYaw.invokeExact((Object) entity, partialTick);
            if (kind == 1) {
                Object axis = (Object) getAxis.invokeExact((Object) entity);
                if (axis instanceof Enum<?> value && "Y".equals(value.name()))
                    return (float) getAngle.invokeExact((Object) entity, partialTick);
            }
        } catch (Throwable ignored) {
        }
        return 0;
    }
}
