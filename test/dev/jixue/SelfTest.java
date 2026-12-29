package dev.jixue;

import dev.jixue.Battle.Move;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;

public final class SelfTest {
    private static int passed;

    static void check(boolean ok) {
        if (!ok)
            throw new AssertionError("case " + (passed + 1));
        passed++;
    }

    interface Block {
        void call() throws Exception;
    }

    static void reject(Block b) throws Exception {
        try {
            b.call();
        } catch (Exception expected) {
            passed++;
            return;
        }
        throw new AssertionError("should have rejected #" + (passed + 1));
    }

    private static void checkGateClearance() {
        // Relative to terrace floor. Allow four ticks of takeoff delay before horizontal steering.
        double speed = WindEye.GATE_LIFT, y = -5;
        double distance = Math.hypot(FrostPass.GATE_X, FrostPass.GATE_Z - 3);
        int first = (int)((distance - 19) / WindEye.GATE_SPEED);
        int last = (int)Math.ceil((distance - 11) / WindEye.GATE_SPEED) + 4;
        double lowest = Double.POSITIVE_INFINITY;
        for (int tick = 1; tick <= last; tick++) {
            y += speed;
            speed = (speed - (speed > 0 ? .08 : .01)) * .98;
            if (tick >= first)
                lowest = Math.min(lowest, y);
        }
        check(lowest > 13.5);
    }

    private static void testLanguages() throws Exception {
        try (var zh = SelfTest.class.getResourceAsStream("/assets/jixue/lang/zh_cn.json");
                var en = SelfTest.class.getResourceAsStream("/assets/jixue/lang/en_us.json")) {
            var chinese = JsonParser.parseString(new String(zh.readAllBytes(), UTF_8)).getAsJsonObject();
            var english = JsonParser.parseString(new String(en.readAllBytes(), UTF_8)).getAsJsonObject();
            check(chinese.keySet().equals(english.keySet()));
            for (var key : chinese.keySet()) {
                String a = chinese.get(key).getAsString(), b = english.get(key).getAsString();
                check(!a.isBlank() && !b.isBlank() && b.codePoints().noneMatch(cp ->
                        Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN));
                check(a.split("%s", -1).length == b.split("%s", -1).length);
            }
            for (Move move : Move.values()) {
                check(english.has(move.title));
                for (int age : new int[] {-1, 1, 25, 50})
                    check(english.has(Presentation.evadeHint(move, age)));
            }
            for (var response : Presentation.Response.values())
                check(response == Presentation.Response.NONE || english.has(response.text));
        }
    }

    private static void testDragonPalette() throws Exception {
        Path file = Files.createTempFile(Path.of("build"), "dragon-palette-", ".properties");
        try {
            check(DragonPalette.load(file) == DragonPalette.AUTO);
            check(DragonPalette.AUTO.resolve(DragonPalette.AUTO) == DragonPalette.JADE);
            check(DragonPalette.AUTO.resolve(DragonPalette.VIOLET) == DragonPalette.VIOLET);
            check(DragonPalette.AUTO.resolve(DragonPalette.JADE) == DragonPalette.JADE);
            check(DragonPalette.JADE.resolve(DragonPalette.VIOLET) == DragonPalette.JADE);
            check(DragonPalette.VIOLET.resolve(DragonPalette.JADE) == DragonPalette.VIOLET);
            Files.writeString(file, "palette = Violet\nother=kept\n");
            check(DragonPalette.load(file) == DragonPalette.VIOLET);
            for (var p : DragonPalette.values()) {
                p.save(file);
                check(DragonPalette.load(file) == p && Files.readString(file).contains("other=kept"));
            }
            Files.writeString(file, "palette=missing\n");
            reject(() -> DragonPalette.load(file));
        } finally {
            Files.deleteIfExists(file);
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length > 0) {
            for (String group : args) {
                switch (group) {
                    case "hud" -> presentationEffects();
                    case "combat" -> {
                        chains();
                        countersAndFaults();
                        presentationEffects();
                        TerrainTest.run();
                    }
                    case "flight" -> {
                        MotionStorageTest.run();
                        FlightTest.run();
                        TerrainTest.run();
                    }
                    case "fx" -> {
                        SentinelTest.run();
                        testDragonPalette();
                        presentationEffects();
                        FlightTest.run();
                    }
                    default -> throw new IllegalArgumentException(group);
                }
            }
            System.out.println("PASS " + String.join("+", args) + " suites");
            return;
        }
        testDragonPalette();
        testLanguages();
        SpectacleTest.run();
        SentinelTest.run();
        MotionStorageTest.run();
        FlightTest.run();
        check(Battle.tail(10, 10, -.17));
        check(!Battle.tail(2, 2, -.17) && !Battle.tail(10, 10, .89));
        check(!Battle.tail(10, -10, 0) && !Battle.tail(16, 16, 0));
        check(new Battle.State(1, 100, 100, 12, 1, false, 0, 0, null, false).local(0) == Battle.Move.FROST);
        var s = new Battle.State(2, 64, 85, 10, 1, true, 2, 11, Battle.Move.DASH, false);
        check(Battle.phase(.8F) == 1 && Battle.phase(.5F) == 2 && Battle.phase(.3F) == 3);
        check(Battle.cone(11, .99) && !Battle.cone(11, .1) && !Battle.cone(18, 1));
        check(!Battle.ring(2) && Battle.ring(6) && !Battle.ring(13));
        check(Presentation.ringResponse(Move.RING, -4, 3.25) == Presentation.Response.CENTRE
                && Presentation.ringResponse(Move.RING, 5, 12) == Presentation.Response.OUTSIDE
                && Presentation.ringResponse(Move.RING, -2, 12.01) == Presentation.Response.SAFE);
        check(Presentation.ringResponse(Move.PETAL, -4, Battle.INNER) == Presentation.Response.EXIT
                && Presentation.ringResponse(Move.PETAL, 17, Battle.INNER) == Presentation.Response.SAFE
                && Presentation.ringResponse(Move.PETAL, 17, 6) == Presentation.Response.CENTRE
                && Presentation.ringResponse(Move.PETAL, 17, 10) == Presentation.Response.OUTSIDE);
        check(!s.suitable(Battle.Move.DASH) && s.local(1) != null);
        chains();
        countersAndFaults();
        presentationEffects();
        TerrainTest.run();
        System.out.println("PASS " + passed
                + " checks: combat director, chains, arena geometry, presentation.");
    }

    private static Battle.State duel(int phase, int range, Move last) {
        return new Battle.State(phase, 100, 100, range, 1, false, 0, 0, last, false);
    }

