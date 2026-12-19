package dev.setsu;

import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

public final class Maiden extends Mob {
    // Low two bits select a clip. The timestamp keeps all viewers in phase.
    private static final EntityDataAccessor<Long> CUE = SynchedEntityData.defineId(Maiden.class, EntityDataSerializers.LONG);
    private Player focus;
    private int absent = 60, nextGreeting, nextTouch, whisperLine, wingLine;
    private long previousCue;
    private boolean greeted;
    private static final String[] WHISPER = {"靠这么近……想听我说什么？", "嗯？这次倒是没躲开我的目光。", "风有点凉。再往我这边站一点。"};
    private static final String[] WINGS = {"站稳了，别让风吹跑了。", "看好了，我只为你展开这一回。"};

    public Maiden(EntityType<? extends Maiden> type, Level level) {
        super(type,level);
        setNoAi(true);
        setPersistenceRequired();
        setPermanentlyInvulnerable(true);
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder b) {
        super.defineSynchedData(b);
        b.define(CUE,0L);
    }
    long cue() { return entityData.get(CUE); }
    long previousCue() { return previousCue; }
    private long lastCue;
    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (key==CUE && level().isClientSide()) {
            previousCue=lastCue;
            lastCue=cue();
        }
    }
    private void play(int clip) { entityData.set(CUE,level().getGameTime()*4+clip); }

    @Override public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel server)) return;
        if (tickCount%5==1) {
            Player nearest = null;
            double best = 36;
            for (Player p:server.players()) {
                double d = distanceToSqr(p);
                if (!p.isAlive() || p.isSpectator() || p.isInvisible() || d>=best || !hasLineOfSight(p)) continue;
                best=d;
                nearest=p;
            }
            if (tickCount>=nextTouch || focus==null || focus.isRemoved()) focus=nearest;
        }
        if (focus==null || !focus.isAlive() || focus.isSpectator() || focus.level()!=server || distanceToSqr(focus)>42) {
            focus=null;
            if (++absent>35) greeted=false;
            return;
        }
        absent=0;
        double dx=focus.getX()-getX(), dz=focus.getZ()-getZ();
        double angle=Math.toDegrees(Math.atan2(-dx,dz));
        float delta=(float)Math.IEEEremainder(angle-getYRot(),360);
        if (dx*dx+dz*dz>.18 && Math.abs(delta)>1.5) {
            setYRot(getYRot()+Math.clamp(.13f*delta,-4f,4f));
            setYHeadRot(getYRot());
        }
        if (!greeted && tickCount>=nextGreeting && Math.abs(delta)<45 && distanceToSqr(focus)<20) {
            play(1);
            greeted=true;
            nextGreeting=tickCount+140;
        }
    }

    @Override protected InteractionResult mobInteract(Player p, InteractionHand hand) {
        if (hand!=InteractionHand.MAIN_HAND || !p.getItemInHand(hand).isEmpty()) return InteractionResult.PASS;
        if (level() instanceof ServerLevel && tickCount>=nextTouch) {
            focus=p;
            greeted=true;
            nextTouch=tickCount+60;
            boolean wings=p.isShiftKeyDown();
            play(wings?3:2);
            String line=wings?WINGS[wingLine++%WINGS.length]:WHISPER[whisperLine++%WHISPER.length];
            p.sendOverlayMessage(Component.literal("§d霁雪  §f"+line));
            playSound(wings?SoundEvents.ENDER_DRAGON_FLAP:SoundEvents.AMETHYST_BLOCK_CHIME,
                    wings?.34f:.24f,wings?1.47f:1.12f);
        }
        return InteractionResult.SUCCESS;
    }
    @Override public boolean isPushable() {return false;}
}
