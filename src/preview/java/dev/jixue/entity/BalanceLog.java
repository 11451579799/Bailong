package dev.jixue.entity;

import dev.jixue.Jixue;
import dev.jixue.combat.Battle;
import dev.jixue.combat.CombatMechanics;
import dev.jixue.combat.Presentation;
import dev.jixue.content.ModEntities;
import dev.jixue.world.PylonEntity;
import net.minecraft.core.Direction;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Items;

/** Observer only. The input driver never receives server entities, hit events, or this log. */
public final class BalanceLog implements AutoCloseable {
    private final String name;
    private final int limit;
    private final PrintWriter out;
    private WhiteDragon boss;
    private int frames, tick, previousCue, previousServerTick = -1;
    private final long start = System.nanoTime();

    public BalanceLog(String name, int limit) throws IOException {
        this.name = name;
        this.limit = limit;
        out = new PrintWriter(Files.newBufferedWriter(Path.of(name + ".csv")));
        out.println("tick,server,client,action,x,y,z,yaw,pitch,ground,wall,hp,abs,food,slot,use,blocking,"
                + "taken,absorbed,blocked,shots,apples,steak,shieldWear,source,boss,max,phase,move,clock,"
                + "stagger,posture,stance,canMount,riding,horns,ward,duel,cue,dx,dy,dz,received,called,"
                + "answer,rite,neck,head,charged,linked,cut,arrows,headHeight,neckHeight,chestWear,presses,"
                + "passive,step,lesson,opening,awaitingPass,wardBreak,outcome");
    }