    private static void presentationEffects() {
        check(Presentation.sinewPull(0, 120) == 0 && Presentation.sinewPull(-2, 120) == 0);
        check(Presentation.sinewPull(9, 35) < 100 && Presentation.sinewPull(3.99, 120) < 100);
        check(Presentation.sinewPull(4, 36) == 100 && Presentation.sinewPull(7, 90) == 100);
        check(Presentation.sinewPull(2, 180) == 50 && Presentation.sinewPull(7, 18) == 50);
        int lastPull = 0;
        for (int tick = 0; tick <= Presentation.DRAW_TICKS; tick++) {
            int now = Presentation.sinewPull(6, tick);
            check(now >= lastPull && now - lastPull <= 5 && Presentation.sinewStage(now) == tick / 12);
            lastPull = now;
        }
        check(Presentation.sinewRecoil(0) == 0 && Presentation.sinewRecoil(Presentation.RECOIL_TICKS) == 1);
        check(Presentation.hudWidth(427, 0) == 427 && Presentation.hudWidth(740, 160) == 740);
        check(Presentation.hudWidth(427, 160) == 267 && Presentation.hudWidth(320, 160) == 160);
        check(Presentation.hudWidth(560, 160) / 2 + 156 <= 560 - 160);
        int packed = Presentation.packCue(42, Presentation.SHATTER);
        check(Presentation.cueSeq(packed) == 42 && Presentation.cueKind(packed) == Presentation.SHATTER);
        check(Presentation.cuePriority(Presentation.DEATH) > Presentation.cuePriority(Presentation.EXECUTION));
        check(Presentation.cuePriority(Presentation.FALLING) > Presentation.cuePriority(Presentation.EXECUTION));
        check(Presentation.remnant(87, 88, .21) == 1 && Presentation.remnant(87, 88, .35) == 0);
        check(Presentation.remnant(0, 88, .63) == 1 && Presentation.remnant(0, 88, .85) == 0);
        check(Presentation.VICTORY_TICK > 160 && Presentation.VICTORY_TICK < Presentation.DEATH_TICKS - 40);
        check(Presentation.cyclone(-72) == 0 && Presentation.cyclone(0) == 1
                && Presentation.cyclone(Battle.SLAM) == 1 && Presentation.cyclone(Battle.SLAM + 30) == 0);
        check(Presentation.eclipseResponse(-14, 3.95, 0, 0) == Presentation.Response.OUT);
        check(Presentation.eclipseResponse(-14, 7, 0, 0) == Presentation.Response.GALE);
        check(Presentation.eclipseResponse(6, 5, 0, 0) == Presentation.Response.IN);
        check(Presentation.eclipseResponse(6, 9, 0, 0) == Presentation.Response.AWAY);
        check(Presentation.eclipseResponse(6, 11.3, 0, 0) == Presentation.Response.HOLD);
        check(Presentation.eclipseResponse(44, 0, 0, 0) == Presentation.Response.JUMP);
        check(Presentation.eclipseResponse(44, 11, 0, 0) == Presentation.Response.NONE);
        check(Presentation.eclipseResponse(48, 11, 0, 0) == Presentation.Response.BRACE);
        check(Presentation.eclipseResponse(58, 0, 0, 12) == Presentation.Response.JUMP);
        check(Presentation.eclipseResponse(69, 0, 0, 12) == Presentation.Response.STEP);
        check(Presentation.eclipseResponse(69, 0, 1, 12) == Presentation.Response.CLEAR);
        check(Presentation.eclipseResponse(76, 0, 0, 12) == Presentation.Response.NONE);
        check(!Battle.columnOpen(47.9) && Battle.columnOpen(48) && Battle.columnOpen(75.9) && !Battle.columnOpen(76));
        check(Presentation.eclipseResponse(23, 0, 0, 7, 1) == Presentation.Response.IN);
        check(Presentation.eclipseResponse(42, 0, 0, 7, 1) == Presentation.Response.SHELTER);
        check(Presentation.eclipseResponse(56, 0, 0, 2, 1) == Presentation.Response.RISE);
        check(Presentation.eclipseResponse(56, 0, 1, 3.25, 0) != Presentation.Response.RISE);
        check(Presentation.eclipseResponse(56, 0, 3, 0, 0) != Presentation.Response.RISE);
        check(Presentation.eclipseResponse(76, 0, 0, 7, 1) == Presentation.Response.NONE);
        check(Presentation.clawResponse(0, 10, 0) == Presentation.Response.BRACE);
        check(Presentation.clawResponse(7, 10, 0) == Presentation.Response.JUMP);
        check(Presentation.clawResponse(7, 10, .65) == Presentation.Response.NONE);
        check(Presentation.clawResponse(18, 1, 0) == Presentation.Response.JUMP);
        check(Presentation.clawResponse(22, 10, 0) == Presentation.Response.BRACE);
        check(Presentation.clawResponse(29, 10, 0) == Presentation.Response.JUMP);
        check(Presentation.clawResponse(39, 10, 0) == Presentation.Response.NONE);
        check(Presentation.clawResponse(20, 20, 0) == Presentation.Response.NONE);
        // Second claw passes a standing eye from the half-slab beside the altar.
        check(Presentation.iceScale(.20, -1.05, .22, .56, 1.17, .29) == 0);
        check(Presentation.iceScale(1.5, -1.05, 0, .56, 1.17, .29) < .15);
        check(Presentation.iceScale(3, -1.05, 0, .56, 1.17, .29) == 1);
        check(Presentation.iceScale(0, -5, 0, .56, 1.17, .29) == 1);
        check(Presentation.iceScale(0, 3, 0, .56, 1.17, .29) == 1);
        check(Presentation.iceScale(0, -1.05, 1.5, .56, 1.17, -.29)
                == Presentation.iceScale(1.5, -1.05, 0, .56, 1.17, .29));
        for (int k = 0; k < 6; k++) {
            check(Presentation.leader(-39 + k * 4, k) == 1 && Presentation.leader(-35 + k * 4, k) == 0);
            check(Presentation.leader(30, k) == 0);
        }
        for (int i = 0; i < 88; i++) {
            float prior = 1;
            for (int j = 0; j <= Presentation.DEATH_TICKS; j++) {
                float k = Presentation.remnant(i, 88, (double) j / Presentation.DEATH_TICKS);
                if (k < 0 || k > prior || prior - k > .08f)
                    throw new AssertionError("Death dissolve discontinuity at link " + i);
                prior = k;
            }
        }
        check(Presentation.cuePriority(Presentation.PYLON_SNARE) > Presentation.cuePriority(Presentation.SHATTER));
        check(Presentation.cuePriority(Presentation.SHATTER) > Presentation.cuePriority(Presentation.CRIT_HEAD));
        check(Presentation.distanceFalloff(0, 48) == 1.0 && Presentation.distanceFalloff(48, 48) == 0.0);
        check(Presentation.distanceFalloff(24, 48) > 0.4 && Presentation.distanceFalloff(24, 48) < 0.6);

        var shake = new Presentation.ShakeModel();
        check(!shake.active() && shake.sample(1, 1) == Presentation.ShakeModel.Sample.ZERO);
        shake.triggerCue(Presentation.SLAM_ECLIPSE, 6.0);
        check(shake.active());
        shake.advance(0.05);
        var active = shake.sample(1.0, 1.0);
        check(Math.abs(active.yawDeg()) + Math.abs(active.pitchDeg()) + Math.abs(active.rollDeg()) > 0.25f);
        check(active.fovDeltaDeg() > 0.3f);
        check(shake.sample(0, 1).fovDeltaDeg() == 0);
        var muted = shake.sample(0.0, 0.0);
        check(muted.yawDeg() == 0f && muted.pitchDeg() == 0f && muted.rollDeg() == 0f && muted.fovDeltaDeg() == 0f);
        for (int i = 0; i < 40; i++)
            shake.advance(0.1);
        var settled = shake.sample(1.0, 1.0);
        check(!shake.active() && settled == Presentation.ShakeModel.Sample.ZERO);
        check(settled.yawDeg() == 0f && settled.pitchDeg() == 0f && settled.rollDeg() == 0f
                && settled.fovDeltaDeg() == 0f);

        shake.triggerCue(Presentation.PARRY, 4.0);
        shake.advance(0.04);
        // Four render frames now own the complete punch. Never stack the old slow spring on top.
        check(Presentation.punch(Presentation.PARRY, 0) < -2 && shake.sample(1, 1).fovDeltaDeg() == 0);

        var hud = new Presentation.HudModel();
        hud.syncHealth(360, 360, 0.05);
        hud.syncHealth(300, 360, 0.05);
        check(hud.hpRatio < 0.85 && hud.trailRatio > 0.99 && Math.round(hud.comboDamage) == 60);
        // Trail holds briefly before smoothly catching up to live HP
        hud.syncHealth(300, 360, 0.20);
        check(hud.trailRatio > 0.99);
        for (int i = 0; i < 40; i++)
            hud.syncHealth(300, 360, 0.05);
        check(Math.abs(hud.trailRatio - hud.hpRatio) < 1e-4 && hud.comboDamage == 0.0);

        hud.syncStance(80, 0, 0.4);
        check(hud.smoothStance > 0.7 && hud.smoothStance <= 0.81);
        hud.triggerCue(Presentation.FALLING, true);
        hud.advanceEffects(.1, 3, false, false);
        check(hud.currentFlashAlpha() > 0 && hud.currentFlashAlpha() < .36 && !hud.bannerVictory);
        for (int i = 0; i < 12; i++)
            hud.advanceEffects(.1, 3, false, false);
        hud.triggerCue(Presentation.DEATH, true);
        hud.advanceEffects(0.5, 3, false, false);
        check(hud.bannerVictory && hud.bannerAlpha() > 0.8 && hud.bannerLineExpand() > 0.95);
        check(hud.currentFlashAlpha() == 0 && hud.bannerTitle.equals("hud.jixue.victory"));
        check(Presentation.REST_TICK < Presentation.VICTORY_TICK && Presentation.REST_TICK + 45 < Presentation.DEATH_TICKS);
        for (int i = 0; i < 50; i++)
            hud.advanceEffects(0.1, 3, false, false);
        check(hud.bannerAlpha() == 0.0 && hud.currentFlashAlpha() == 0.0);
        check(!hud.hasEffects());
        hud.triggerCue(Presentation.PYLON_SNARE, true);
        check(hud.hasEffects() && hud.bannerTitle.equals("hud.jixue.snare"));
        hud.reset();
        hud.syncHealth(120, 360, 0.05);
        check(!hud.hasEffects() && hud.comboDamage == 0 && hud.trailRatio == hud.hpRatio);
        hud.syncHealth(80, 240, 0.05);
        check(hud.comboDamage == 0 && hud.hitConfirmAlpha() == 0);

        // Off-screen threat arrow: hidden in front, visible to the right/behind
        var front = Presentation.offscreenThreat(0, 0, 1, 1, 0, 0, 0, 1, 0, 0.2, 0.1, 10, true);
        check(!front.visible());
        var right = Presentation.offscreenThreat(0, 0, 1, 1, 0, 0, 0, 1, 0, 10, 0, 0, true);
        check(right.visible() && right.sx() > 0.95 && right.urgent());
        var behind = Presentation.offscreenThreat(0, 0, 1, 1, 0, 0, 0, 1, 0, 0, 0, -10, false);
        check(behind.visible() && !behind.urgent());

        // Crosshair hit-confirm flash lifecycle
        hud.triggerCue(Presentation.ORB_BREAK, true);
        check(hud.hitConfirmAlpha() > 0.9 && hud.hitConfirmMajor);
        hud.advanceEffects(0.4, 2, false, true);
        check(hud.hitConfirmAlpha() == 0.0);

        for (int phase = 1; phase <= 3; phase++) {
            float body = CombatMechanics.armorMultiplier(phase, false, false);
            float head = CombatMechanics.armorMultiplier(phase, true, false);
            check(body == (phase == 3 ? .25F : 1F) && head == (phase == 3 ? .45F : 1F));
            check(CombatMechanics.armorMultiplier(phase, true, true) == 1F);
            for (int posture = 0; posture <= 2; posture++) {
                boolean broken = posture == 2, resting = posture > 0;
                float eyeHit = CombatMechanics.hitMultiplier(true, true, broken, resting);
                float headHit = head * CombatMechanics.hitMultiplier(true, false, broken, resting);
                float bodyHit = body * CombatMechanics.hitMultiplier(false, false, broken, resting);
                check(.75F * bodyHit < headHit && headHit < eyeHit && (!broken || eyeHit == 4.5F));
            }
        }

        for (boolean broken : new boolean[]{false, true}) {
            float arrowEye = CombatMechanics.projectileDamage(8, true, true, broken, true);
            float arrowHead = CombatMechanics.projectileDamage(8, true, false, broken, true);
            check(arrowEye > arrowHead && arrowHead > CombatMechanics.projectileDamage(8, false, false, broken, true));
            check(arrowEye < 8 * CombatMechanics.hitMultiplier(true, true, broken, true));
        }
        check(CombatMechanics.projectileDamage(4, true, true, false, false) == 4 * 1.8F);
        check(CombatMechanics.projectileDamage(8, true, true, true, true) == 18F);
        // The TAS hit the exposed eye with two Power V criticals for 21 and 23 raw.
        check(CombatMechanics.projectileDamage(21, true, true, true, true) == 31F);
        check(CombatMechanics.projectileDamage(23, true, true, true, true) == 33F);
        check(CombatMechanics.projectileDamage(23, false, false, true, true) == 23F);
        float followUp = CombatMechanics.hitMultiplier(true, true, true, true, true);
        check(followUp == 2.75F && 8 * followUp > CombatMechanics.projectileDamage(8, true, true, true, true));
        check(CombatMechanics.hitMultiplier(true, true, false, true, true) == 2.4F);
        float normal = CombatMechanics.pressureBonus(12, 2, 3, false, false, 1);
        float repeat = CombatMechanics.pressureBonus(12, 2, 3, false, true, 1);
        float eating = CombatMechanics.pressureBonus(12, 2, 3, true, false, 1);
        check(normal > 0 && normal < repeat && repeat < eating);
        check(eating == CombatMechanics.pressureBonus(12, 2, 3, true, true, 1));
        check(eating == 12F * .60F);
        check(CombatMechanics.pressureBonus(12, 2, 3, true, true, .5F) < eating);
        check(CombatMechanics.pressureBonus(12, 9, 3, true, true, 1) == 0);
        check(CombatMechanics.pressureBonus(0, 0, 3, true, true, 0) == 0);

        // Creative combat mechanics: chained parry, pearl disruption, aerial plunge, jump-evade
        var tracker = new CombatMechanics.ExchangeTracker();
        UUID player = UUID.randomUUID();
        check(!tracker.underPressure(player, 5));
        tracker.struck(player, 5);
        check(tracker.underPressure(player, 45) && !tracker.underPressure(player, 46));
        check(!tracker.underPressure(UUID.randomUUID(), 10));
        tracker.removeAbsentPlayers(player::equals);
        check(!tracker.underPressure(player, 10));
        var p1 = tracker.recordParry(player, 100);
        check(!p1.chained() && p1.chainCount() == 1 && p1.riposteDamage() == CombatMechanics.PARRY_RIPOSTE_BASE_DAMAGE
                && p1.bonusStance() == 0);
        var p2 = tracker.recordParry(player, 160);
        check(p2.chained() && p2.chainCount() == 2 && p2.riposteDamage() == CombatMechanics.PARRY_RIPOSTE_CHAIN_DAMAGE
                && p2.bonusStance() == CombatMechanics.PARRY_CHAIN_BONUS_STANCE
                && 42 + 42 + p2.bonusStance() == 100);
        var pExpired = tracker.recordParry(player, 160 + CombatMechanics.PARRY_CHAIN_WINDOW_TICKS + 1);
        check(!pExpired.chained() && pExpired.chainCount() == 1);

        check(CombatMechanics.isPearlChanneling(Move.THUNDER, -10));
        check(CombatMechanics.isPearlChanneling(Move.ECLIPSE, 20));
        check(!CombatMechanics.isPearlChanneling(Move.ECLIPSE, 48));
        check(!CombatMechanics.isPearlChanneling(Move.DASH, -10));
        check(CombatMechanics.triggersPearlDisruption(Move.STAR, -8, false, true, 6.0F));
        check(!CombatMechanics.triggersPearlDisruption(Move.STAR, -8, true, true, 12.0F));
        check(!CombatMechanics.triggersPearlDisruption(Move.STAR, -8, false, false, 12.0F));
        check(!CombatMechanics.triggersPearlDisruption(Move.STAR, -8, false, true, 5.9F));

        check(CombatMechanics.isAerialPlungeCrit(true, false, -0.25, 1.2F));
        check(!CombatMechanics.isAerialPlungeCrit(true, true, 0.0, 0.0F));
        check(!CombatMechanics.isAerialPlungeCrit(false, false, -0.25, 1.2F));

        check(CombatMechanics.isPerfectWaveJump(false, 1.1));
        check(!CombatMechanics.isPerfectWaveJump(true, 1.1));
        check(!CombatMechanics.isPerfectWaveJump(false, 0.2));
        check(tracker.tryJumpEvade(player, 200) && !tracker.tryJumpEvade(player, 220)
                && tracker.tryJumpEvade(player, 200 + CombatMechanics.EVADE_COOLDOWN_TICKS));

        check(CombatMechanics.isFrostAspect(Move.FROST) && CombatMechanics.isLightningAspect(Move.THUNDER));

        check(Presentation.warningTicks(null, -2) == 0);
        check(Presentation.eclipseResponse(-45, 1, 0, 0) == Presentation.Response.NONE
                && Battle.eyeOpen(-45) && Presentation.eclipseResponse(-25, 9, 0, 0) == Presentation.Response.GALE);
        check(Presentation.clawResponse(-18, 3, 0) == Presentation.Response.NONE);
        for (Move move : Move.values()) {
            int lead = Presentation.warningLead(move);
            check(lead >= 12 && lead <= move.wind && Presentation.warningTicks(move, -lead - 1) == 0
                    && Presentation.warningTicks(move, -lead) == lead);
            check(Presentation.warningTicks(move, -7) == 7 && !Presentation.evadeHint(move, -7).isBlank());
            for (int t = 0; t < move.duration(); t++) {
                int ahead = Presentation.warningTicks(move, t);
                if (ahead != 0 && (ahead < 1 || ahead > 12 || !move.pulse(t + ahead)))
                    throw new AssertionError("Spurious warning: " + move + " at " + t);
            }
        }
        check(Presentation.warningTicks(Move.HAIL, 1) == Battle.HAIL_REPEAT - 1
                && Presentation.warningTicks(Move.HAIL, Battle.HAIL_REPEAT) == 0);
        check(!Presentation.evadeHint(Move.PETAL, -1).equals(Presentation.evadeHint(Move.PETAL, 1)));

        // The built client must leave fog color and distance to vanilla or the shader pack.
        try (var stream = SelfTest.class.getResourceAsStream("/jixue.mixins.json")) {
            var client = JsonParser.parseString(new String(stream.readAllBytes(), UTF_8))
                    .getAsJsonObject().getAsJsonArray("client");
            check(!client.contains(new JsonPrimitive("FogRendererMixin")));
            check(SelfTest.class.getResource("/dev/jixue/mixin/FogRendererMixin.class") == null);
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }

        // M1-M3: Config parsing, multiplayer & ascended scaling
        BossConfig cfg = BossConfig.parse("healthScale=1.5\ndamageScale=99\nterrainDestruction=false\nshakeIntensity=-2");
        check(Math.abs(cfg.healthScale - 1.5) < 1e-6 && Math.abs(cfg.damageScale - 4.0) < 1e-6
                && !cfg.worldTerrainDestruction && cfg.shakeIntensity == 0.0);
        BossConfig def = new BossConfig();
        check(BossConfig.parse(cfg.serialize()).healthScale == cfg.healthScale);
        check(def.scaledMaxHealth(360F, 1, false) == 360F);
        check(def.scaledMaxHealth(360F, 3, false) > 360F && def.scaledMaxHealth(360F, 1, true) > 500F);
        check(def.scaledStanceThreshold(1, false) == 100 && def.scaledStanceThreshold(3, true) > 150);

        // M1: Mid-Air Lightning Reversal, Storm Pylon Tether, Spine Ride, Updraft & Frost-Thunder Shatter
        check(CombatMechanics.canCatchLightningReversal(Move.THUNDER, false, true));
        check(!CombatMechanics.canCatchLightningReversal(Move.THUNDER, true, true));
        check(!CombatMechanics.canCatchLightningReversal(Move.TAIL, false, true));
        check(!CombatMechanics.canCatchLightningReversal(Move.STAR, false, false));
        var first = new net.minecraft.world.entity.LivingEntity.SwingDescription(null, null, 6);
        var second = new net.minecraft.world.entity.LivingEntity.SwingDescription(null, null, 6);
        check(tracker.startReversal(player, true, first) && !tracker.startReversal(player, false, first));
        var revState = tracker.consumeReversal(player);
        check(!revState.canRelease(false, first) && !revState.canRelease(false, null));
        check(revState.canRelease(false, second) && !revState.canRelease(true, second));
        check(revState != null && revState.releaseDamage() == CombatMechanics.REVERSAL_MIRROR_DAMAGE
                && revState.remainingTicks == CombatMechanics.REVERSAL_MIRROR_WINDOW_TICKS);

        check(CombatMechanics.tetherIntercepts(0, 0, 20, 0, 10, 2.5, 3.2));
        check(!CombatMechanics.tetherIntercepts(0, 0, 20, 0, 10, 5.0, 3.2));
        check(!CombatMechanics.tetherIntercepts(0, 0, 2, 0, 1, 0, 3.2)); // span too short
        check(!CombatMechanics.tetherIntercepts(0, 0, 50, 0, 25, 0, 3.2)); // span too long
        FrostPatternTest.run();
        var beam = new LightningBeam(new net.minecraft.world.phys.Vec3(-123456.5, 112.8, 0.5),
                new net.minecraft.world.phys.Vec3(-123434.5, 112.8, 0.5));
        var buffer = io.netty.buffer.Unpooled.buffer();
        try {
            LightningBeam.CODEC.encode(buffer, beam);
            check(LightningBeam.CODEC.decode(buffer).equals(beam) && !buffer.isReadable());
        } finally {
            buffer.release();
        }

        check(!tracker.startSpineRide(player, -1) && !tracker.startSpineRide(player, 10));
        check(tracker.startSpineRide(player, 4) && !tracker.spineRide(player).atSkull());
        check(tracker.hasRiders() && !tracker.spineRide(player).execute(true, first));
        var rider = new CombatMechanics.SpineRideState(9);
        for (int t = 1; t <= 46; t++) {
            rider.ticks = t;
            double progress = rider.advance(true, true, false, false);
            double slot = rider.partSlot - progress;
            if (Math.abs(slot - (9 - Math.max(0, t - 6) / 5.)) > .001)
                throw new AssertionError("Uneven climb at tick " + t);
        }
        check(rider.atSkull() && !rider.ready());
        var paused = new CombatMechanics.SpineRideState(6);
        for (int i = 0; i < 20; i++) {
            paused.ticks++;
            check(paused.advance(false, false, true, false) == 0 && paused.partSlot == 6);
        }
        check(paused.side == 1);
        for (int i = 0; i < 3; i++)
            paused.advance(false, true, false, true);
        check(paused.side == -1 && paused.advance(false, false, false, false) == .5);
        check(!rider.execute(true, first) && rider.ready() && !rider.execute(true, first));
        check(!rider.execute(false, second) && !rider.ready());
        check(!rider.execute(true, first) && rider.execute(true, second));
        tracker.spineRide(player).partSlot = 1;
        check(tracker.spineRide(player).atSkull() && tracker.endSpineRide(player) != null);
        check(tracker.startSpineRide(player, 9) && tracker.startReversal(player, false, null));
        check(tracker.reversal(player).canRelease(false, first));
        tracker.removeAbsentPlayers(player::equals);
        check(tracker.spineRide(player) == null && tracker.reversal(player) == null);

        tracker.spawnUpdraft(10, 64, 10);
        var cols = tracker.tickUpdrafts();
        check(cols.size() == 1 && cols.getFirst().contains(11.5, 68.0, 10.5)
                && !cols.getFirst().contains(20.0, 68.0, 10.5));
        var updraft = cols.getFirst();
        check(updraft.lift(64, false, false, false) == 0 && updraft.lift(64, true, true, false) == 0);
        check(updraft.lift(64, true, false, true) == .44 && updraft.lift(64, true, false, false) == .56);
        check(updraft.lift(69, true, false, true) > 0 && updraft.lift(69, true, false, true) < .15);
        check(updraft.lift(70, true, false, true) == 0 && updraft.lift(70, true, false, false) > 0);
        tracker.spawnUpdraft(12, 64, 10, true);
        cols = tracker.tickUpdrafts();
        check(!cols.getFirst().charged && cols.getLast().charged);
        for (int i = 1; i < CombatMechanics.STORM_UPDRAFT_TICKS; i++)
            cols = tracker.tickUpdrafts();
        check(cols.size() == 1 && cols.getFirst() == updraft);

        check(CombatMechanics.frostShatterDamage(6.0F, 1) == 6.0F
                && CombatMechanics.frostShatterDamage(6.0F, 3) == 11.0F);

        check(CombatMechanics.freezingTicks(Move.FROST) == 110 && CombatMechanics.freezingTicks(Move.HAIL) == 80);
        check(CombatMechanics.isFrostAspect(Move.TAIL) && CombatMechanics.freezingTicks(Move.TAIL) == 0);
        check(CombatMechanics.shattersMark(Move.DASH) && CombatMechanics.shattersMark(Move.THUNDER));
        check(!CombatMechanics.shattersMark(Move.FROST) && !CombatMechanics.shattersMark(Move.HAIL));

        // M2: Deterministic Cloudsea Sanctum region chunk placement
        for (Move m : Move.values()) {
            check(!CombatMechanics.canSnare(false, false, m, -1));
            check(!CombatMechanics.canSnare(false, false, m, 0));
        }
        check(!CombatMechanics.canSnare(false, false, null, 0));
        check(!CombatMechanics.canSnare(false, true, Move.DASH, -1));
        check(!CombatMechanics.canSnare(false, true, Move.WAVE, 0));
        check(CombatMechanics.canSnare(false, true, Move.DASH, 10));
        check(CombatMechanics.canSnare(true, false, Move.WAVE, 0));
        check(!CombatMechanics.canSnare(true, false, Move.ECLIPSE, Battle.SLAM));
        check(CombatMechanics.tetherAvailable(Move.ECLIPSE, 35));
        check(Battle.gale(-21, 10) > .16 && Battle.gale(-21, 5) == 0 && Battle.gale(-21, 24) == 0);
        check(Battle.gale(-32, 10) == 0 && Battle.gale(-10, 10) == 0 && Battle.gale(0, 10) == 0);
        check(!CombatMechanics.tetherAvailable(Move.ECLIPSE, 36));
        check(!CombatMechanics.tetherAvailable(Move.ECLIPSE, Battle.AFTERSHOCK));
        check(CombatMechanics.tetherAvailable(Move.ECLIPSE, Battle.AFTERSHOCK + 1));
        check(CombatMechanics.tetherAvailable(Move.WAVE, 36));
        var cells = RuinLayout.cells();
        var used = new HashSet<Long>();
        var seals = new HashSet<Integer>();
        int last = -1, cursor = 0;
        for (var c : cells) {
            var p = c.offset();
            if (c.tick() < last || !used.add(p.asLong()) || c.carving() < 0 || c.carving() > 15
                    || p.getX() * p.getX() + p.getZ() * p.getZ() < 16 * 16)
                throw new AssertionError("invalid ruin block: " + c);
            last = c.tick();
            if (c.carving() == RuinLayout.SEAL)
                seals.add(RuinLayout.sealIndex(p.getX(), p.getY(), p.getZ()));
        }
        check(seals.equals(Set.of(0, 1, 2, 3)));
        check(last <= CloudseaSanctum.RISE_END);
        checkRiseScheduling(cells);
        check(RuinLayout.batchSize(320, 20) == 320 && RuinLayout.batchSize(320, 41) == 160
                && RuinLayout.batchSize(320, 50) == 80 && RuinLayout.batchSize(24, 55) == 6);
        var ledger = new it.unimi.dsi.fastutil.longs.LongArrayList();
        for (var c : cells)
            ledger.add(c.offset().offset(-13, 111, 22).asLong());
        var original = new it.unimi.dsi.fastutil.longs.LongOpenHashSet(ledger);
        RuinLayout.groupForRemoval(ledger);
        var seenSections = new HashSet<Long>();
        long previousSection = Long.MIN_VALUE;
        for (int i = 0; i < ledger.size(); i++) {
            long pos = ledger.getLong(i);
            long section = net.minecraft.core.SectionPos.blockToSection(pos);
            if (!original.remove(pos) || section != previousSection && !seenSections.add(section))
                throw new AssertionError("Retirement duplicated a block or reopened a section");
            previousSection = section;
        }
        check(original.isEmpty());
        for (int sign : new int[]{-1, 1}) {
            check(used.contains(net.minecraft.core.BlockPos.asLong(0, 72, sign * 48)));
            check(used.contains(net.minecraft.core.BlockPos.asLong(23, 38, sign * 48)));
        }
        check(PursuitPath.orbitHeight(1, false, -1) == 4 && PursuitPath.orbitHeight(3, true, 1) == 50);
        for (int phase = 1; phase <= 3; phase++) {
            for (double gap : new double[] { 0, 3.5, 12.5, 21 }) {
                Vec3 p = new Vec3(gap, 112, 0);
                Vec3 target = new Vec3(0, 111, 0);
                Vec3 frost = PursuitPath.spellAnchor(p, target, 80, 111, true, phase, false);
                Vec3 ring = PursuitPath.spellAnchor(p, target, 80, 111, false, phase, true);
                check(frost.y >= (phase == 1 ? 120 : 128) && frost.horizontalDistance() >= 12 && frost.horizontalDistance() <= Battle.FROST_REACH);
                check(ring.y >= (phase == 1 ? 120 : 131) && Battle.ring(ring.horizontalDistance()));
            }
            for (Move previous : new Move[] { Move.DASH, Move.WAVE, Move.TAIL, Move.LANCE, Move.ECLIPSE }) {
                var state = duel(phase, 9, previous);
                check(!state.local(3).lowPass());
                check(!new Battle.Chain().next(state, 4, Move.TAIL, false, false, false,
                        false, false, false).lowPass());
            }
        }
        check(PursuitPath.descentSpeed(24, 14) > 1.5 && PursuitPath.descentSpeed(1, 10) == 0);
        var doomed = new HashSet<Long>();
        int order = -1;
        for (var c : RuinLayout.fracture()) {
            if (c.fractureOrder() < order || c.offset().getY() < 6 || !used.contains(c.offset().asLong()))
                throw new AssertionError("Invalid crown fracture " + c);
            order = c.fractureOrder();
            doomed.add(c.offset().asLong());
        }
        check(doomed.contains(net.minecraft.core.BlockPos.asLong(-12, 19, -37)));
        check(doomed.contains(net.minecraft.core.BlockPos.asLong(45, 53, 0)));
        int top = RuinLayout.TOP;
        var rim = RuinLayout.brokenRim();
        check(rim.length > 128 && rim.length < 1500);
        for (var c : rim) {
            var p = c.offset();
            if (p.getY() > top || p.getY() < 44 || Math.abs(p.getZ()) < 47
                    || !used.contains(p.asLong()) || doomed.contains(p.asLong()))
                throw new AssertionError("Unsafe celestial wheel fracture " + p);
            top = p.getY();
        }
        check(!doomed.contains(net.minecraft.core.BlockPos.asLong(0, 59, -45)));
        check(!RuinLayout.fragileWall(21, 1, 0) && RuinLayout.fragileWall(-14, 1, -38)
                && !RuinLayout.fragileWall(-14, -1, -38));
        check(RuinLayout.fragileWall(45, 53, 0) && RuinLayout.fragileWall(-12, 19, -37));
        check(!RuinLayout.fragileWall(0, 0, -21) && !RuinLayout.fragileWall(11, 1, 0));
        int shattered = 0;
        for (var wall : RuinLayout.lowerWalls()) {
            if (wall.getY() < 0 || RuinLayout.sealIndex(wall.getX(), wall.getY(), wall.getZ()) >= 0)
                throw new AssertionError("Protected court cell in shock front " + wall);
            if (RuinLayout.shockDelay(wall, 0, 0, 0, true) >= 0)
                shattered++;
        }
        check(shattered > 60 && shattered < RuinLayout.lowerWalls().length / 2);
        var parapet = new net.minecraft.core.BlockPos(0, 3, -22);
        check(RuinLayout.shockDelay(parapet, 0, 0, 0, false) < 0);
        check(RuinLayout.shockDelay(parapet, 0, 0, -16, false) >= 0);
        check(RuinLayout.shockDelay(parapet, 0, 0, 0, true) > RuinLayout.shockDelay(parapet.below(), 0, 0, 0, true));
        var slide = new net.minecraft.world.phys.Vec3(20, 4, 0);
        var zero = net.minecraft.world.phys.Vec3.ZERO;
        check(PursuitPath.fallTarget(slide, zero, 0, Flight.ASCENDED).equals(slide));
        for (float scale : new float[] {Flight.STANDARD, Flight.ASCENDED}) {
            check(Math.abs(PursuitPath.fallTarget(slide.add(0, 26, 0), zero, 0, scale).x - 5.5 * scale) < .001);
            check(Math.abs(PursuitPath.fallTarget(zero, zero, 0, scale).horizontalDistance() - 5.5 * scale) < .001);
            var tower = zero.add(-9.79, 27, 8.09);
            var west = zero.add(-19, 0, 0);
            var spot = PursuitPath.courtLanding(tower, zero, west, scale,
                    p -> Math.abs(p.x) < 7.5 && Math.abs(p.z) < 7.5);
            check(spot != null && spot.y == 0 && spot.x < 0 && spot.z > 0);
            check(spot.distanceTo(west) > scale * 5.5 && spot.distanceTo(tower.horizontal()) < 6);
            check(PursuitPath.courtLanding(spot, zero, west, scale, p -> true).distanceTo(spot) < .001);
            check(PursuitPath.courtLanding(tower, zero, west, scale, p -> false) == null);
            var near = PursuitPath.courtLanding(tower, zero, spot, scale, p -> p.lengthSqr() < 64);
            check(near.distanceTo(spot) >= scale * 5.5);
        }
        check(PursuitPath.clawVault(2) == 0 && PursuitPath.clawVault(22) == 0);
        check(PursuitPath.clawVault(12) > 10);
        for (int t = 2; t < 22; t++)
            check(Math.abs(PursuitPath.clawVault(t + 1) - PursuitPath.clawVault(t)) < 1.7);
        var perch = PursuitPath.duelLanding(new Vec3(22, 6, 0), zero, 1, 111);
        check(perch.y == 111.62 && perch.x == 3.8 && perch.z == 2.2);
        check(PursuitPath.duelLanding(zero, zero, -1, 111).x == 2.2);
        var rush = new net.minecraft.world.phys.Vec3(1.6, 0, 0);
        check(PursuitPath.brake(rush, rush.scale(-1), false, 1.4).x
                > PursuitPath.brake(rush, rush.scale(-1), false, 1.2).x);
        for (int tick = 0; tick <= CloudseaSanctum.RISE_END; tick++) {
            int remaining = RuinLayout.BATCH;
            while (cursor < cells.length && cells[cursor].tick() <= tick && remaining-- > 0)
                cursor++;
        }
        check(cursor == cells.length);
        // A player can run from the inner court to all eight tower interiors without jumping.
        var floor = new HashSet<net.minecraft.core.BlockPos>();
        for (var cell : cells) {
            var p = cell.offset();
            if (p.getY() == -1 && !used.contains(p.above().asLong()) && !used.contains(p.above(2).asLong()))
                floor.add(p);
        }
        var queue = new ArrayDeque<net.minecraft.core.BlockPos>();
        var origin = new net.minecraft.core.BlockPos(0, -1, -16);
        check(floor.remove(origin));
        queue.add(origin);
        while (!queue.isEmpty()) {
            var p = queue.removeFirst();
            for (var q : List.of(p.north(), p.south(), p.east(), p.west()))
                if (floor.remove(q))
                    queue.addLast(q);
        }
        for (int i = 0; i < 8; i++) {
            double a = i * Math.PI / 4, radius = CloudseaSanctum.radius(i);
            var foot = new net.minecraft.core.BlockPos((int) Math.round(-Math.sin(a) * radius), -1,
                    (int) Math.round(-Math.cos(a) * radius));
            if (floor.contains(foot))
                throw new AssertionError("unreachable tower " + i + " at " + foot);
            check(used.contains(foot.asLong()) && !used.contains(foot.above().asLong())
                    && !used.contains(foot.above(2).asLong()));
        }
        // Keep construction and collapse within their pre-walk budgets.
        check(cells.length <= 27_838 && RuinLayout.fracture().length <= 3_811);
        // A pair of clear lanes between successive seals, and the two exits of each lookout.
        check(RuinLayout.fragileWall(14, 1, 14) && !RuinLayout.fragileWall(14, -1, 14));
        for (int sx : new int[]{-1, 1})
            for (int sz : new int[]{-1, 1}) {
                for (int n = 5; n <= 15; n++) {
                    int outside = (int) Math.round(Math.sqrt(22*22 - n*n));
                    for (int lane = outside - 1; lane <= outside; lane++) {
                        for (var p : List.of(new BlockPos(n * sx, -1, lane * sz),
                                new BlockPos(lane * sx, -1, n * sz)))
                            if (!used.contains(p.asLong()) || used.contains(p.above().asLong())
                                    || used.contains(p.above(2).asLong()) || used.contains(p.above(3).asLong()))
                                throw new AssertionError("blocked inner walk " + p);
                    }
                }
                for (int n = 20; n <= 27; n++) {
                    for (var p : List.of(new BlockPos(20 * sx, -1, n * sz), new BlockPos(n * sx, -1, 20 * sz)))
                        if (!used.contains(p.asLong()) || used.contains(p.above().asLong()) || used.contains(p.above(2).asLong()))
                            throw new AssertionError("blocked tower exit " + p);
                }
                check(used.contains(BlockPos.asLong(17 * sx, 38, 47 * sz)));
            }
        check(RuinLayout.sealIndex(21, 0, 0) < 0 && RuinLayout.sealIndex(21, 1, 1) < 0);
        check(CombatMechanics.sealWindow(Move.DASH) && CombatMechanics.sealWindow(Move.LANCE));
        check(!CombatMechanics.sealWindow(Move.ECLIPSE) && !CombatMechanics.sealWindow(null));
        check(CloudseaSanctum.loadBearing(8, -2, -6, true));
        check(CloudseaSanctum.loadBearing(-6, -1, 7, false));
        check(!CloudseaSanctum.loadBearing(-6, -1, 7, true));
        check(CloudseaSanctum.loadBearing(0, -1, 10, true) && CloudseaSanctum.loadBearing(11, 0, 0, true));
        check(!CloudseaSanctum.loadBearing(16, -2, 16, true) && !CloudseaSanctum.loadBearing(0, 1, 0, false));
        check(CloudseaSanctum.turn(0, 1, 360).key().equals("nav.jixue.forward"));
        check(CloudseaSanctum.turn(1, 0, 0).key().equals("nav.jixue.left"));
        check(CloudseaSanctum.turn(-1, 0, 0).key().equals("nav.jixue.right"));
        check(CloudseaSanctum.turn(0, -1, 0).key().equals("nav.jixue.back"));
        check(CloudseaSanctum.turn(0, -1, -179).key().equals("nav.jixue.forward"));
        check(BambooGrove.course(0, 0) == 0 && BambooGrove.course(2, -2) == 0);
        check(BambooGrove.course(4, 0) == -1 && BambooGrove.course(7, 0) == -2);
        for (int n : new int[]{-11, 11}) {
            check(BambooGrove.course(n, 0) == -1 && BambooGrove.course(0, n) == -1);
            check(CloudseaSanctum.loadBearing(0, -3, n, true) && CloudseaSanctum.loadBearing(n, -4, 0, false));
        }
        check(CloudseaSanctum.floorY(63, 319) == -1 && CloudseaSanctum.floorY(64, 319) == 65);
        check(CloudseaSanctum.floorY(120, 319) == 121 && CloudseaSanctum.floorY(250, 319) == -1);
        int cueHi = Presentation.packCue(99, Presentation.EXECUTION);
        check(Presentation.cueSeq(cueHi) == 99 && Presentation.cueKind(cueHi) == Presentation.EXECUTION);

        // Sovereign Combat Difficulty: windup crispness, posture recovery, guard break, pierce floor, lead
        check(Battle.windupTicks(Move.TAIL, 1, false) == 45
                && Battle.windupTicks(Move.TAIL, 2, false) == 40
                && Battle.windupTicks(Move.TAIL, 3, false) == 35
                && Battle.windupTicks(Move.TAIL, 3, true) < 35);
        check(Battle.windupTicks(Move.DASH, 3, true) < Battle.windupTicks(Move.DASH, 3, false));
        for (int phase = 1; phase <= 3; phase++) {
            int delay = 64 - 8 * (phase - 1);
            for (boolean ascended : new boolean[]{false, true}) {
                int balance = 60;
                for (int tick = 0; tick < delay + 20; tick++) {
                    int before = balance;
                    balance = CombatMechanics.applyPostureDecay(before, tick, phase, ascended, false, false);
                    if (tick < delay && balance != before || before - balance > 3)
                        throw new AssertionError("Abrupt stance recovery at " + tick);
                }
                check(balance == 60 - CombatMechanics.postureDecayPerSecond(phase, ascended));
                check(CombatMechanics.applyPostureDecay(60, delay, phase, ascended, true, false) == 60);
                check(CombatMechanics.applyPostureDecay(60, delay, phase, ascended, false, true) == 60);
                check(CombatMechanics.applyPostureDecay(1, delay, phase, ascended, false, false) == 0);
            }
        }

        check(CombatMechanics.breaksPassiveShield(Move.ECLIPSE, 1, false)
                && CombatMechanics.breaksPassiveShield(Move.TAIL, 2, false)
                && !CombatMechanics.breaksPassiveShield(Move.TAIL, 1, false)
                && CombatMechanics.breaksPassiveShield(Move.DASH, 1, true)
                && !CombatMechanics.breaksPassiveShield(Move.DASH, 1, false));
        check(CombatMechanics.guardBreakCooldownTicks(Move.ECLIPSE, 3, true)
                > CombatMechanics.guardBreakCooldownTicks(Move.WAVE, 1, false));

        float p1Pierce = CombatMechanics.elementalPierceFloor(Move.THUNDER, 1, false, false);
        float p3AscPierce = CombatMechanics.elementalPierceFloor(Move.ECLIPSE, 3, true, false);
        float disruptedPierce = CombatMechanics.elementalPierceFloor(Move.ECLIPSE, 3, true, true);
        check(p3AscPierce > p1Pierce && Math.abs(disruptedPierce - p3AscPierce * 0.5F) < 1e-4F);
        check(CombatMechanics.leadTicks(Move.HAIL, 3, true) > CombatMechanics.leadTicks(Move.HAIL, 1, false)
                && CombatMechanics.leadTicks(Move.RING, 3, true) == 0.0);
        check(CombatMechanics.UPDRAFT_HEIGHT >= 15.0);
        shake.reset();
        shake.triggerCue(Presentation.DIVE_LOCK, 12.0);
        shake.advance(0.05);
        check(shake.sample(1.0, 1.0).fovDeltaDeg() < -0.2f);
        hud.reset();
        hud.triggerCue(Presentation.DIVE_LOCK, true, true);
        check(hud.vignetteAlpha >= 0.35 && hud.currentFlashAlpha() > 0.0);

        // Universal living-entity target priority scoring
        double sSheep = CombatMechanics.targetPriorityScore(100, false, false, false, 8F);
        double sZombie = CombatMechanics.targetPriorityScore(100, false, false, false, 20F);
        double sWarden = CombatMechanics.targetPriorityScore(100, false, false, false, 500F);
        double sPlayer = CombatMechanics.targetPriorityScore(100, false, false, true, 20F);
        double sAttacker = CombatMechanics.targetPriorityScore(144, false, true, false, 20F);
        double sQuarry = CombatMechanics.targetPriorityScore(121, true, false, false, 20F);
        check(sWarden < sZombie && sZombie < sSheep);
        check(sPlayer < sZombie && sAttacker < sZombie && sQuarry < sZombie);

        // VoxelDraw color shading and packing
        check(VoxelDraw.shadeRgb(0xFFFFFF, 0.5f) == 0x808080);
        check(VoxelDraw.shadeRgb(0x64C8FF, 1.0f) == 0x64C8FF);
        check((VoxelDraw.packArgb(0x5EE6F5, 0.0) >>> 24) == 0);
        check((VoxelDraw.packArgb(0x5EE6F5, 1.0) >>> 24) == 255);

        // FrostFloor O(R) analytical sector scanline parity (fine 0.25 and coarse 0.50 cells)
        double[] bounds = new double[2];
        for (double invCell : new double[] { 4.0, 2.0 }) {
            for (double[] spec : new double[][] {
                    { 1.5, Battle.FROST_REACH, Math.toRadians(Battle.FROST_EDGE) },
                    { 3.0, 15.0, Battle.SWEEP }
            }) {
                double rIn = spec[0], rOut = spec[1], half = spec[2];
                double cosLim = Math.cos(half);
                double rInS = rIn * invCell, rOutS = rOut * invCell;
                int lim = (int) Math.ceil(rOutS);
                for (int row = -lim; row <= lim; row++) {
                    double z = row + 0.5;
                    boolean hasSpan = FrostFloor.sectorRowBounds(z, rInS, rOutS, half, bounds);
                    for (int col = -lim; col <= lim; col++) {
                        double x = col + 0.5;
                        double d2 = x * x + z * z;
                        boolean brute = d2 >= rInS * rInS && d2 <= rOutS * rOutS && z >= Math.sqrt(d2) * cosLim;
                        boolean fast = hasSpan && Math.abs(x) >= bounds[0] - 1e-6 && Math.abs(x) <= bounds[1] + 1e-6;
                        // Ignore exact floating-point boundary epsilon
                        if (brute != fast) {
                            double angErr = Math.abs(z - Math.sqrt(d2) * cosLim);
                            double rErr = Math.min(Math.abs(Math.sqrt(d2) - rInS), Math.abs(Math.sqrt(d2) - rOutS));
                            check(angErr < 1e-4 || rErr < 1e-4);
                        }
                    }
                }
            }
        }

        // Iris shadow pass keeps the skull, limbs, train, tip and one strip submission.
        check(!IrisCompat.isShaderPackInUse() && !IrisCompat.isRenderingShadowPass());
        check(IrisCompat.shouldDrawPartInShadow(Flight.HEAD));
        check(!IrisCompat.shouldDrawPartInShadow(Flight.PEARL));
        check(!IrisCompat.shouldDrawPartInShadow(3));
        check(IrisCompat.shouldDrawPartInShadow(Flight.TRAIN) && IrisCompat.shouldDrawPartInShadow(Flight.TIP));
        for (int i = 0; i < Flight.LINKS; i++)
            check(IrisCompat.shouldDrawPartInShadow(Flight.segment[i]) == (i == 0));
        for (int i = 7; i < 23; i++)
            check(IrisCompat.shouldDrawPartInShadow(i));
    }

