package dev.jixue.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.jixue.Jixue;
import dev.jixue.content.BossSounds;
import dev.jixue.entity.WhiteDragon;
import dev.jixue.flight.Descent;
import dev.jixue.flight.Flight;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.phys.Vec3;
import static dev.jixue.flight.Descent.ramp;
import static java.lang.Math.*;

/** Local atmosphere, synchronized by the altar and then the tracked dragon. */
public final class RainCourt {
    private static final int LIGHT = LightCoordsUtil.FULL_BRIGHT;
    private static final net.minecraft.resources.Identifier MIST = Jixue.id("textures/entity/ink.png");
    private static BlockPos center;
    private static long start;
    private static int age = -1;
    private static float gain = 1;
    private static SimpleSoundInstance wind;

    static void offer(BlockPos pos, long since) {
        if (!pos.equals(center) || abs(since-start) > 4) {
            center = pos;
            start = since;
        }
    }

    private static boolean active() { return center != null; }

    static double ink() {
        return active() ? Descent.ink(age + Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false)) : 0;
    }

    static double battleClouds() {
        if (!active()) return 1;
        double t = age + Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
        return ramp(t, Descent.END, Descent.SKY_END);
    }
    static boolean hushed() { return active() && age < Descent.ROAR; }
    public static float ambientGain() { return gain; }

    private static void volume(Minecraft mc, float value) {
        if (gain == value)
            return;
        gain = value;
        var audio = mc.getSoundManager();
        audio.refreshCategoryVolume(SoundSource.AMBIENT);
        audio.refreshCategoryVolume(SoundSource.WEATHER);
    }

    static void reset() {
        var mc = Minecraft.getInstance();
        if (wind != null)
            mc.getSoundManager().stop(wind);
        wind = null;
        center = null;
        age = -1;
        volume(mc, 1);
    }

    static void tick(Minecraft mc, List<WhiteDragon> dragons) {
        long now = mc.level.getGameTime();
        boolean found = false;
        for (var d : dragons)
            if (d.arrivalAge() >= 0 && d.distanceToSqr(mc.player) < 80*80 && d.isAlive()) {
                found = true;
                center = d.stormCenter();
                start = now - d.arrivalAge();
                break;
            }
        if (center == null)
            return;
        int before = age;
        // The server releases the dragon at END. Let the sky finish on the
        // client clock, independent of entity updates and world time resync.
        boolean releasing = !found && before >= Descent.END - 3;
        age = releasing ? before + 1 : (int)(now-start);
        if (age < 0 || age >= Descent.SKY_END || !center.closerToCenterThan(mc.player.position(), 84)
                || age > Descent.SPAWN + 8 && !found && !releasing) {
            reset();
            return;
        }
        if (age < Descent.SPAWN)
            DragonRig.prepareDragon(mc.player);
        if (age >= Descent.END) {
            volume(mc, 1);
            return;
        }
        volume(mc, (float)(1-.93*ramp(age,0,46)*(1-ramp(age,245,279))));
        var sounds = mc.getSoundManager();
        if (wind == null && age < 15) {
            wind = SimpleSoundInstance.forPreview(BossSounds.PRESSURE, SoundSource.HOSTILE, .85f);
            sounds.play(wind);
        }
        if (before < Descent.STOP && age >= Descent.STOP && age < Descent.STOP + 4) {
            sounds.play(SimpleSoundInstance.forPreview(BossSounds.BRONZE, SoundSource.HOSTILE, .94f));
            CameraImpulse.addDirect(.32, 9, 6, -.64, .22);
        }
    }

    record Frame(Vec3 center, double time) {}

    static Frame extract(float partialTick) {
        return center == null || age < 0 ? null : new Frame(Vec3.atCenterOf(center), age + partialTick);
    }

    static void submit(Frame frame, Vec3 eye, PoseStack poses, SubmitNodeCollector collector) {
        double t = frame.time;
        Vec3 d = frame.center.subtract(eye);
        poses.pushPose();
        poses.translate(d.x, d.y, d.z);
        collector.submitCustomGeometry(poses, RenderTypes.entityTranslucent(MIST),
                (m,out) -> banks(m,out,t));
        if (t < 197)
            EffectBatch.GLOW.submit(collector, poses, (m,out) -> rain(m,out,t,d));
        poses.popPose();
    }

    // Inclined overlapping strata. Depth tests let the same real spine pass
    // above, through, and below the cloud belly.
    private static void drift(PoseStack.Pose m, VertexConsumer out, double x, double y, double z,
            double a, double width, double depth, double tilt, int color, double alpha) {
        float c=(float)cos(a), s=(float)sin(a), ax=(float)width*c, az=(float)width*s;
        float bx=-(float)depth*s, bz=(float)depth*c, h=(float)tilt;
        float u=(float)x, v=(float)y, w=(float)z;
        int tint=VoxelDraw.packArgb(color,alpha);
        VoxelDraw.texFace(m,out,LIGHT, u-ax-bx,v-h,w-az-bz, u+ax-bx,v-h,w+az-bz,
                u+ax+bx,v+h,w+az+bz, u-ax+bx,v+h,w-az+bz,tint,tint,0,-1,0);
    }

    private static void banks(PoseStack.Pose m, VertexConsumer out, double t) {
        double cover = ramp(t,37,94) * Descent.ink(t);
        double open = ramp(t,170,195) + 1.15*ramp(t,Descent.ROAR,Descent.SKY_END);
        if (cover > .002) {
            double arc = flash(t);
            for (int j=0;j<4;j++) {
                int count = 15 + j*4;
                for (int i=0;i<count;i++) {
                    double a = i*2*PI/count + t*(.0075-.0011*j) + j*1.61;
                    double r = 8 + j*6.3 + 2.6*sin(i*13.41+j) + 11*open;
                    double y = 28.5 + (j%2==0 ? 6.5 : -2.4) + 2.9*sin(3*a+j+t*.024) + sin(i*19.7);
                    int col = switch(j) { case 0 -> 0xade5e2; case 1 -> 0x264655;
                        case 2 -> 0x86b9c4; default -> 0x152e3c; };
                    if (arc>.12 && cos(a*3+t*.025)>.52)
                        col = net.minecraft.util.ARGB.srgbLerp((float)(.64*arc),col|0xff000000,0xffefc881);
                    drift(m,out, r*cos(a),y,r*sin(a),a+1.22,10+j*.9, (j==1 ? 4.7 : 7.6)+j*.52,1.2+1.7*sin(4*a),
                            col,cover*(j==1 ? .34+.22*sin(a*3+.04*t) : .89));
                }
            }
        }
        double fog = ramp(t,0,32)*(1-ramp(t,245,260));
        double wave = 9*ramp(t,218,235)+19*ramp(t,245,260);
        for(int i=0;i<42 && fog>.01;i++) {
            double a=i*2.39996+.003*t, r=1+(i%13)*.77+wave;
            double y=.09+.27*sin(.64*i+t*.037)+.15*(i%4);
            drift(m,out,r*cos(a),y,r*sin(a),a+.88,3.7,2.2,.6,0x8fcfca,fog*.23);
        }
    }

    static double flash(double t) {
        return spark(t,119) + spark(t,155) + spark(t,177);
    }

    private static double spark(double t, double at) {
        return max(0,1-abs(t-at)*.24) + .36*max(0,1-abs(t-at-5)*.6);
    }

    private static void rain(PoseStack.Pose m, VertexConsumer out, double t, Vec3 offset) {
        double fade=ramp(t,2,21)*(1-ramp(t,112,151));
        for (int i=1;i<=660 && fade>.001;i++) {
            // Independent radial and angular sequences avoid collapsing all drops onto one spiral.
            double a=2.399963*i, r=sqrt((i*.41421356)%1)*13;
            double go = max(0,t-48-r*.49);
            double fall = max(0,38-t);
            double y = (i*13.5317 + (fall<8 ? .034*fall*fall : .544*(fall-4)))%12
                    + .0037*go*go;
            if (y>27)
                continue;
            float x=(float)(r*cos(a+.000013*go*go)), z=(float)(r*sin(a+.000013*go*go));
            double rx = x+offset.x, rz = z+offset.z;
            double dist = sqrt(rx*rx+rz*rz);
            if (dist < 1) continue;
            float w = (float)((.018+.006*sin(i*34.61))/dist);
            float sx = (float)rz*w, sz = (float)-rx*w;
            float len=(float)(.097+.038*min(8,fall)+.004*go);
            double alpha=fade*(.58+.22*sin(i*63.))*min(1,(27-y)*.3)*min(1, dist-1);
            VoxelDraw.quad(m,out,x-sx,(float)y,z+sz,x+sx,(float)y,z-sz,
                    x+sx*.68f,(float)y+len,z-sz*.68f,x-sx*.68f,(float)y+len,z+sz*.68f,
                    VoxelDraw.packArgb(0x90efef,alpha),VoxelDraw.packArgb(0xdaf6ff,alpha*.32));
        }
        for (int k=0;k<3;k++) {
            double power=spark(t,k==0?119:k==1?155:177);
            if(power<=0) continue;
            float x=-10+k*8,y=25,z=-9;
            for(int j=1;j<=14;j++) {
                float nx=x+.9f,ny=25+(float)sin(j*2.67+k)*.55f,nz=z+(float)sin(j*5.+k)*1.3f;
                VoxelDraw.bar(m,out,x,y,z,nx,ny,nz,.034f,0xe7aa4a,power*.85,power*.72);
                x=nx;y=ny;z=nz;
            }
        }
    }

    static void eyes(FrostArt.Cue q, float t, PoseStack pose, SubmitNodeCollector collector) {
        if(t<238 || t>263) return;
        double gain=ramp(t,238,245)*(1-ramp(t,248,263));
        var head=q.headPose();
        EffectBatch.GLOW.submit(collector, pose,(m,out)->{
            for (int side=-1;side<=1;side+=2) {
                Vec3 p=Flight.pupil(head.headOrigin(),head.headFwd(),head.headUp(),q.bodyScale(),side);
                VoxelDraw.box(m,out,(float)p.x,(float)p.y,(float)p.z,.115f,.083f,.105f,0x79ffed,gain*.86);
            }
        });
    }
}