    public void checkKit(ServerPlayer p) {
        var inv = p.getInventory();
        if (p.isCreative() || p.isSpectator() || !p.getActiveEffects().isEmpty()
                || p.level().getDifficulty() != Difficulty.NORMAL || p.getHealth() != 20
                || p.getFoodData().getFoodLevel() != 20 || inv.getSelectedSlot() != 0
                || inv.countItem(Items.ARROW) != 192 || inv.countItem(Items.GOLDEN_APPLE) != 8
                || inv.countItem(Items.COOKED_BEEF) != 16 || !inv.getItem(3).is(Items.SHIELD)
                || !inv.getItem(1).is(Items.BOW) || !inv.getItem(2).is(Items.DIAMOND_SWORD)
                || inv.getItem(1).getTagEnchantments().isEmpty() || inv.getItem(2).getTagEnchantments().isEmpty())
            throw new IllegalStateException("Invalid survival kit or game settings " + p.position() + " " + p.getMainHandItem());
        for (var slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET})
            if (p.getItemBySlot(slot).getTagEnchantments().isEmpty())
                throw new IllegalStateException("Missing protection " + slot);
    }

    public boolean sample(MinecraftServer server, String action, int inputs, int presses) {
        var p = server.getPlayerList().getPlayers().getFirst();
        int frame = server.getTickCount();
        if (previousServerTick >= 0 && frame != previousServerTick + 1)
            throw new IllegalStateException("Client/server desync " + previousServerTick + " -> " + frame);
        previousServerTick = frame;
        ++frames;
        if (boss == null)
            boss = Jixue.find(p.level(), p.position());
        var d = boss;
        if (tick == 0 && frames > 1400)
            throw new IllegalStateException("Encounter did not start");
        if (d == null)
            return false;
        ++tick;
        var inv = p.getInventory();
        var stats = p.getStats();
        var source = p.getLastDamageSource();
        var move = Battle.Move.fromCast(d.casting());
        int cue = previousCue != d.cuePacked() ? Presentation.cueKind(d.cuePacked()) : 0;
        previousCue = d.cuePacked();
        String outcome = !p.isAlive() ? "death" : d.isDeadOrDying() ? "kill" : d.isRemoved() ? "removed"
                : tick >= limit ? "timeout" : "";
        out.printf(Locale.ROOT, "%d,%d,%d,%s,%.2f,%.2f,%.2f,%.1f,%.1f,%b,%b,%.3f,%.3f,%d,%d,%d,%b,",
                tick, frame, inputs, action, p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot(), p.onGround(),
                p.horizontalCollision, p.getHealth(), p.getAbsorptionAmount(), p.getFoodData().getFoodLevel(),
                inv.getSelectedSlot(), p.getTicksUsingItem(), p.isBlocking());
        out.printf(Locale.ROOT, "%.1f,%.1f,%.1f,%d,%d,%d,%d,%s,",
                stats.getValue(Stats.CUSTOM.get(Stats.DAMAGE_TAKEN)) * .1,
                stats.getValue(Stats.CUSTOM.get(Stats.DAMAGE_ABSORBED)) * .1,
                stats.getValue(Stats.CUSTOM.get(Stats.DAMAGE_BLOCKED_BY_SHIELD)) * .1,
                stats.getValue(Stats.ITEM_USED.get(Items.BOW)), stats.getValue(Stats.ITEM_USED.get(Items.GOLDEN_APPLE)),
                stats.getValue(Stats.ITEM_USED.get(Items.COOKED_BEEF)), inv.getItem(3).getDamageValue(),
                source == null ? "-" : source.getMsgId());
        var received = d.getLastDamageSource();
        // Distances beyond ten blocks are censored. These are proximity
        // diagnostics only; the client's pick ray still decides interaction.
        double neck = 100, head = 100, headHeight = 100, neckHeight = 100;
        for (var part : p.level().getEntities(ModEntities.PART, p.getBoundingBox().inflate(32), a -> a.isPartOf(d))) {
            double dist = part.getBoundingBox().distanceToSqr(p.getEyePosition());
            double height = part.getBoundingBox().minY - p.getEyeY();
            if (CombatMechanics.rideSlot(part.slot())) {
                neck = Math.min(neck, dist);
                neckHeight = Math.min(neckHeight, height);
            }
            if (part.slot() < 2) {
                head = Math.min(head, dist);
                headHeight = Math.min(headHeight, height);
            }
        }
        int charged = 0, linked = 0;
        for (var dir : Direction.Plane.HORIZONTAL)
            if (p.level().getBlockEntity(d.stormCenter().relative(dir, 11).above()) instanceof PylonEntity pin) {
                if (pin.isCharged()) charged++;
                if (pin.isLinked()) linked++;
            }
        out.printf(Locale.ROOT, "%.3f,%.1f,%d,%s,%d,%d,%d,%d,%b,%b,%d,%b,%b,%d,%.2f,%.2f,%.2f,%s,%b,%b,%b,"
                        + "%.2f,%.2f,%d,%d,%d,%d,%.2f,%.2f,%d,%d,%b,%s,%b,%s,%b,%s,%s%n",
                d.getHealth(), d.getMaxHealth(), d.visualPhase(), move == null ? "-" : move, d.clock(),
                d.staggerTicks(), d.posture(), d.stanceMeter(), d.canMount(p), d.carryingRider(), d.severedHorns(),
                d.warded(), d.lastStand(), cue, d.getX(), d.getY(), d.getZ(),
                received == null ? "-" : received.getMsgId(), d.hasCall(), d.answeringPylon(), d.inRite(),
                Math.sqrt(neck), Math.sqrt(head), charged, linked, d.cutChannels(), inv.countItem(Items.ARROW),
                headHeight, neckHeight, p.getItemBySlot(EquipmentSlot.CHEST).getDamageValue(), presses,
                d.chain.director.passiveOrbit(), d.chain.step(), d.chain.taughtLure(), d.chain.opening(),
                d.awaitingDuelPass(), d.breachMethod == null ? "-" : d.breachMethod, outcome);
        if (tick == 1 || tick % 100 == 0)
            out.flush();
        if (outcome.isEmpty())
            return false;
        System.out.printf(Locale.ROOT, "JIXUE_BALANCE_END %s %s tick=%d hp=%.1f boss=%.1f wall=%.1fs%n",
                name, outcome, tick, p.getHealth(), d.getHealth(), (System.nanoTime() - start) / 1e9);
        return true;
    }

    @Override
    public void close() {
        out.close();
        if (out.checkError())
            throw new IllegalStateException("Failed writing " + name);
    }
}
