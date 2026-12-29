package dev.jixue.entity;

import dev.jixue.combat.AttackCycle;
import dev.jixue.combat.CombatMechanics;
import dev.jixue.flight.Flight;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Shared contact cooldown for direct strikes and the moving body. */
final class DragonContacts {
    private final WhiteDragon dragon;
    private final AttackCycle attack;
    private final CombatMechanics.ExchangeTracker exchanges;
    private final Object2IntOpenHashMap<UUID> lastContact = new Object2IntOpenHashMap<>();
    private final List<LivingEntity> contacts = new ArrayList<>();

    DragonContacts(WhiteDragon dragon, AttackCycle attack, CombatMechanics.ExchangeTracker exchanges) {
        this.dragon = dragon;
        this.attack = attack;
        this.exchanges = exchanges;
        lastContact.defaultReturnValue(-8);
    }

    void record(LivingEntity target) {
        lastContact.put(target.getUUID(), dragon.tickCount);
    }

    void resolve(ServerLevel s, Flight serverFlight, DragonPart[] parts) {
        if (serverFlight == null || !serverFlight.hasPose())
            return;
        if ((dragon.tickCount & 31) == 0)
            lastContact.values().removeIf((int t) -> dragon.tickCount - t >= 8);
        // Contacts use the current spine bounds and must include new arrivals between AI scans.
        s.getEntities(WhiteDragon.LIVING, serverFlight.worldBounds(), dragon::isHostileLiving, contacts);
        for (LivingEntity e : contacts) {
            // One contact, one impulse. Do not carry a player through sixteen consecutive boxes.
            if (dragon.tickCount - lastContact.getInt(e.getUUID()) < 8 || exchanges.spineRide(e.getUUID()) != null)
                continue;
            AABB eb = e.getBoundingBox();
            double x0 = eb.minX - .12, y0 = eb.minY - .12, z0 = eb.minZ - .12;
            double x1 = eb.maxX + .12, y1 = eb.maxY + .12, z1 = eb.maxZ + .12;
            DragonPart best = null;
            double bestD2 = Double.POSITIVE_INFINITY;
            Vec3 ec = eb.getCenter();
            for (DragonPart part : parts) {
                if (part == null || part.isRemoved())
                    continue;
                if (!part.getBoundingBox().intersects(x0, y0, z0, x1, y1, z1))
                    continue;
                double d2 = part.center().distanceToSqr(ec);
                if (d2 < bestD2) {
                    bestD2 = d2;
                    best = part;
                }
            }
            if (best == null)
                continue;
            Vec3 pc = best.center();
            Vec3 pVel = best.moveDelta();
            double dx = ec.x - pc.x, dz = ec.z - pc.z;
            double hLen = Math.hypot(dx, dz);
            double nx, nz;
            if (hLen > 1e-4) {
                nx = dx / hLen;
                nz = dz / hLen;
            } else {
                double pLen = pVel.horizontalDistance();
                if (pLen > 1e-4) {
                    nx = -pVel.z / pLen;
                    nz = pVel.x / pLen;
                } else {
                    nx = 1.0;
                    nz = 0.0;
                }
            }
            record(e);
            double strength = attack.resting() ? .08 : best.isWeakpoint() ? .30 : .21;
            Vec3 impulse = new Vec3(nx * strength + pVel.x * .14, 0, nz * strength + pVel.z * .14);
            double cap = attack.resting() ? .1 : .42;
            if (impulse.lengthSqr() > cap * cap)
                impulse = impulse.normalize().scale(cap);
            double py = ec.y >= pc.y - .3 && e.onGround() && !attack.resting() ? .1 : 0;
            e.push(impulse.x, py, impulse.z);
            if (e instanceof ServerPlayer sp)
                sp.syncVelocity = true;
        }
        contacts.clear();
    }
}
