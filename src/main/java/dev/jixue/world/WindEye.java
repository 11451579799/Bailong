package dev.jixue.world;

import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.Vec3;

public final class WindEye extends Block {
    public static final BooleanProperty GATE = BooleanProperty.create("gate");
    static final double GATE_LIFT = 2.16, GATE_SPEED = 1.08;
    private record Flight(GlobalPos origin, int until) {}
    private static final WeakHashMap<ServerPlayer, Flight> flights = new WeakHashMap<>();

    private static final WeakHashMap<ServerPlayer, Integer> grounded = new WeakHashMap<>();
    private static final WeakHashMap<ServerPlayer, Integer> launches = new WeakHashMap<>();

    public static boolean launched(ServerPlayer p) {
        return p.tickCount - launches.getOrDefault(p, -10) <= 1 && launches.remove(p) != null;
    }

    public static void slam(ServerPlayer p) {
        flights.remove(p);
        grounded.put(p, p.tickCount + 60);
        p.stopFallFlying();
        p.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 60, 2));
        p.setDeltaMovement(0, -2.3, 0);
        p.resetFallDistance();
        p.syncVelocity = true;
    }

    public static boolean heavy(ServerPlayer p) {
        return p.tickCount < grounded.getOrDefault(p, 0);
    }

    WindEye(Properties props) {
        super(props);
        registerDefaultState(stateDefinition.any().setValue(GATE, false));
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(GATE);
    }

    @Override public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource rng) {
        for (int i = 0; i < 6; i++)
            level.addParticle(ParticleTypes.SNOWFLAKE, pos.getX() + rng.nextDouble(), pos.getY() + 1.1,
                    pos.getZ() + rng.nextDouble(), 0, .35 + rng.nextDouble() * .3, 0);
        level.addParticle(ParticleTypes.GUST, pos.getX() + .5, pos.getY() + 1.35, pos.getZ() + .5, 0, .24, 0);
    }

    @Override public void stepOn(Level level, BlockPos pos, BlockState state, Entity entity) {
        if (!(entity instanceof ServerPlayer p) || p.isShiftKeyDown() || p.isPassenger())
            return;
        if (heavy(p))
            return;
        launches.put(p, p.tickCount);
        boolean gate = state.getValue(GATE);
        if (gate)
            flights.put(p, new Flight(GlobalPos.of(level.dimension(), pos.immutable()), p.tickCount + 60));
        Vec3 aim = Vec3.directionFromRotation(0, p.getYRot());
        p.setDeltaMovement(aim.scale(gate ? 0 : .72).add(0, gate ? GATE_LIFT : 1.62, 0));
        p.syncVelocity = true;
        p.resetFallDistance();
        p.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 115, 0, false, false, true));
        level.playSound(null, pos, SoundEvents.BREEZE_SLIDE, SoundSource.BLOCKS, 1.2F, 1.35F);
    }

    public static void ride(ServerPlayer p) {
        Flight flight = flights.get(p);
        if (flight == null)
            return;
        BlockPos start = flight.origin.pos();
        Vec3 dest = Vec3.atCenterOf(start.offset(-FrostPass.GATE_X, 6, 3 - FrostPass.GATE_Z));
        Vec3 delta = dest.subtract(p.position()).horizontal();
        if (flight.origin.dimension() != p.level().dimension() || p.tickCount >= flight.until
                || p.isShiftKeyDown() || p.isPassenger() || !p.isAlive()
                || delta.lengthSqr() < 100 || !start.closerToCenterThan(p.position(), 64) || p.getY() < start.getY() + 1) {
            flights.remove(p);
            return;
        }
        p.setDeltaMovement(delta.normalize().scale(GATE_SPEED).add(0, p.getDeltaMovement().y, 0));
        p.syncVelocity = true;
    }
}
