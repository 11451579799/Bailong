package dev.jixue;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.*;

/** Compatibility for worlds written before the maiden moved into her own mod. */
final class Regent extends Mob {
    private static final Identifier SETSU = Identifier.fromNamespaceAndPath("setsu", "maiden");
    private boolean classic;
    private long nextBlessing;

    // Resolve after mod initialization, never while the registries are still being populated.
    static Mob createMaiden(ServerLevel level, EntitySpawnReason reason) {
        var type = BuiltInRegistries.ENTITY_TYPE.getOptional(SETSU).orElse(null);
        return type != null && type.create(level, reason) instanceof Mob maiden ? maiden : null;
    }

    static boolean isMaiden(Entity entity) {
        return entity instanceof Regent || SETSU.equals(EntityType.getKey(entity.getType()));
    }

    static Mob loadLegacy(EntityType<Mob> legacy, Level level) {
        if (level instanceof ServerLevel server) {
            // Vanilla will load the original UUID, name, position and passengers onto this
            // instance. No replacement spawn, discard or drops during chunk loading.
            Mob maiden = createMaiden(server, EntitySpawnReason.LOAD);
            if (maiden != null)
                return maiden;
        }
        return new Regent(legacy, level);
    }

    private Regent(EntityType<Mob> type, Level level) {
        super(type, level);
        setNoAi(true);
        setPersistenceRequired();
        setPermanentlyInvulnerable(true);
        noPhysics = true;
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput v) {
        super.addAdditionalSaveData(v);
        v.putBoolean("Classic", classic);
        v.putLong("NextBlessing", nextBlessing);
    }

    @Override
    protected void readAdditionalSaveData(ValueInput v) {
        super.readAdditionalSaveData(v);
        classic = v.getBooleanOr("Classic", false);
        nextBlessing = v.getLongOr("NextBlessing", 0);
    }

    @Override
    public void tick() {
        // Keep the dormant save entry stationary until a world load with Setsu installed.
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }
}