    private static void checkRiseScheduling(RuinLayout.Cell[] cells) {
        int originalTouches = 0, stagedTouches = 0;
        int period = RuinLayout.RISE_PERIOD;
        for (int x = 0; x < 16; x += 3)
            for (int z = 1; z < 16; z += 3) {
                var altar = new net.minecraft.core.BlockPos(x - 16, 111, z);
                var staged = RuinLayout.risePlan(altar, period);
                var remaining = new HashSet<>(java.util.Arrays.asList(cells));
                int prior = -1;
                for (var cell : staged) {
                    int tick = RuinLayout.riseTick(cell, altar, period);
                    var p = altar.offset(cell.offset());
                    int slot = (p.getX() >> 4) - (p.getZ() >> 4);
                    if (RuinLayout.riseTick(cell, altar, 4) != cell.tick() + ((slot - cell.tick()) & 3))
                        throw new AssertionError("Saved rise cursor shifted");
                    if (tick < prior || tick < cell.tick() || tick >= cell.tick() + period || !remaining.remove(cell))
                        throw new AssertionError("Bad rise order " + cell);
                    prior = tick;
                }
                check(remaining.isEmpty());
                originalTouches += sectionTouches(altar, RuinLayout.risePlan(altar, 4), 4);
                stagedTouches += sectionTouches(altar, staged, period);
            }
        check(stagedTouches * 3 < originalTouches * 2);
    }

