package dev.jixue;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** Keep package-level combat telemetry out of the shipping mod. */
public final class DuelTrace {
    private DuelTrace() {}

    public static void checkSummons(ServerPlayer player) {
        var level = player.level();
        if (!net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.canSend(player, FrostPattern.TYPE))
            throw new IllegalStateException("Frost pattern receiver unavailable");
        if (net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getOptional(Jixue.id("maiden")).isPresent())
            throw new IllegalStateException("Legacy maiden registered");

        var hand = net.minecraft.world.InteractionHand.MAIN_HAND;
        var original = player.getItemInHand(hand);
        boolean installed = net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("setsu");
        try {
            player.setItemInHand(hand, new net.minecraft.world.item.ItemStack(ModItems.HEART));
            var result = ModItems.HEART.use(level, player, hand);
            var summoned = level.getEntities(player, player.getBoundingBox().inflate(6), Setsu::isMaiden);
            if (installed) {
                if (result != net.minecraft.world.InteractionResult.SUCCESS || !player.getMainHandItem().isEmpty()
                        || summoned.size() != 1)
                    throw new IllegalStateException("Setsu summon failed");
                summoned.getFirst().discard();
            } else if (result != net.minecraft.world.InteractionResult.FAIL || !summoned.isEmpty()
                    || !player.getMainHandItem().is(ModItems.HEART) || player.getMainHandItem().getCount() != 1)
                throw new IllegalStateException("Heart consumed without Setsu");
        } finally {
            player.setItemInHand(hand, original);
        }
        System.out.println("SUMMON_PASS setsu=" + installed + " patterns=true");
    }

