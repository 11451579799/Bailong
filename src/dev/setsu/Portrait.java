package dev.setsu;

import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.api.ClientModInitializer;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.Registry;
import net.minecraft.world.phys.AABB;
import org.joml.Quaternionf;

public final class Portrait implements ClientModInitializer {
    @Override public void onInitializeClient() {
        EntityRendererProvider<Maiden> provider=View::new;
        Registry.register(BuiltInClientRegistries.ENTITY_RENDERER,Setsu.id("maiden"),provider);
    }

    static final class Frame extends EntityRenderState {
        float frame,idle,blend,yaw;
    }
    static final class View extends EntityRenderer<Maiden,Frame> {
        View(EntityRendererProvider.Context context){super(context);}
        @Override public Frame createRenderState(){return new Frame();}
        @Override protected AABB getBoundingBoxForCulling(Maiden m,float tick){
            return m.getBoundingBox().inflate(1.6);
        }
        @Override public void extractRenderState(Maiden m,Frame f,float tick){
            super.extractRenderState(m,f,tick);
            f.yaw=m.getYRot(tick);
            f.idle=((Math.floorMod(m.tickCount,160)+tick)*1.2f)%192;
            long cue=m.cue();
            int clip=(int)(cue&3);
            float age=(m.level().getGameTime()-(cue>>2))+tick;
            if(clip>0 && age>=0 && age<60) {
                // A partial tick just below 60 can round to the next clip in float.
                int end=192+clip*72;
                f.frame=Math.min(Math.nextDown((float)end), end-72+age*1.2f);
                float x=Math.min(1,Math.min(age/8,(60-age)/11));
                f.blend=x*x*(3-2*x);
                // A click can interrupt a glance before it has settled.
                long previous=m.previousCue();
                long elapsed=(cue>>2)-(previous>>2);
                if (age<8 && (previous&3)==1 && elapsed>=8 && elapsed<49)
                    f.idle=192+Math.min(71,(elapsed+age)*1.2f);
            }else{
                f.frame=f.idle;
                f.blend=1;
            }
        }
        @Override public void submit(Frame f,PoseStack pose,SubmitNodeCollector collector,CameraRenderState camera){
            pose.pushPose();
            pose.rotate(new Quaternionf().rotationY((float)Math.toRadians(-f.yaw)));
            MaidenIdle.submit(f,pose,collector);
            pose.popPose();
            super.submit(f,pose,collector,camera);
        }
    }
}