    private static int sectionTouches(net.minecraft.core.BlockPos altar, RuinLayout.Cell[] plan, int period) {
        int cursor = 0, touches = 0;
        var sections = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        for (int tick = 0; tick <= CloudseaSanctum.RISE_END; tick++) {
            sections.clear();
            for (int n = 0; n < RuinLayout.BATCH && cursor < plan.length; ++n) {
                var cell = plan[cursor];
                if (RuinLayout.riseTick(cell, altar, period) > tick)
                    break;
                sections.add(net.minecraft.core.SectionPos.asLong(altar.offset(cell.offset())));
                cursor++;
            }
            touches += sections.size();
        }
        check(cursor == plan.length);
        return touches;
    }

    private static void testPylonIndex() {
        var index = new ModBlocks.PylonIndex();
        var reference = java.util.concurrent.ConcurrentHashMap.<BlockPos>newKeySet();
        for (int i = -64; i <= 64; i++) {
            var pos = new BlockPos(i * 13, 80, i % 3 * 28);
            index.add(pos);
            reference.add(pos);
        }
        BlockPos edge = new BlockPos(-64, 80, 0);
        for (boolean insert : new boolean[] { false, true, false }) {
            if (insert) {
                index.add(edge);
                reference.add(edge);
            } else {
                index.remove(edge);
                reference.remove(edge);
            }
            for (double x : new double[] { -128.5, -128, -.5, 0, 63.5, 128 })
                for (double radius : new double[] { 4, 40, 56, 64, 130 }) {
                    Vec3 center = new Vec3(x, 80.5, .5);
                    var actual = new ArrayList<BlockPos>();
                    for (var pos : index.candidates(center, radius))
                        if (Vec3.atCenterOf(pos).distanceToSqr(center) <= radius * radius)
                            actual.add(pos);
                    var expected = new ArrayList<BlockPos>();
                    for (var pos : reference)
                        if (Vec3.atCenterOf(pos).distanceToSqr(center) <= radius * radius)
                            expected.add(pos);
                    check(actual.equals(expected));
                }
        }
    }

