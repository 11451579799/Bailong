package dev.jixue.entity;

import dev.jixue.Jixue;
import dev.jixue.client.BossMusic;
import dev.jixue.combat.Battle;
import dev.jixue.combat.Presentation;
import dev.jixue.combat.ScoreMix;
import dev.jixue.content.CloudCleaverItem;
import dev.jixue.content.ModEffects;
import dev.jixue.content.ModEntities;
import dev.jixue.content.ModItems;
import dev.jixue.world.FrostPass;
import dev.jixue.world.ModBlocks;
import dev.jixue.world.RuinCourt;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Freeze successive server beats, retaining the production network, animation and sound paths. */
public final class StormTrial {
    private static WhiteDragon dragon;
    private static JukeboxBlockEntity jukebox;

    private static void checkAim(ServerLevel level, Vec3 target) {
        var guard = ModEntities.SENTINEL.create(level, EntitySpawnReason.TRIGGERED);
        var wall = BlockPos.containing(target).north();
        for (boolean slam : new boolean[]{false, true}) {
            guard.setPos(target.add(0, 0, -3));
            guard.customServerAiStep(level);
            int lock = slam ? 12 : 9;
            if (guard.poseTick() != (slam ? -32 : 21)) throw new IllegalStateException("Missing windup");
            while (Math.abs(guard.poseTick()) > lock + 2) guard.customServerAiStep(level);
            // Shift the attacker sideways while keeping the player stationary.
            guard.setPos(target.add(-.75, 0, -3));
            float initial = guard.getYRot();
            for (int y = 0; y < 4; y++) level.setBlockAndUpdate(wall.above(y), Blocks.STONE.defaultBlockState());
            guard.customServerAiStep(level);
            for (int y = 0; y < 4; y++) level.setBlockAndUpdate(wall.above(y), Blocks.AIR.defaultBlockState());
            if (guard.getYRot() != initial) throw new IllegalStateException("Tracked through wall");
            guard.customServerAiStep(level);
            float heading = guard.getYRot();
            if (Math.abs(heading - initial + 5) > .001) throw new IllegalStateException("Did not resume aim");
            guard.setPos(target.add(.75, 0, -3));
            while (Math.abs(guard.poseTick()) > 1) {
                guard.customServerAiStep(level);
                if (guard.getYRot() != heading) throw new IllegalStateException("Turned after lock");
            }
            guard.setPos(target.add(0, 0, -8));
            guard.customServerAiStep(level);
            for (int i = 0; i < dev.jixue.combat.CombatMechanics.sentinelRecovery(slam); i++)
                guard.customServerAiStep(level);
        }
        System.out.println("RELIC_PASS sentinel aim resumed and locked");
    }

