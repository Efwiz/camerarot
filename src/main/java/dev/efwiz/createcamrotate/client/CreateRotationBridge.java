package dev.efwiz.createcamrotate.client;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.neoforged.fml.ModList;

/** Optional Create integration. Create symbols are resolved only after ModList confirms availability. */
final class CreateRotationBridge {
    private static final String CREATE_ID = "create";
    private static final String ABSTRACT = "com.simibubi.create.content.contraptions.AbstractContraptionEntity";
    private static final String CONTROLLED = "com.simibubi.create.content.contraptions.ControlledContraptionEntity";
    private static final String ORIENTED = "com.simibubi.create.content.contraptions.OrientedContraptionEntity";
    private static final String CARRIAGE = "com.simibubi.create.content.trains.entity.CarriageContraptionEntity";
    private static final String BEARING = "com.simibubi.create.content.contraptions.bearing.BearingContraption";
    private static final String CLOCKWORK = "com.simibubi.create.content.contraptions.bearing.ClockworkContraption";
    private boolean initialized, available;
    private Class<?> abstractClass, controlledClass, orientedClass, carriageClass, bearingClass, clockworkClass;
    private MethodHandle getContraption, getCollisions, getAngle, getAxis, getViewYaw;

    boolean initialize(Logger logger) {
        if (initialized) return available;
        initialized = true;
        if (!ModList.get().isLoaded(CREATE_ID)) return false;
        try {
            ClassLoader a = getClass().getClassLoader(), b = Thread.currentThread().getContextClassLoader();
            abstractClass = load(ABSTRACT,a,b); controlledClass = load(CONTROLLED,a,b);
            orientedClass = load(ORIENTED,a,b); carriageClass = load(CARRIAGE,a,b);
            bearingClass = load(BEARING,a,b); clockworkClass = load(CLOCKWORK,a,b);
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            getContraption = method(lookup,abstractClass,"getContraption").asType(MethodType.methodType(Object.class,Object.class));
            Field f = abstractClass.getField("collidingEntities");
            getCollisions = lookup.unreflectGetter(f).asType(MethodType.methodType(Map.class,Object.class));
            getAngle = method(lookup,controlledClass,"getAngle",float.class).asType(MethodType.methodType(float.class,Object.class,float.class));
            getAxis = method(lookup,controlledClass,"getRotationAxis").asType(MethodType.methodType(Object.class,Object.class));
            getViewYaw = method(lookup,orientedClass,"getViewYRot",float.class).asType(MethodType.methodType(float.class,Object.class,float.class));
            available = true;
            logger.info("Create Cam Rotate: optional Create bridge initialized.");
        } catch (ReflectiveOperationException | LinkageError e) {
            logger.warn("Create is present but its expected API could not be resolved; rotation disabled.",e);
        }
        return available;
    }
    private static Class<?> load(String n,ClassLoader a,ClassLoader b) throws ClassNotFoundException {
        if(a!=null) try{return Class.forName(n,false,a);}catch(ClassNotFoundException ignored){}
        if(b!=null && b!=a) return Class.forName(n,false,b);
        throw new ClassNotFoundException(n);
    }
    private static MethodHandle method(MethodHandles.Lookup l,Class<?> c,String n,Class<?>... p) throws ReflectiveOperationException {
        Method m=c.getMethod(n,p); return l.unreflect(m);
    }
    Entity findContact(ClientLevel level,Player player,Entity previous,int grace,boolean bearings,boolean trains,boolean minecarts) {
        if(!available)return null;
        List<Entity> nearby=level.getEntitiesOfClass(Entity.class,player.getBoundingBox().inflate(2,2,2),e->true);
        Entity best=null; int bestAge=Integer.MAX_VALUE; double bestDistance=Double.POSITIVE_INFINITY;
        for(Entity e:nearby){
            if(!abstractClass.isInstance(e)||!e.isAlive()||kind(e,bearings,trains,minecarts)==0)continue;
            int age=contactAge(e,player); if(age<0||age>grace)continue;
            double distance=e.distanceToSqr(player);
            if(age<bestAge || (age==bestAge && (distance<bestDistance-1e-6 || (Math.abs(distance-bestDistance)<=1e-6 && e==previous)))){
                best=e;bestAge=age;bestDistance=distance;
            }
        }
        return best;
    }
    boolean hasRecentContact(Entity e,Player p,int grace){return available&&e!=null&&e.isAlive()&&abstractClass.isInstance(e)&&contactAge(e,p)>=0&&contactAge(e,p)<=grace;}
    int contactAgeForClient(Entity e,Player p){return contactAge(e,p);}
    private int contactAge(Entity e,Player p){
        try{Map<?,?> map=(Map<?,?>)getCollisions.invokeExact((Object)e);Object age=map.get(p);return age instanceof Number n?n.intValue():-1;}
        catch(Throwable ignored){return -1;}
    }
    int classify(Entity e,boolean b,boolean t,boolean m){return kind(e,b,t,m);}
    private int kind(Entity e,boolean b,boolean t,boolean m){
        if(carriageClass.isInstance(e))return t?2:0;
        if(orientedClass.isInstance(e))return m?3:0;
        if(!b||!controlledClass.isInstance(e))return 0;
        try{Object c=(Object)getContraption.invokeExact((Object)e);return bearingClass.isInstance(c)||clockworkClass.isInstance(c)?1:0;}
        catch(Throwable ignored){return 0;}
    }
    float getPlatformYaw(Entity e,int kind,float partial){
        if(!available||e==null)return 0;
        try{
            if(kind==2||kind==3)return (float)getViewYaw.invokeExact((Object)e,partial);
            if(kind==1){Object axis=(Object)getAxis.invokeExact((Object)e);if(axis instanceof Enum<?> x && "Y".equals(x.name()))return (float)getAngle.invokeExact((Object)e,partial);}
        }catch(Throwable ignored){}
        return 0;
    }
}