    private static void countersAndFaults() {
        testPylonIndex();
        AttackTest.run();
        check(Battle.inBiteLane(10, 0, 5, 2.75) && !Battle.inBiteLane(10, 0, 5, -2.76));
        check(Battle.inBiteLane(-6, 8, -3, 4) && !Battle.inBiteLane(-6, 8, 3, -4));
        check(!Battle.inBiteLane(0, 10, 0, 10.1) && !Battle.inBiteLane(0, 0, 0, 0));
        check(!Battle.exposed(Move.LANCE, 9.99) && Battle.exposed(Move.LANCE, 10));
        check(Battle.exposed(Move.LANCE, 18) && !Battle.exposed(Move.LANCE, 19));
        check(!Battle.breaksReturn(Move.DASH, 12, true, 7) && !Battle.breaksReturn(Move.LANCE, 11, false, 7));
        check(!Battle.breaksReturn(Move.LANCE, 12, true, 2.99F) && Battle.breaksReturn(Move.LANCE, 12, true, 3));
        check(Move.ECLIPSE.pulse(Battle.AFTERSHOCK) && Battle.AFTERSHOCK < Move.ECLIPSE.duration()
                && !Move.ECLIPSE.pulse(Battle.AFTERSHOCK - 1) && Battle.AFTERSHOCK - Battle.FAULT_WARNING >= 20);
        check(!Battle.faultHit(0, 2.49, 0) && Battle.faultHit(0, 2.5, 0) && Battle.faultHit(0, 14, 0));
        check(!Battle.faultHit(0, 14.01, 0) && !Battle.faultHit(1.16, 8, 0) && Battle.faultHit(1.15, 8, 0));
        check(!Battle.faultHit(0, 8, .65) && Battle.faultHit(0, 8, -1.17) && !Battle.faultHit(0, 8, -2.5));
        for (int i = 0; i < 6; i++) {
            double gap = Battle.ray(i, true);
            check(!Battle.faultHit(Math.sin(gap) * 5, Math.cos(gap) * 5, 0));
            for (int r = 3; r <= 9; r++)
                check(Battle.faultHit(DragonTerrain.fractureX(i, r), DragonTerrain.fractureZ(i, r), -.17));
        }
    }

