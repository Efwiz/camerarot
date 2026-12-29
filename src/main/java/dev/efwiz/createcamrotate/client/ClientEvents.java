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
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

/** Discovers contact on ticks and applies interpolated yaw deltas before rendering. */
public final class ClientEvents {
    private static final Logger LOGGER=LogUtils.getLogger();
    private static final CreateRotationBridge BRIDGE=new CreateRotationBridge();
    private static final KeyMapping TOGGLE_KEY=new KeyMapping("key.createcamrotate.toggle",InputConstants.Type.KEYSYM,InputConstants.UNKNOWN.getValue(),"key.categories.misc");
    private static boolean sessionEnabled=true,bridgeChecked,bridgeAvailable;
    private static LocalPlayer observedPlayer;
    private static ClientLevel observedLevel;
    private static Entity trackedContraption;
    private static boolean requireFreshContact,lastPlatformYawValid;
    private static int trackedKind;
    private static float lastPlatformYaw;
    private static long lastContactGameTime=Long.MIN_VALUE,lastDebugGameTime=Long.MIN_VALUE;
    private static Vec3 previousPlayerPosition;
    private ClientEvents(){}
    public static void register(IEventBus modBus){
        modBus.addListener(ClientEvents::registerKeyMappings);
        NeoForge.EVENT_BUS.addListener(ClientEvents::onClientTick);
        NeoForge.EVENT_BUS.addListener(ClientEvents::onRenderFrame);
    }
    private static void registerKeyMappings(RegisterKeyMappingsEvent e){e.register(TOGGLE_KEY);}
    private static void onClientTick(ClientTickEvent.Post event){
        Minecraft mc=Minecraft.getInstance();LocalPlayer p=mc.player;ClientLevel level=mc.level;
        while(TOGGLE_KEY.consumeClick()){
            sessionEnabled=!sessionEnabled;resetTracking();
            if(p!=null)p.displayClientMessage(Component.translatable(sessionEnabled?"message.createcamrotate.enabled":"message.createcamrotate.disabled"),true);
        }
        if(p==null||level==null||!p.isAlive()||p.isPassenger()||p.isSpectator()||!ClientConfig.ENABLED.get()||!sessionEnabled){resetTracking();return;}
        if(!bridgeChecked){bridgeChecked=true;bridgeAvailable=BRIDGE.initialize(LOGGER);if(!bridgeAvailable)return;}
        if(!bridgeAvailable){resetTracking();return;}
        if(observedPlayer!=p||observedLevel!=level){
            resetTracking();observedPlayer=p;observedLevel=level;previousPlayerPosition=p.position();return;
        }
        if(trackedContraption!=null&&!trackedContraption.isAlive())resetTargetOnly();
        Vec3 position=p.position();
        if(previousPlayerPosition!=null&&previousPlayerPosition.distanceToSqr(position)>16.0){
            resetTargetOnly();requireFreshContact=true;
        }
        if(mc.options.keyJump.isDown()&&p.getDeltaMovement().y>0.18){
            resetTargetOnly();requireFreshContact=true;previousPlayerPosition=position;return;
        }
        if(!p.onGround()){
            if(trackedContraption!=null){
                long elapsed=level.getGameTime()-lastContactGameTime;
                if(lastContactGameTime==Long.MIN_VALUE||elapsed>ClientConfig.GRACE_TICKS.get())resetTargetOnly();
            }
            previousPlayerPosition=position;return;
        }
        int grace=requireFreshContact?0:ClientConfig.GRACE_TICKS.get();
        Entity candidate=BRIDGE.findContact(level,p,trackedContraption,grace,ClientConfig.ROTATE_ON_BEARINGS.get(),ClientConfig.ROTATE_ON_TRAINS.get(),ClientConfig.ROTATE_ON_MINECARTS.get());
        if(candidate!=null){
            int age=Math.max(0,BRIDGE.contactAgeForClient(candidate,p));
            if(requireFreshContact&&age==0)requireFreshContact=false;
            if(candidate!=trackedContraption){
                trackedContraption=candidate;
                trackedKind=BRIDGE.classify(candidate,ClientConfig.ROTATE_ON_BEARINGS.get(),ClientConfig.ROTATE_ON_TRAINS.get(),ClientConfig.ROTATE_ON_MINECARTS.get());
                lastPlatformYawValid=false;
                if(ClientConfig.DEBUG_LOGGING.get())LOGGER.info("Create Cam Rotate: contact with {} (entity id {}).",candidate.getType(),candidate.getId());
            }
            lastContactGameTime=level.getGameTime()-age;
        }else if(trackedContraption!=null){
            long elapsed=level.getGameTime()-lastContactGameTime;
            if(lastContactGameTime==Long.MIN_VALUE||elapsed>ClientConfig.GRACE_TICKS.get())resetTargetOnly();
        }
        previousPlayerPosition=position;
    }
    private static void onRenderFrame(RenderFrameEvent.Pre event){
        if(!ClientConfig.ENABLED.get()||!sessionEnabled||trackedContraption==null)return;
        Minecraft mc=Minecraft.getInstance();LocalPlayer p=mc.player;ClientLevel level=mc.level;
        if(p==null||level==null||p!=observedPlayer||level!=observedLevel||!p.isAlive()||p.isPassenger()||p.isSpectator()){
            resetTargetOnly();return;
        }
        if(!trackedContraption.isAlive()){resetTargetOnly();return;}
        if((trackedKind==1&&!ClientConfig.ROTATE_ON_BEARINGS.get())||(trackedKind==2&&!ClientConfig.ROTATE_ON_TRAINS.get())||(trackedKind==3&&!ClientConfig.ROTATE_ON_MINECARTS.get())){resetTargetOnly();return;}
        if(!p.onGround()||!BRIDGE.hasRecentContact(trackedContraption,p,ClientConfig.GRACE_TICKS.get())){
            long elapsed=level.getGameTime()-lastContactGameTime;
            if(lastContactGameTime==Long.MIN_VALUE||elapsed>ClientConfig.GRACE_TICKS.get()){resetTargetOnly();return;}
        }
        float partial=event.getPartialTick().getGameTimeDeltaPartialTick(false);
        float platformYaw=BRIDGE.getPlatformYaw(trackedContraption,trackedKind,partial);
        if(!Float.isFinite(platformYaw)){resetTargetOnly();return;}
        if(!lastPlatformYawValid){lastPlatformYaw=platformYaw;lastPlatformYawValid=true;return;}
        float delta=-Mth.wrapDegrees(platformYaw-lastPlatformYaw);lastPlatformYaw=platformYaw;
        delta*=ClientConfig.ROTATION_MULTIPLIER.get().floatValue();
        float max=ClientConfig.MAX_DELTA_YAW_PER_FRAME.get().floatValue();
        delta=Mth.clamp(delta,-max,max);
        if(Math.abs(delta)<0.0001F)return;
        p.setYRot(p.getYRot()+delta);p.yRotO+=delta;p.yHeadRot+=delta;p.yHeadRotO+=delta;
        if(ClientConfig.DEBUG_LOGGING.get()){
            long time=level.getGameTime();
            if(lastDebugGameTime==Long.MIN_VALUE||time-lastDebugGameTime>=40){
                LOGGER.debug("Create Cam Rotate: deltaYaw={} deg, platformYaw={} deg.",delta,platformYaw);
                lastDebugGameTime=time;
            }
        }
    }
    private static void resetTargetOnly(){
        trackedContraption=null;trackedKind=0;lastPlatformYawValid=false;lastContactGameTime=Long.MIN_VALUE;
    }
    private static void resetTracking(){
        resetTargetOnly();observedPlayer=null;observedLevel=null;previousPlayerPosition=null;requireFreshContact=false;lastDebugGameTime=Long.MIN_VALUE;
    }
}