    public static void checkRuins(net.minecraft.server.level.ServerLevel level, net.minecraft.core.BlockPos altar,
            String phase) {
        boolean active = !phase.equals("dormant");
        var east = altar.offset(21, 1, 0);
        var state = level.getBlockState(east);
        if (active ? !state.is(ModBlocks.SEAL_MASONRY) || state.getValue(ModBlocks.CARVING) != 8
                || state.getCollisionShape(level, east).isEmpty() : !state.isAir())
            throw new IllegalStateException("Unexpected eastern seal at " + east + ": " + state);
        if (!level.getBlockState(altar.offset(-21, 1, 0)).is(net.minecraft.world.level.block.Blocks.STONE_BRICKS))
            throw new IllegalStateException("Existing stone bricks were overwritten");
        if (phase.equals("wire")) {
            var player = level.players().getFirst();
            var hit = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(east),
                    net.minecraft.core.Direction.WEST, east, false);
            var a = (ModBlocks.PylonEntity) level.getBlockEntity(altar.offset(11, 1, 0));
            var b = (ModBlocks.PylonEntity) level.getBlockEntity(altar.offset(-11, 1, 0));
            a.discharge(level);
            b.discharge(level);
            state.useWithoutItem(level, player, hit);
            if (level.getBlockState(east) != state)
                throw new IllegalStateException("Idle dragon spent an interrupt seal");
            player.setShiftKeyDown(true);
            try {
                state.useWithoutItem(level, player, hit);
                var spent = level.getBlockState(east);
                if (spent.getValue(ModBlocks.CARVING) != RuinLayout.MASK || !a.isCharged() || !b.isCharged())
                    throw new IllegalStateException("Seal did not energize both pylons");
                a.discharge(level);
                spent.useWithoutItem(level, player, hit);
                if (a.isCharged())
                    throw new IllegalStateException("Seal was reusable");
            } finally {
                player.setShiftKeyDown(false);
            }
            level.setBlock(altar.offset(21, 0, 0), net.minecraft.world.level.block.Blocks.BRICKS.defaultBlockState(), 3);
        }
        if (!active && !level.getBlockState(altar.offset(21, 0, 0)).is(net.minecraft.world.level.block.Blocks.BRICKS))
            throw new IllegalStateException("Player replacement lost during cleanup");
        long count = java.util.Arrays.stream(RuinLayout.cells())
                .filter(c -> level.getBlockState(altar.offset(c.offset())).is(ModBlocks.SEAL_MASONRY)).count();
        if (active ? count * 10 < RuinLayout.cells().length * 8 : count != 0)
            throw new IllegalStateException("Unexpected masonry count " + count);
        System.out.println("RUINS_PASS " + phase + " protected=true blocks=" + count);
    }

    private static WhiteDragon dragon(ServerPlayer player, BlockPos altar) {
        var boss = Jixue.find(player.level(), Vec3.atCenterOf(altar));
        if (boss == null)
            throw new IllegalStateException("No living dragon in the sanctum");
        return boss;
    }

    public static void checkForm(ServerPlayer player, BlockPos altar) {
        var boss = dragon(player, altar);
        if (boss.isAscended() != ((ModBlocks.AltarEntity) player.level().getBlockEntity(altar)).isAscendedRitual())
            throw new IllegalStateException("Altar and dragon forms disagree");
        float size = boss.isAscended() ? 1.55f : 1.25f;
        if (Math.abs(boss.getBbWidth() - 1.95f * Flight.SIZE * size) > .001
                || Math.abs(boss.getBbHeight() - 2.25f * Flight.SIZE * size) > .001)
            throw new IllegalStateException("Dragon dimensions mismatch");
        var parts = player.level().getEntities(ModEntities.PART, boss.getBoundingBox().inflate(100),
                part -> part.isPartOf(boss));
        if (parts.size() != Flight.PART_COUNT)
            throw new IllegalStateException("Missing hitboxes " + parts.size());
        for (var part : parts) {
            float expected = size * (part.isWeakpoint() ? Flight.HEAD_FACTOR : 1);
            if (Math.abs(part.getBbWidth() - part.spec().width() * expected) > .001
                    || Math.abs(part.getBbHeight() - part.spec().height() * expected) > .001)
                throw new IllegalStateException("Hitbox mismatch " + part.slot());
        }
        System.out.printf("SCALE_PASS ascended=%b width=%.3f height=%.3f%n", boss.isAscended(),
                boss.getBbWidth(), boss.getBbHeight());
    }

    // Reduce the time to reach the phase thresholds. The real AI owns the transition and destruction.
    public static void strike(ServerPlayer player, BlockPos altar, float fraction) {
        var boss = dragon(player, altar);
        if (!damage(player, boss, boss.getHealth() * fraction))
            throw new IllegalStateException("Preview strike was rejected");
    }

    // Raw health pressure is calibrated to body armor so a complete encounter still fits the capture.
    public static boolean damage(ServerPlayer player, WhiteDragon boss, float budget) {
        float armor = CombatMechanics.armorMultiplier(Battle.phase(boss.getHealth() / boss.getMaxHealth()), false, false);
        return boss.hurtServer(player.level(), player.damageSources().playerAttack(player), budget / (.6F * armor));
    }

    public static void checkBreach(ServerPlayer player, BlockPos altar, boolean broken) {
        var level = player.level();
        var boss = dragon(player, altar);
        if (!boss.isAscended() || player.isCreative() || player.isSpectator() || !player.isAlive())
            throw new IllegalStateException("Expected a survival encounter with the ascended form");
        boolean chain = level.getBlockState(altar.offset(-12, 19, -37)).is(ModBlocks.SEAL_MASONRY);
        boolean east = level.getBlockState(altar.offset(45, 53, 0)).is(ModBlocks.SEAL_MASONRY);
        boolean north = level.getBlockState(altar.offset(0, 59, -45)).is(ModBlocks.SEAL_MASONRY);
        boolean seal = level.getBlockState(altar.offset(21, 1, 0)).is(ModBlocks.SEAL_MASONRY);
        if (chain == broken || east == broken || !north || !seal)
            throw new IllegalStateException("Breach mismatch broken=" + broken + " chain=" + chain + " east=" + east
                    + " north=" + north + " seal=" + seal + " hp=" + boss.getHealth());
        System.out.println("SCALE_PASS breach=" + broken + " north=true seal=true");
    }

    public static void breakStance(ServerPlayer player, BlockPos altar) {
        dragon(player, altar).onWispBacklash(player.level(), player, 1, 2000);
    }

    // Come in from the cheek, standing on actual terrain. Go through the normal melee and armor paths.
    public static int strikeEye(ServerPlayer player, BlockPos altar) {
        var level = player.level();
        var boss = dragon(player, altar);
        if (boss.staggerTicks() == 0 || player.isCreative() || player.isSpectator())
            throw new IllegalStateException("Expected a staggered dragon and survival player");
        var skull = level.getEntities(ModEntities.PART, boss.getBoundingBox().inflate(18),
                p -> p.isPartOf(boss) && p.slot() == 1).getFirst();
        // A cheek can be over a bridge parapet. Sweep the reachable arc from both
        // sides and require real support, headroom and an unobstructed attack ray.
        for (int attempt = 0; attempt < 32; attempt++) {
            int side = attempt % 2 == 0 ? 1 : -1;
            Vec3 eye = boss.pupilPosition(side);
            Vec3 out = eye.subtract(boss.pupilPosition(-side)).multiply(1, 0, 1).normalize();
            double offset = switch (attempt / 2 % 4) {
                case 0 -> .65;
                case 1 -> -.25;
                case 2 -> 1.3;
                default -> 0;
            };
            double reach = switch (attempt / 8) {
                case 0 -> 1.9;
                case 1 -> 1.4;
                case 2 -> 1.05;
                default -> 2.35;
            };
            Vec3 spot = eye.add(out.scale(reach)).add(-out.z * side * offset, 0, out.x * side * offset);
            for (int y = (int) Math.floor(eye.y + 1); y >= eye.y - 4.6; y--) {
                BlockPos feet = BlockPos.containing(spot.x, y, spot.z);
                if (!level.isEmptyBlock(feet) || !level.isEmptyBlock(feet.above())
                        || level.getBlockState(feet.below()).getCollisionShape(level, feet.below()).isEmpty())
                    continue;
                Vec3 from = new Vec3(spot.x, y + player.getEyeHeight(), spot.z);
                if (from.distanceTo(eye) > player.entityInteractionRange()
                        || skull.getBoundingBox().clip(from, eye).isEmpty()
                        || !level.noCollision(player, player.getBoundingBox().move(
                                spot.x - player.getX(), y - player.getY(), spot.z - player.getZ()))
                        || level.clip(new net.minecraft.world.level.ClipContext(from, eye,
                                net.minecraft.world.level.ClipContext.Block.COLLIDER,
                                net.minecraft.world.level.ClipContext.Fluid.NONE, player)).getType()
                                != net.minecraft.world.phys.HitResult.Type.MISS)
                    continue;
                player.teleportTo(spot.x, y, spot.z);
                player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, eye);
                float hp = boss.getHealth();
                player.attack(skull);
                float dealt = hp - boss.getHealth();
                if (dealt < 2.5f)
                    throw new IllegalStateException("Empty-hand eye strike only dealt " + dealt);
                System.out.printf("SCALE_PASS eye distance=%.2f height=%.2f damage=%.2f stagger=%d side=%d%n",
                        from.distanceTo(eye), eye.y - y, dealt, boss.staggerTicks(), side);
                return side;
            }
        }
        throw new IllegalStateException("No melee approach to either eye at " + boss.position());
    }

    public static void checkHorns(ServerPlayer player, BlockPos altar, int expected) {
        var boss = dragon(player, altar);
        if (boss.severedHorns() != expected)
            throw new IllegalStateException("Expected mask=" + expected + ", got " + boss.severedHorns());
        System.out.println("SCALE_PASS horns mask=" + expected);
    }

    // Only the capture camera tracks the weak point. Blend across the brow when face-on.
    public static Vec3 focus(WhiteDragon d, Vec3 camera) {
        Vec3 origin = d.position();
        int remaining = d.staggerTicks();
        if (remaining <= 0 || d.flight == null || !d.flight.hasPose())
            return origin;
        Vec3 left = d.flight.worldEye(origin, -1), right = d.flight.worldEye(origin, 1);
        double side = Math.clamp(.5 + (camera.distanceTo(left) - camera.distanceTo(right)) * .5, 0, 1);
        double blend = Math.clamp(Math.min(Presentation.STAGGER_DURATION - remaining, remaining) / 9., 0, 1);
        return origin.lerp(left.lerp(right, side), blend);
    }

    public static boolean plunging(WhiteDragon d) {
        return Battle.Move.fromCast(d.casting()) == Battle.Move.ECLIPSE && d.clock() >= 0;
    }

    public static boolean aftershock(WhiteDragon d) {
        return Battle.Move.fromCast(d.casting()) == Battle.Move.ECLIPSE && d.clock() >= Battle.AFTERSHOCK;
    }

    public static int lowerWalls(WhiteDragon d, BlockPos altar) {
        int count = 0;
        for (BlockPos p : RuinLayout.lowerWalls())
            if (d.level().getBlockState(altar.offset(p)).is(ModBlocks.SEAL_MASONRY))
                count++;
        for (var direction : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            var bridge = altar.relative(direction, 21);
            if (!d.level().getBlockState(bridge.above()).is(ModBlocks.SEAL_MASONRY)
                    || !d.level().getBlockState(bridge.below()).is(ModBlocks.SEAL_MASONRY))
                throw new IllegalStateException("Lost seal or bridge at " + bridge);
        }
        return count;
    }

    public static int banks(WhiteDragon d, net.minecraft.core.BlockPos player) {
        if (Battle.Move.fromCast(d.casting()) != Battle.Move.HAIL || d.clock() != 6)
            return 0;
        int count = 0;
        for (var p : net.minecraft.core.BlockPos.betweenClosed(player.offset(-8, -2, -8), player.offset(8, 2, 8)))
            if (d.level().getBlockState(p).is(ModBlocks.RIME_BANK))
                count++;
        return count;
    }

    public static String move(WhiteDragon dragon) {
        Battle.Move cast = Battle.Move.fromCast(dragon.casting());
        return (cast == null ? "-" : cast.name()) + "," + dragon.clock() + "," + dragon.staggerTicks();
    }
}