    private static Move choose(Battle.Chain c, int phase, Move last, Move suggestion) {
        return c.next(duel(phase, 9, last), 2, suggestion, false, false, false, false, false, false);
    }

    private static void guardrails() {
        BossConfig defaults = new BossConfig();
        check(defaults.ruinDestruction && defaults.worldTerrainDestruction && !defaults.perPlayerLoot);
        check(defaults.hudHintLevel == BossConfig.HudHintLevel.FULL);
        check(defaults.scaledMaxHealth(BossConfig.BASE_HEALTH, 1, false) == 820);
        check(BossConfig.parse(defaults.serialize()).scaledMaxHealth(BossConfig.BASE_HEALTH, 1, true) == 1250);
        check(!BossConfig.parse("maxHitDamageRatio=.02").serialize().contains("maxHitDamageRatio"));
        check(BossConfig.parse("customHud=false").hudHintLevel == BossConfig.HudHintLevel.IMMERSIVE);
        check(BossConfig.parse("hudHintLevel=unknown").hudHintLevel == BossConfig.HudHintLevel.FULL);
        var cfg = BossConfig.parse("""
                customHud=false
                hudHintLevel=minimal
                maxHitDamageRatio=0.125
                worldTerrainDestruction=false
                perPlayerLoot=true
                """);
        var restored = BossConfig.parse(cfg.serialize());
        check(restored.hudHintLevel == BossConfig.HudHintLevel.MINIMAL);
        check(!restored.allowWorld(true) && restored.ruinDestruction && restored.perPlayerLoot);
        check(!defaults.allowWorld(false) && defaults.ruinDestruction);
        var ruins = BossConfig.parse("ruinDestruction=false");
        check(ruins.allowWorld(true) && !BossConfig.parse(ruins.serialize()).ruinDestruction);
        var loot = new DragonLoot();
        var first = UUID.randomUUID();
        loot.credit(first);
        loot.credit(first);
        check(!loot.personal(true));
        loot.credit(UUID.randomUUID());
        check(loot.personal(true) && !loot.personal(false));
        loot.reset();
        check(!loot.personal(true));
    }

