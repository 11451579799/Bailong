package dev.jixue.entity;

import dev.jixue.combat.Presentation;
import dev.jixue.content.ModEntities;
import dev.jixue.content.ModItems;
import dev.jixue.flight.Flight;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.arguments.EntityAnchorArgument.Anchor;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

/** Run after a real climb kill. Only the isolated preview mod contains this fixture. */
public final class SinewTrial {
    private final DragonRemains body;
    private final int id;
    private boolean clicked, held, released;
    private int progress, stages;
    private boolean recoil;
    private static final InteractionHand HAND = InteractionHand.MAIN_HAND;

    private SinewTrial(DragonRemains body) {
        this.body = body;
        id = body.getId();
    }

    private static DragonRemains reload(DragonRemains source) {
        var level = (ServerLevel) source.level();
        var writer = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        source.saveWithoutId(writer);
        var copy = ModEntities.REMAINS.create(level, EntitySpawnReason.LOAD);
        copy.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), writer.buildResult()));
        if (copy.pose() == null || !copy.pose().encode().equals(source.pose().encode()) || copy.holder() >= 0
                || copy.pull() != 0 || copy.released() != source.released() || copy.severed() != source.severed()
                || copy.ascended() != source.ascended() || copy.neckLink() != source.neckLink()
                || copy.fallenAt() != source.fallenAt()
                || copy.knot().distanceToSqr(source.knot()) > .001)
            throw new IllegalStateException("Remains changed during save/load");
        return copy;
    }

    public static SinewTrial start(Minecraft mc) throws Exception {
        var server = mc.getSingleplayerServer();
        var p = server.getPlayerList().getPlayers().getFirst();
        var trial = server.submit(() -> {
            var s = p.level();
            var area = p.getBoundingBox().inflate(96);
            var bodies = s.getEntities(ModEntities.REMAINS, area, e -> true);
            if (bodies.size() != 1 || !s.getEntities(ModEntities.DRAGON, area, e -> true).isEmpty()
                    || !s.getEntities(ModEntities.PART, area, e -> true).isEmpty())
                throw new IllegalStateException("Expected one inert body, found " + bodies.size());
            var r = bodies.getFirst();
            if (!r.isPickable() || !r.ascended() || r.severed() == 0 || r.pose() == null || r.released())
                throw new IllegalStateException("Missing remains or restored horn");
            var neck = Flight.joint(r.pose(), Flight.segment[r.neckLink()], Flight.segment[r.neckLink()]);
            Vec3 out = new Vec3(-neck.x, 0, -neck.z).normalize();
            Vec3 pos = r.position().add(out.scale(3.48));
            p.setGameMode(GameType.SURVIVAL);
            p.setItemInHand(HAND, ItemStack.EMPTY);
            p.teleportTo(pos.x, 111, pos.z);
            p.lookAt(Anchor.EYES, r.knot());
            if (p.getInventory().countItem(ModItems.DRAGON_SINEW) != 0)
                throw new IllegalStateException("Unexpected sinew before harvesting");
            var copy = reload(r);
            copy.interact(p, HAND, Vec3.ZERO);
            if (copy.holder() != p.getId() || !reload(copy).isPickable())
                throw new IllegalStateException("Unable to retry after reload");
            p.setShiftKeyDown(true);
            try {
                copy.tick();
                if (copy.holder() != -1 || copy.released())
                    throw new IllegalStateException("Pull did not cancel");
                copy.interact(p, HAND, Vec3.ZERO);
                for (int i = 0; i < 43; i++)
                    copy.tick();
                if (!copy.released() || reload(copy).isPickable() || p.getInventory().countItem(ModItems.DRAGON_SINEW) != 0)
                    throw new IllegalStateException("Sending off should never drop sinew");
            } finally {
                p.setShiftKeyDown(false);
            }
            System.out.printf("DUEL_PASS remains=1 saved=true cancel=true bow=true knot=%s player=%s%n", r.knot(), p.position());
            return new SinewTrial(r);
        }).get();
        trial.rematch(mc, p);
        Thread.sleep(2600);
        return trial;
    }

    private void rematch(Minecraft mc, ServerPlayer p) throws Exception {
        var server = mc.getSingleplayerServer();
        var dragon = server.submit(() -> {
            var d = ModEntities.DRAGON.create(p.level(), EntitySpawnReason.TRIGGERED);
            d.snapTo(body.position().add(0, 22, 0), 0, 0);
            d.setNoAi(true);
            d.configureEncounter(false, null);
            p.setItemInHand(HAND, new ItemStack(net.minecraft.world.item.Items.IRON_SWORD));
            if (!p.level().addFreshEntity(d))
                throw new IllegalStateException("Cannot start rematch");
            return d;
        }).get();
        expectBody(mc, id, true, false);
        var newer = server.submit(() -> {
            dragon.discard();
            p.setItemInHand(HAND, ItemStack.EMPTY);
            var r = reload(body);
            r.setUUID(java.util.UUID.randomUUID());
            r.snapTo(body.position().add(20, 0, 0), 0, 0);
            if (!p.level().addFreshEntity(r))
                throw new IllegalStateException("Cannot restore adjacent remains");
            return r;
        }).get();
        expectBody(mc, newer.getId(), false, true);
        expectBody(mc, id, true, true);
        server.submit(() -> body.interact(p, HAND, Vec3.ZERO)).get();
        expectBody(mc, id, false, true);
        expectBody(mc, newer.getId(), true, true);
        server.submit(() -> {
            newer.discard();
            p.setShiftKeyDown(true);
            body.tick();
            p.setShiftKeyDown(false);
            if (body.holder() >= 0 || body.released())
                throw new IllegalStateException("Marker failed to return to rest");
        }).get();
        System.out.println("DUEL_PASS rematch=true passthrough=true adjacent=true reveal=true");
    }

    private static void expectBody(Minecraft mc, int id, boolean marker, boolean pickable) throws Exception {
        for (int i = 0; i < 40; i++) {
            Thread.sleep(75);
            if (mc.submit(() -> mc.level.getEntity(id) instanceof DragonRemains r
                    && r.markerOnly == marker && r.isPickable() == pickable).get())
                return;
        }
        throw new IllegalStateException("Body " + id + " expected marker=" + marker + " pickable=" + pickable);
    }

    public void frame(Minecraft mc, long elapsed) {
        if (!(mc.level.getEntity(id) instanceof DragonRemains r)) {
            mc.options.keyDown.setDown(false);
            return;
        }
        if (!clicked && elapsed >= 1_100_000_000L) {
            if (!(mc.hitResult instanceof EntityHitResult hit) || hit.getEntity() != r)
                throw new IllegalStateException("Failed to aim at scale, hit=" + mc.hitResult + " from="
                        + mc.player.getEyePosition() + " knot=" + r.knot());
            clicked = true;
            KeyMapping.click(mc.options.keyUse.getDefaultKey());
        }
        held |= r.holder() == mc.player.getId();
        released |= r.released();
        progress = Math.max(progress, r.pull());
        int stage = Presentation.sinewStage(r.pull());
        if (stage > 0 && (stages & 1 << stage) == 0) {
            stages |= 1 << stage;
            System.out.printf("SINEW stage=%d t=%.3f%n", stage, elapsed / 1e9);
        }
        recoil |= r.released() && r.holder() == mc.player.getId() && r.pull() == 100;
        mc.options.keyDown.setDown(held && !released && elapsed >= 1_700_000_000L && elapsed < 5_000_000_000L);
    }

    public void verify(Minecraft mc) throws Exception {
        var server = mc.getSingleplayerServer();
        var p = server.getPlayerList().getPlayers().getFirst();
        BlockPos anchor = server.submit(() -> {
            int count = p.getInventory().countItem(ModItems.DRAGON_SINEW);
            if (!clicked || !held || !released || !recoil || stages != 14 || count != 1 || !body.isRemoved())
                throw new IllegalStateException("Pull clicked=" + clicked + " held=" + held + " released=" + released
                        + " stages=" + stages + " recoil=" + recoil
                        + " progress=" + progress + " count=" + count + " removed=" + body.isRemoved());
            if (reload(body).interact(p, HAND, Vec3.ZERO) != InteractionResult.PASS)
                throw new IllegalStateException("A spent body accepted another pull");
            int slot = p.getInventory().findSlotMatchingItem(new ItemStack(ModItems.DRAGON_SINEW));
            if (slot < 0 || slot >= 9)
                throw new IllegalStateException("No sinew in hotbar");
            p.getInventory().setSelectedSlot(slot);
            p.setXRot(45);
            if (ModItems.DRAGON_SINEW.use(p.level(), p, HAND) != InteractionResult.FAIL
                    || p.getCooldowns().isOnCooldown(p.getMainHandItem()))
                throw new IllegalStateException("Ground aim should not spend cooldown");
            BlockPos block = p.blockPosition().offset(0, 9, 6);
            p.level().setBlockAndUpdate(block, Blocks.GOLD_BLOCK.defaultBlockState());
            p.lookAt(Anchor.EYES, Vec3.atCenterOf(block));
            return block;
        }).get();
        Thread.sleep(400);
        mc.submit(() -> {
            int slot = mc.player.getInventory().findSlotMatchingItem(new ItemStack(ModItems.DRAGON_SINEW));
            mc.player.getInventory().setSelectedSlot(slot);
            KeyMapping.click(mc.options.keyUse.getDefaultKey());
        }).get();
        Thread.sleep(700);
        server.submit(() -> {
            p.level().removeBlock(anchor, false);
            if (!p.hasEffect(MobEffects.SLOW_FALLING) || p.getY() < 114
                    || !p.getCooldowns().isOnCooldown(p.getMainHandItem()) || p.getInventory().countItem(ModItems.DRAGON_SINEW) != 1)
                throw new IllegalStateException("Tether failed, item=" + p.getMainHandItem() + " y=" + p.getY());
            System.out.printf("DUEL_PASS harvest=1 peakProgress=%d cleared=true tetherRise=%.2f cooldown=true%n",
                    progress, p.getY() - 111);
        }).get();
    }
}