    public static void stage(ServerLevel s, BlockPos altar, String beat) {
        var player = s.players().getFirst();
        if (beat.equals("TARGETS")) {
            var reason = EntitySpawnReason.TRIGGERED;
            var boss = ModEntities.DRAGON.create(s, reason);
            var origin = player.position();
            boss.home = origin;
            boss.setPos(origin.add(0, 80, 0));
            var villager = EntityTypes.VILLAGER.create(s, reason);
            var zombie = EntityTypes.ZOMBIE.create(s, reason);
            villager.setPos(origin.add(60, 0, 0));
            zombie.setPos(boss.position());
            if (!boss.validTarget(villager) || !boss.validTarget(zombie) || !boss.validTarget(player))
                throw new IllegalStateException("Horizontal and vertical ranges must be independent");
            for (var type : List.of(EntityTypes.SHEEP, EntityTypes.WOLF, EntityTypes.IRON_GOLEM, EntityTypes.WANDERING_TRADER)) {
                var passive = type.create(s, reason);
                passive.setPos(origin);
                if (boss.validTarget(passive)) throw new IllegalStateException("Friendly target " + type);
            }
            var id = zombie.getUUID();
            if (WhiteDragon.selectTarget(boss, List.of(zombie, villager, player), id, id) != player
                    || WhiteDragon.selectTarget(boss, List.of(player, zombie), id, id) != player
                    || WhiteDragon.selectTarget(boss, List.of(villager), null, null) != villager)
                throw new IllegalStateException("Target priority");
            villager.setPos(origin.add(64, 80, 0));
            if (boss.validTarget(villager)) throw new IllegalStateException("Outside arena");
            boss.setPos(origin.add(0, 88, 0));
            if (boss.validTarget(player)) throw new IllegalStateException("Vertical limit");
            boss.setPos(origin.add(88, 0, 0));
            if (boss.validTarget(player)) throw new IllegalStateException("Horizontal limit");
            System.out.println("DUEL_PASS targets player priority, villagers, monsters, range limits");
            return;
        }
        if (beat.equals("SENTINEL_AIM")) {
            checkAim(s, player.position());
            return;
        }
        if (beat.startsWith("ICE_")) {
            IceTrial.checkMechanics(s, altar, beat);
            return;
        }
        if (beat.equals("BREAK")) {
            dragon = Jixue.find(s, player.position());
            if (dragon.getMaxHealth() != 820)
                throw new IllegalStateException("Unexpected field health " + dragon.getMaxHealth());
            DuelTrace.breakStance(player, altar);
            return;
        }
        if (beat.equals("REPULSE")) {
            if (dragon.staggerTicks() <= 0 || !DuelTrace.damage(player, dragon, 145)
                    || dragon.staggerTicks() != 0 || dragon.getHealth() >= 820 * .82)
                throw new IllegalStateException("Repulse failed hp=" + dragon.getHealth());
            System.out.println("DUEL_PASS repulse hp=" + dragon.getHealth());
            player.teleportTo(.5, 111, 19.5);
            dragon.setHealth(820 * .65F);
            return;
        }
        if (beat.equals("COVER") || beat.equals("CLEAN")) {
            int roof = 0;
            for (BlockPos tile : BlockPos.betweenClosed(altar.offset(-27, 3, -27), altar.offset(27, 3, 27)))
                if (s.getBlockState(tile).is(ModBlocks.RIME_BANK))
                    roof++;
            boolean rain = beat.equals("COVER");
            if (rain ? roof != 27 || !dragon.underDome() : roof != 0 || dragon.underDome())
                throw new IllegalStateException("Field shelter roof=" + roof + " clock=" + dragon.clock());
            System.out.println("DUEL_PASS " + beat + " roof=" + roof + " altitude=" + (dragon.getY() - 111)
                    + " move=" + DuelTrace.move(dragon));
            if (!rain)
                dragon.discard();
            return;
        }
        if (beat.equals("PASS")) {
            var chest = (ChestBlockEntity)s.getBlockEntity(altar.north(14));
            var book = chest.getItem(2).get(DataComponents.WRITTEN_BOOK_CONTENT);
            if (book.pages().size() != 5 || !chest.getItem(6).is(ModItems.FROST_TEMPLATE))
                throw new IllegalStateException("Sanctum cache");
            var post = altar.offset(FrostPass.GATE_X, -7, FrostPass.GATE_Z);
            var guard = s.getEntitiesOfClass(FrostSentinel.class, new net.minecraft.world.phys.AABB(post).inflate(14)).getFirst();
            guard.kill(s);
            if (!s.getBlockState(post.north(3)).is(ModBlocks.WIND_EYE))
                throw new IllegalStateException("Gate did not open");
            System.out.println("RELIC_PASS pages=5 template=true gate=true");
            return;
        }
        if (beat.equals("LIFT")) {
            if (player.position().subtract(Vec3.atCenterOf(altar)).horizontalDistance() > 12)
                throw new IllegalStateException("Did not clear terrace eaves " + player.position());
            System.out.println("RELIC_PASS wind=" + player.position());
            return;
        }
        if (beat.equals("BLADE")) {
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModItems.CLOUD_CLEAVER));
            return;
        }
        if (beat.equals("MORPH") || beat.equals("LASH")) {
            var wisp = ModEntities.STORM_WISP.create(s, EntitySpawnReason.TRIGGERED);
            wisp.setNoAi(true);
            wisp.setPos(player.getEyePosition().add(player.getLookAngle().scale(4)));
            s.addFreshEntity(wisp);
            player.setShiftKeyDown(beat.equals("MORPH"));
            ModItems.CLOUD_CLEAVER.use(s, player, InteractionHand.MAIN_HAND);
            player.setShiftKeyDown(false);
            if (!CloudCleaverItem.isWhipForm(player.getMainHandItem()) || !wisp.isRemoved())
                throw new IllegalStateException("Whip failed to clear wisp");
            System.out.println("RELIC_PASS " + beat + " wisp=true");
            return;
        }
        if (beat.equals("BLESS")) {
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            var trophy = altar.east(2);
            s.setBlock(trophy, ModBlocks.DRAGON_TROPHY.defaultBlockState(), 3);
            ModBlocks.farewell(player, altar);
            var hit = new BlockHitResult(Vec3.atCenterOf(altar), Direction.UP, altar, false);
            s.getBlockState(altar).useWithoutItem(s, player, hit);
            if (!s.getBlockState(trophy).getValue(ModBlocks.BLESSED) || !player.hasEffect(ModEffects.LEGACY))
                throw new IllegalStateException("Missing blessing");
            System.out.println("RELIC_PASS farewell=true altar=true trophy=true prayer=true");
            return;
        }
        if (beat.equals("WARD_OPEN")) {
            if (!dragon.warded())
                throw new IllegalStateException("Expected an active ward");
            dragon.sync.cast = 0;
            dragon.sync.posture = 1;
            return;
        }
        if (beat.equals("WARD")) {
            dragon.setHealth(dragon.getMaxHealth() * .141F);
            dragon.hurtServer(s, s.damageSources().playerAttack(player), 120F);
            if (!dragon.warded() || dragon.getHealth() != dragon.getMaxHealth() * Battle.WARD_FRACTION)
                throw new IllegalStateException("Ward threshold");
            System.out.println("RELIC_PASS ward=" + dragon.getHealth() + "/" + dragon.getMaxHealth());
            return;
        }
        if (beat.equals("ARRIVAL")) {
            dragon = ModEntities.DRAGON.create(s, EntitySpawnReason.TRIGGERED);
            dragon.configureEncounter(true, altar);
            dragon.snapTo(7, 119, 33, 150, 0);
            dragon.face(150);
            dragon.setNoAi(true);
            if (!s.addFreshEntity(dragon))
                throw new IllegalStateException("Dragon spawn rejected");
            RuinCourt.raise(s, altar, dragon.getUUID());
            return;
        }
        if (beat.equals("DISC") || beat.equals("HIFI")) {
            var pos = altar.offset(2, 0, -4);
            s.setBlock(pos, Blocks.JUKEBOX.defaultBlockState(), 3);
            jukebox = (JukeboxBlockEntity) s.getBlockEntity(pos);
            jukebox.setTheItem(new ItemStack(beat.equals("HIFI") ? ModItems.DISC_HIFI : ModItems.DISC));
            if (!jukebox.getSongPlayer().isPlaying() || jukebox.getComparatorOutput() != 13)
                throw new IllegalStateException("Disc did not start");
            return;
        }
        if (beat.equals("EJECT")) {
            jukebox.popOutTheItem();
            s.removeBlock(jukebox.getBlockPos(), false);
            return;
        }
        if (beat.equals("BATTLE")) {
            dragon.enterCourt(s);
            dragon.setHealth(dragon.getMaxHealth() * .32f);
            dragon.sync.phase = 3;
            return;
        }
        if (beat.equals("FAREWELL")) {
            // The distant camera can unload the arena and replace the original entity instance.
            if (!(s.getEntity(dragon.getUUID()) instanceof WhiteDragon current))
                throw new IllegalStateException("Preview dragon has not reloaded");
            current.kill(s);
            return;
        }
        String[] args = beat.split(" ");
        var move = Battle.Move.valueOf(args[0]);
        var frame = dragon.sync;
        frame.clock = Integer.parseInt(args[1]);
        frame.cast = move.id;
        frame.phase = 3;
        frame.stance = 65;
        frame.yaw = 0;
        frame.x = .5;
        frame.z = 22.5;
        var marks = switch (move) {
            case HAIL -> List.of(new Vec3(-5, 0, -4), new Vec3(3, 0, -6), new Vec3(6, 0, 2));
            case LANCE -> List.of(new Vec3(0,0,12), new Vec3(0,0,-10), new Vec3(-5,0,10), new Vec3(3,0,-10));
            default -> List.of(Vec3.ZERO);
        };
        boolean lance = move == Battle.Move.LANCE;
        frame.updateSigils(lance ? marks.subList(0, 2) : marks, Vec3.ZERO, 0, lance,
                lance ? marks.get(2) : Vec3.ZERO, lance ? marks.get(3) : Vec3.ZERO);
        frame.floor = 111.06f;
        frame.options = lance ? 32 : 0;
        frame.cut = frame.clock >= 40 ? 1 : 0;
        if (args.length > 2) {
            frame.horns = 1;
            dragon.emitCue(Presentation.FIRST_EYE, dragon.getEyePosition());
        }
    }

    public static void mix(Minecraft mc, String mode) {
        for (var id : List.of("music.approach", "music.battle", "music.eclipse_hush", "music.last_stand",
                "music_disc.frost_thunder", "music_disc.frost_thunder_hifi",
                "sfx.parry_clang", "sfx.double_parry", "sfx.reversal_catch",
                "sfx.reversal_release", "sfx.horn_break", "sfx.frost_shatter"))
            if (mc.getSoundManager().getSoundEvent(Jixue.id(id)) == null)
                throw new IllegalStateException("Unresolved event " + id);
        String detail = mode;
        boolean ok = true;
        for (var stem : ScoreMix.values()) {
            float gain = BossMusic.gain(stem);
            detail += " " + stem + "=" + gain;
            float expected = mode.equals(stem.name()) ? 1 :
                    mode.equals("ECLIPSE_HUSH") && stem == ScoreMix.BATTLE ? .12f : 0;
            ok &= Math.abs(gain - expected) < .005 && BossMusic.active(mc, stem) == (expected > 0);
        }
        if (!ok)
            throw new IllegalStateException(detail);
        System.out.println("MIX_PASS " + detail);
    }
}