    private static void tempo() {
        var c = new Battle.Chain();
        var stationary = duel(2, 9, null);
        var runner = new Battle.State(2, 60, 100, 12, 1, false, 45, 0, Move.FROST, false);
        check(stationary.openLane(true, false, false) && !stationary.openLane(false, false, false));
        check(!runner.openLane(true, false, false) && runner.openLane(true, false, true));
        check(!runner.openLane(true, true, true) && !duel(3, 22, null).openLane(true, false, true));
        for (int phase = 1; phase <= 3; phase++) {
            for (Move first : new Move[]{Move.FROST, Move.RING, Move.HAIL, Move.TAIL}) {
                c.reset();
                check(choose(c, phase, null, first) == first);
                c.finish(false, false, false, false, true);
                if (phase == 1 && (first == Move.TAIL || first == Move.HAIL)) {
                    check(!c.pending());
                    continue;
                }
                check(c.pending() && c.gap(false) == 2);
                Move second = choose(c, phase, first, null);
                check(c.step() == Battle.Link.PRESS && second != first && second.tier() <= phase);
                // One decision tick and a full tell, but no free 32-tick meal on an open lane.
                check(c.windup(true) >= 18 && 2 + 1 + c.windup(false) < 32);
                c.finish(true, false, true, false, true);
                check(!c.pending() && c.rest(true) >= 19);
            }
        }
        c.reset();
        choose(c, 2, null, Move.FROST);
        c.finish(false, false, false, false, true);
        c.next(runner, 2, null, false, false, false, false, true, false);
        check(c.step() == Battle.Link.OPEN);
        c.reset();
        choose(c, 3, null, Move.RING);
        c.finish(false, true, false, false, true);
        check(!c.pending() && c.rest(true) == 35);
        choose(c, 3, Move.RING, Move.WAVE);
        c.finish(false, false, false, false, true);
        check(!c.pending() && c.rest(true) == 23);
        c.reset();
        choose(c, 1, null, Move.TAIL);
        c.finish(false, false, false, false, false);
        check(Move.TAIL.duration() - 1 + c.rest(false) == 33);
        choose(c, 1, Move.TAIL, Move.RING);
        c.finish(false, false, false, false, false);
        check(c.gap(false) == 5);
    }

    private static void crownAndClaws() {
        check(CombatMechanics.exposedHorn(0, true) == 1 && CombatMechanics.exposedHorn(0, false) == 2);
        check(CombatMechanics.exposedHorn(1, true) == 2 && CombatMechanics.exposedHorn(2, false) == 1);
        check(CombatMechanics.exposedHorn(3, true) == 0 && CombatMechanics.exposedHorn(3, false) == 0);
        for (int mask = 0; mask <= 3; mask++) {
            int beats = 0;
            for (int t = 0; t < Move.THUNDER.duration(); t++)
                if (Move.THUNDER.pulse(t) && !CombatMechanics.missingBolt(mask, Move.THUNDER, t))
                    beats++;
            check(beats == (mask % 2 == 0 ? 3 : 2));
            check(!CombatMechanics.missingBolt(mask, Move.THUNDER, 30));
            check(!CombatMechanics.missingBolt(mask, Move.STAR, 15));
            check(Presentation.warningTicks(Move.THUNDER, 10, mask) == (mask % 2 == 0 ? 5 : 0));
            check(Presentation.warningTicks(Move.THUNDER, 21, mask) == 9);
            check(CombatMechanics.galeStrength(mask) == (mask < 2 ? 1.0 : .5));
        }
        for (int response = 0; response < 3; response++) {
            var c = new Battle.Chain();
            check(choose(c, 2, null, Move.WAVE) == Move.WAVE);
            c.finish(true, false, false, false, true);
            check(c.pending());
            Move end = c.next(duel(2, 9, Move.WAVE), 3, null, false, false, false,
                    response == 0, response == 1, response == 2);
            check(end == (response == 0 ? Move.THUNDER : response == 1 ? Move.TAIL : Move.DASH));
            check(c.step() == Battle.Link.HEAVY && c.windup(false) >= 30 && c.windup(true) >= 26);
            c.finish(true, false, false, false, true);
            check(!c.pending() && c.rest(true) >= 32);
        }
        for (int stop = 0; stop < 4; stop++) {
            var c = new Battle.Chain();
            choose(c, stop == 0 ? 1 : 3, null, Move.WAVE);
            c.finish(stop != 1, stop == 2, false, stop == 3, true);
            check(!c.pending() && c.rest(false) > 0);
        }
    }

    private static void chains() {
        DirectorTest.run();
        CombatSyncTest.run();
        guardrails();
        crownAndClaws();
        tempo();
        check(Battle.phase(.66F) == 2 && Battle.phase(Math.nextUp(.66F)) == 1);
        check(Battle.phase(.33F) == 3 && Battle.phase(Math.nextUp(.33F)) == 2);
        var c = new Battle.Chain();
        for (boolean escaped : new boolean[]{false, true}) {
            c.reset();
            check(choose(c, 2, null, Move.FROST) == Move.FROST && !c.pending());
            c.finish(true, false, true, false, false);
            check(c.pending() && c.gap(false) == 2 && c.rest(false) == 0);
            check(choose(c, 2, Move.FROST, Move.WAVE) == Move.HAIL);
            check(c.step() == Battle.Link.FENCE && c.windup(true) < c.windup(false));
            c.finish(false, false, true, escaped, false);
            check(choose(c, 2, Move.HAIL, null) == (escaped ? Move.DASH : Move.THUNDER));
            c.finish(true, false, true, false, false);
            check(!c.pending() && c.rest(true) > 0 && c.rest(true) < c.rest(false));
        }
        c.reset();
        choose(c, 2, null, Move.FROST);
        c.finish(false, false, true, false, false);
        check(!c.pending());
        choose(c, 2, Move.FROST, Move.TAIL);
        c.finish(true, true, true, false, false);
        check(!c.pending() && c.rest(true) == 35);
        c.reset();
        choose(c, 1, null, Move.TAIL);
        c.finish(true, false, true, false, false);
        check(choose(c, 1, Move.TAIL, null) == Move.WAVE && c.step() == Battle.Link.LANDING);
        c.reset();
        check(choose(c, 1, null, Move.DASH) == Move.DASH);
        c.finish(true, false, false, false, false);
        check(choose(c, 1, Move.DASH, null) == Move.TAIL);
        c.finish(true, false, false, false, false);
        check(!c.pending() && c.rest(false) > 0);
        for (int reason = 0; reason < 3; reason++) {
            c.reset();
            check(choose(c, 1, null, Move.DASH) == Move.DASH);
            c.finish(false, false, false, false, false);
            check(c.next(duel(1, 9, Move.DASH), 2, null, false, reason == 0, reason == 1, reason == 2,
                    false, false) == Move.HAIL);
        }
        c.reset();
        Move airborne = null;
        for (Move spell : new Move[] { Move.FROST, Move.HAIL, Move.RING }) {
            check(c.next(duel(1, 20, airborne), 3, spell, false, false, false, false, false, false) == spell);
            c.finish(false, false, false, false, false);
            airborne = spell;
        }
        check(c.next(duel(1, 20, airborne), 4, null, false, false, false, false, false, false) == Move.WAVE);
        check(c.step() == Battle.Link.OPEN && c.windup(false) == Move.WAVE.wind);
        c.reset();
        check(c.next(duel(2, 9, null), 1, null, false, true, false, false, false, false) == Move.DASH);
        c.finish(false, false, false, false, false);
        check(choose(c, 2, Move.DASH, null) == Move.LANCE);
        check(c.next(duel(3, 9, null), 2, null, true, false, false, false, false, false) == Move.STAR);
        c.finish(true, false, false, false, false);
        check(choose(c, 3, Move.STAR, null) == Move.PETAL);
        c.finish(false, false, false, false, false);
        check(choose(c, 3, Move.PETAL, null) == Move.ECLIPSE);
        c.finish(true, false, false, false, false);
        check(!c.pending() && c.rest(false) >= 40);
        check(c.next(duel(3, 8, null), 3, null, false, false, false, true, false, false) == Move.WAVE);
        check(c.challenge() == Move.ECLIPSE && c.windup(true) >= 42);
        c.finish(false, true, false, false, true);
        check(!c.pending() && c.rest(true) >= 32);
        c.reset();
        choose(c, 3, null, Move.PETAL);
        c.finish(true, false, false, false, false);
        check(c.pending());
        c.holdStorm();
        check(!c.pending());
        checkGateClearance();
        check(Battle.wardHealth(0, 820, false) == 820 * .14F && Battle.wardHealth(0, 820, true) == 0);
        check(Battle.wardHealth(0, 1250, false) == 175 && Battle.wardHealth(160, 1000, false) == 160);
        check(Battle.nextPhase(1, .1F) == 2 && Battle.nextPhase(2, .33F) == 3);
        check(Battle.nextPhase(1, .66F) == 2 && Battle.nextPhase(2, .34F) == 2);
        check(Battle.lastStand(.14F) && !Battle.lastStand(.141F));
        check(!CombatMechanics.braceForDuel(3, false, 34, 81.968F / 480));
        check(CombatMechanics.braceForDuel(3, false, 21, 40.568F / 480));
        check(CombatMechanics.braceForDuel(3, false, 1, .001F));
        check(!CombatMechanics.braceForDuel(3, false, 0, .08F));
        check(!CombatMechanics.braceForDuel(3, true, 68, .08F));
        check(!CombatMechanics.braceForDuel(2, false, 68, .08F));
        Move[] duel = {Move.DASH, Move.TAIL, Move.LANCE, Move.WAVE};
        for (int beat = 0; beat < 8; beat++) {
            check(c.duel(duel(3, 9, beat == 0 ? null : duel[(beat - 1) & 3]), beat) == duel[beat & 3]);
            check(c.windup(true) >= 18 && c.windup(true) <= 32 && c.step() == Battle.Link.DUEL);
            c.finish(true, false, false, false, true);
            check(!c.pending() && c.rest(true) == (beat % 4 == 0 ? 26 : 14));
        }
        c.reset();
        choose(c, 3, null, Move.STAR);
        c.finish(false, false, false, true, false);
        check(!c.pending());
        for (int phase = 1; phase <= 3; phase++) {
            c.reset();
            Move prev = null;
            int rams = 0;
            for (int i = 0; i < 24; i++) {
                Move m = c.next(duel(phase, 18, prev), i, null, false, false, false, false, false, false);
                check(m.tier() <= phase && m != prev);
                if (m == Move.DASH || m == Move.LANCE)
                    rams++;
                prev = m;
                c.finish(false, false, false, false, false);
            }
            check(rams * 5 <= 24);
        }
    }
}
