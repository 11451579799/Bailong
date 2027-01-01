package dev.jixue.combat;

import dev.jixue.combat.Battle.Move;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

final class PresentationTest {
    @Test
    void heavyAudioLeadsEachImpactOnceAndLeavesOrdinaryPassesQuiet() {
        for (Move move : Move.values()) {
            int cues = 0;
            for (int t = -80; t < move.duration(); t++)
                if (Presentation.heavyWarning(move, Battle.Link.OPEN, t))
                    cues++;
            assertTrue(cues == switch (move) {
            case WAVE -> 2;
            case ECLIPSE, SKYFALL -> 1;
            default -> 0;
            });
        }
        assertTrue(Presentation.heavyWarning(Move.WAVE, Battle.Link.DUEL, -12));
        assertTrue(Presentation.heavyWarning(Move.WAVE, Battle.Link.OPEN, Battle.SECOND_CLAW - 12));
        assertTrue(Presentation.heavyWarning(Move.ECLIPSE, Battle.Link.STORM, Battle.SLAM - 12));
        assertTrue(Presentation.heavyWarning(Move.SKYFALL, Battle.Link.OPEN, Battle.SKY_IMPACT - 12));
        assertTrue(Presentation.heavyWarning(Move.TAIL, Battle.Link.HEAVY, Battle.TAIL_IMPACT - 12));
        assertTrue(Presentation.heavyWarning(Move.DASH, Battle.Link.HEAVY, -12));
        assertTrue(Presentation.heavyWarning(Move.THUNDER, Battle.Link.HEAVY, -12));
    }

    @Test
    void sinewPullAndRecoil() {
        assertTrue(Presentation.sinewPull(0, 120) == 0 && Presentation.sinewPull(-2, 120) == 0);
        assertTrue(Presentation.sinewPull(9, 35) < 100 && Presentation.sinewPull(3.99, 120) < 100);
        assertTrue(Presentation.sinewPull(4, 36) == 100 && Presentation.sinewPull(7, 90) == 100);
        assertTrue(Presentation.sinewPull(2, 180) == 50 && Presentation.sinewPull(7, 18) == 50);
        int lastPull = 0;
        for (int tick = 0; tick <= Presentation.DRAW_TICKS; tick++) {
            int now = Presentation.sinewPull(6, tick);
            assertTrue(now >= lastPull && now - lastPull <= 5 && Presentation.sinewStage(now) == tick / 12);
            lastPull = now;
        }
        assertTrue(Presentation.sinewRecoil(0) == 0 && Presentation.sinewRecoil(Presentation.RECOIL_TICKS) == 1);
    }

    @Test
    void hudWidthAndCuePriority() {
        assertTrue(Presentation.hudWidth(427, 0) == 427 && Presentation.hudWidth(740, 160) == 740);
        assertTrue(Presentation.hudWidth(427, 160) == 267 && Presentation.hudWidth(320, 160) == 160);
        assertTrue(Presentation.hudWidth(560, 160) / 2 + 156 <= 560 - 160);
        int packed = Presentation.packCue(42, Presentation.SHATTER);
        assertTrue(Presentation.cueSeq(packed) == 42 && Presentation.cueKind(packed) == Presentation.SHATTER);
        assertTrue(Presentation.cuePriority(Presentation.DEATH) > Presentation.cuePriority(Presentation.EXECUTION));
        assertTrue(Presentation.cuePriority(Presentation.FALLING) > Presentation.cuePriority(Presentation.EXECUTION));
        assertTrue(Presentation.remnant(87, 88, .21) == 1 && Presentation.remnant(87, 88, .35) == 0);
        assertTrue(Presentation.remnant(0, 88, .63) == 1 && Presentation.remnant(0, 88, .85) == 0);
        assertTrue(Presentation.VICTORY_TICK > 160 && Presentation.VICTORY_TICK < Presentation.DEATH_TICKS - 40);
        assertTrue(Presentation.cyclone(-72) == 0 && Presentation.cyclone(0) == 1
                && Presentation.cyclone(Battle.SLAM) == 1 && Presentation.cyclone(Battle.SLAM + 30) == 0);
        int cueHi = Presentation.packCue(99, Presentation.EXECUTION);
        assertTrue(Presentation.cueSeq(cueHi) == 99 && Presentation.cueKind(cueHi) == Presentation.EXECUTION);
    }

    @Test
    void eclipseAndClawResponses() {
        assertTrue(Presentation.eclipseResponse(-14, 3.95, 0, 0) == Presentation.Response.OUT);
        assertTrue(Presentation.eclipseResponse(-14, 7, 0, 0) == Presentation.Response.GALE);
        assertTrue(Presentation.eclipseResponse(6, 5, 0, 0) == Presentation.Response.IN);
        assertTrue(Presentation.eclipseResponse(6, 9, 0, 0) == Presentation.Response.AWAY);
        assertTrue(Presentation.eclipseResponse(6, 11.3, 0, 0) == Presentation.Response.HOLD);
        assertTrue(Presentation.eclipseResponse(44, 0, 0, 0) == Presentation.Response.JUMP);
        assertTrue(Presentation.eclipseResponse(44, 11, 0, 0) == Presentation.Response.NONE);
        assertTrue(Presentation.eclipseResponse(48, 11, 0, 0) == Presentation.Response.BRACE);
        assertTrue(Presentation.eclipseResponse(58, 0, 0, 12) == Presentation.Response.JUMP);
        assertTrue(Presentation.eclipseResponse(69, 0, 0, 12) == Presentation.Response.STEP);
        assertTrue(Presentation.eclipseResponse(69, 0, 1, 12) == Presentation.Response.CLEAR);
        assertTrue(Presentation.eclipseResponse(76, 0, 0, 12) == Presentation.Response.NONE);
        assertTrue(!Battle.columnOpen(47.9) && Battle.columnOpen(48) && Battle.columnOpen(75.9) && !Battle.columnOpen(76));
        assertTrue(Presentation.eclipseResponse(23, 0, 0, 7, 1) == Presentation.Response.IN);
        assertTrue(Presentation.eclipseResponse(42, 0, 0, 7, 1) == Presentation.Response.SHELTER);
        assertTrue(Presentation.eclipseResponse(56, 0, 0, 2, 1) == Presentation.Response.RISE);
        assertTrue(Presentation.eclipseResponse(56, 0, 1, 3.25, 0) != Presentation.Response.RISE);
        assertTrue(Presentation.eclipseResponse(56, 0, 3, 0, 0) != Presentation.Response.RISE);
        assertTrue(Presentation.eclipseResponse(76, 0, 0, 7, 1) == Presentation.Response.NONE);
        assertTrue(Presentation.clawResponse(0, 10, 0) == Presentation.Response.BRACE);
        assertTrue(Presentation.clawResponse(7, 10, 0) == Presentation.Response.JUMP);
        assertTrue(Presentation.clawResponse(7, 10, .65) == Presentation.Response.NONE);
        assertTrue(Presentation.clawResponse(18, 1, 0) == Presentation.Response.JUMP);
        assertTrue(Presentation.clawResponse(22, 10, 0) == Presentation.Response.BRACE);
        assertTrue(Presentation.clawResponse(29, 10, 0) == Presentation.Response.JUMP);
        assertTrue(Presentation.clawResponse(39, 10, 0) == Presentation.Response.NONE);
        assertTrue(Presentation.clawResponse(20, 20, 0) == Presentation.Response.NONE);
    }

    @Test
    void iceOcclusionAndDissolve() {
        // Second claw passes a standing eye from the half-slab beside the altar.
        assertTrue(Presentation.iceScale(.20, -1.05, .22, .56, 1.17, .29) == 0);
        assertTrue(Presentation.iceScale(1.5, -1.05, 0, .56, 1.17, .29) < .15);
        assertTrue(Presentation.iceScale(3, -1.05, 0, .56, 1.17, .29) == 1);
        assertTrue(Presentation.iceScale(0, -5, 0, .56, 1.17, .29) == 1);
        assertTrue(Presentation.iceScale(0, 3, 0, .56, 1.17, .29) == 1);
        assertTrue(Presentation.iceScale(0, -1.05, 1.5, .56, 1.17, -.29)
                == Presentation.iceScale(1.5, -1.05, 0, .56, 1.17, .29));
        for (int k = 0; k < 6; k++) {
            assertTrue(Presentation.leader(-39 + k * 4, k) == 1 && Presentation.leader(-35 + k * 4, k) == 0);
            assertTrue(Presentation.leader(30, k) == 0);
        }
        for (int i = 0; i < 88; i++) {
            float prior = 1;
            for (int j = 0; j <= Presentation.DEATH_TICKS; j++) {
                float k = Presentation.remnant(i, 88, (double) j / Presentation.DEATH_TICKS);
                if (k < 0 || k > prior || prior - k > .08f)
                    fail("Death dissolve discontinuity at link " + i);
                prior = k;
            }
        }
        assertTrue(Presentation.cuePriority(Presentation.PYLON_SNARE) > Presentation.cuePriority(Presentation.SHATTER));
        assertTrue(Presentation.cuePriority(Presentation.SHATTER) > Presentation.cuePriority(Presentation.CRIT_HEAD));
        assertTrue(Presentation.distanceFalloff(0, 48) == 1.0 && Presentation.distanceFalloff(48, 48) == 0.0);
        assertTrue(Presentation.distanceFalloff(24, 48) > 0.4 && Presentation.distanceFalloff(24, 48) < 0.6);
    }

    @Test
    void cameraImpulseAndReset() {
        var shake = new Presentation.ShakeModel();
        assertTrue(!shake.active() && shake.sample(1, 1) == Presentation.ShakeModel.Sample.ZERO);
        shake.triggerCue(Presentation.SLAM_ECLIPSE, 6.0);
        assertTrue(shake.active());
        shake.advance(0.05);
        var active = shake.sample(1.0, 1.0);
        assertTrue(Math.abs(active.yawDeg()) + Math.abs(active.pitchDeg()) + Math.abs(active.rollDeg()) > 0.25f);
        assertTrue(active.fovDeltaDeg() > 0.3f);
        assertTrue(shake.sample(0, 1).fovDeltaDeg() == 0);
        var muted = shake.sample(0.0, 0.0);
        assertTrue(muted.yawDeg() == 0f && muted.pitchDeg() == 0f && muted.rollDeg() == 0f && muted.fovDeltaDeg() == 0f);
        for (int i = 0; i < 40; i++)
            shake.advance(0.1);
        var settled = shake.sample(1.0, 1.0);
        assertTrue(!shake.active() && settled == Presentation.ShakeModel.Sample.ZERO);
        assertTrue(settled.yawDeg() == 0f && settled.pitchDeg() == 0f && settled.rollDeg() == 0f
                && settled.fovDeltaDeg() == 0f);

        shake.triggerCue(Presentation.PARRY, 4.0);
        shake.advance(0.04);
        // Four render frames now own the complete punch. Never stack the old slow spring on top.
        assertTrue(Presentation.punch(Presentation.PARRY, 0) < -2 && shake.sample(1, 1).fovDeltaDeg() == 0);
        shake.reset();
        shake.triggerCue(Presentation.DIVE_LOCK, 12.0);
        shake.advance(0.05);
        assertTrue(shake.sample(1.0, 1.0).fovDeltaDeg() < -0.2f);
    }

    @Test
    void healthTrailAndCombatFeedback() {
        var hud = new Presentation.HudModel();
        hud.syncHealth(360, 360, 0.05);
        hud.syncHealth(300, 360, 0.05);
        assertTrue(hud.hpRatio < 0.85 && hud.trailRatio > 0.99 && Math.round(hud.comboDamage) == 60);
        // Trail holds briefly before smoothly catching up to live HP
        hud.syncHealth(300, 360, 0.20);
        assertTrue(hud.trailRatio > 0.99);
        for (int i = 0; i < 40; i++)
            hud.syncHealth(300, 360, 0.05);
        assertTrue(Math.abs(hud.trailRatio - hud.hpRatio) < 1e-4 && hud.comboDamage == 0.0);

        hud.syncStance(80, 0, 0.4);
        assertTrue(hud.smoothStance > 0.7 && hud.smoothStance <= 0.81);
        hud.triggerCue(Presentation.FALLING, true);
        hud.advanceEffects(.1, 3, false, false);
        assertTrue(hud.currentFlashAlpha() > 0 && hud.currentFlashAlpha() < .36 && !hud.bannerVictory);
        for (int i = 0; i < 12; i++)
            hud.advanceEffects(.1, 3, false, false);
        hud.triggerCue(Presentation.DEATH, true);
        hud.advanceEffects(0.5, 3, false, false);
        assertTrue(hud.bannerVictory && hud.bannerAlpha() > 0.8 && hud.bannerLineExpand() > 0.95);
        assertTrue(hud.currentFlashAlpha() == 0 && hud.bannerTitle.equals("hud.jixue.victory"));
        assertTrue(Presentation.REST_TICK < Presentation.VICTORY_TICK && Presentation.REST_TICK + 45 < Presentation.DEATH_TICKS);
        for (int i = 0; i < 50; i++)
            hud.advanceEffects(0.1, 3, false, false);
        assertTrue(hud.bannerAlpha() == 0.0 && hud.currentFlashAlpha() == 0.0);
        assertTrue(!hud.hasEffects());
        hud.triggerCue(Presentation.PYLON_SNARE, true);
        assertTrue(hud.hasEffects() && hud.bannerTitle.equals("hud.jixue.snare"));
        hud.reset();
        hud.syncHealth(120, 360, 0.05);
        assertTrue(!hud.hasEffects() && hud.comboDamage == 0 && hud.trailRatio == hud.hpRatio);
        hud.syncHealth(80, 240, 0.05);
        assertTrue(hud.comboDamage == 0 && hud.hitConfirmAlpha() == 0);
        // Crosshair hit-confirm flash lifecycle
        hud.triggerCue(Presentation.ORB_BREAK, true);
        assertTrue(hud.hitConfirmAlpha() > 0.9 && hud.hitConfirmMajor);
        hud.advanceEffects(0.4, 2, false, true);
        assertTrue(hud.hitConfirmAlpha() == 0.0);
        hud.reset();
        hud.triggerCue(Presentation.DIVE_LOCK, true, true);
        assertTrue(hud.vignetteAlpha >= 0.35 && hud.currentFlashAlpha() > 0.0);
    }

    @Test
    void offscreenThreats() {
        // Off-screen threat arrow: hidden in front, visible to the right/behind
        var front = Presentation.offscreenThreat(0, 0, 1, 1, 0, 0, 0, 1, 0, 0.2, 0.1, 10, true);
        assertTrue(!front.visible());
        var right = Presentation.offscreenThreat(0, 0, 1, 1, 0, 0, 0, 1, 0, 10, 0, 0, true);
        assertTrue(right.visible() && right.sx() > 0.95 && right.urgent());
        var behind = Presentation.offscreenThreat(0, 0, 1, 1, 0, 0, 0, 1, 0, 0, 0, -10, false);
        assertTrue(behind.visible() && !behind.urgent());
    }

    @Test
    void localWarningsFollowTheSweepAndLandingWave() {
        var jump = Presentation.Response.JUMP;
        // At the inner edge the attack must not prompt before a jump can last.
        assertTrue(Presentation.clawResponse(-9, .8, 0) == Presentation.Response.BRACE);
        assertTrue(Presentation.clawResponse(-8, .8, 0) == jump);
        for (int t = 1; t <= 20; t++) {
            double radius = Battle.wave(t);
            assertTrue(Presentation.clawResponse(t - 9, radius, 0) == jump);
            assertTrue(Presentation.clawResponse(t - 10, radius, 0) == Presentation.Response.BRACE);
        }
        var none = Presentation.Response.NONE;
        for (int t = Battle.TAIL_IMPACT; t <= Battle.TAIL_END; t++) {
            double radius = Battle.tailFront(t);
            assertTrue(Presentation.tailResponse(t - 6, radius, radius, 0) == jump);
            assertTrue(Presentation.tailResponse(t - 6, radius, -radius, 0) == none);
            assertTrue(Presentation.tailResponse(t - 6, radius, radius, .65) == none);
        }
        assertTrue(Presentation.skyfallResponse(0, Battle.SKY_CORE, 0) == Presentation.Response.EXIT);
        for (int age = 5; age <= 20; age++) {
            double r = Battle.wave(age);
            assertTrue(Presentation.skyfallResponse(Battle.SKY_IMPACT + age - 5, r, 0) == jump);
        }
        assertTrue(Presentation.skyfallResponse(Battle.SKY_IMPACT, 23, 0) == none);
        assertTrue(Presentation.skyfallResponse(Move.SKYFALL.duration(), 16, 0) == none);
    }

    @Test
    void warningTicksMatchDamagePulses() {
        assertTrue(Presentation.warningTicks(null, -2) == 0);
        assertTrue(Presentation.eclipseResponse(-45, 1, 0, 0) == Presentation.Response.NONE
                && Battle.eyeOpen(-45) && Presentation.eclipseResponse(-25, 9, 0, 0) == Presentation.Response.GALE);
        assertTrue(Presentation.clawResponse(-18, 3, 0) == Presentation.Response.NONE);
        for (Move move : Move.values()) {
            int lead = move.lead;
            assertTrue(lead >= 12 && lead <= move.wind && Presentation.warningTicks(move, -lead - 1) == 0
                    && Presentation.warningTicks(move, -lead) == lead);
            assertTrue(Presentation.warningTicks(move, -7) == 7 && !Presentation.evadeHint(move, -7).isBlank());
            for (int t = 0; t < move.duration(); t++) {
                for (int horns = 0; horns <= 3; horns++) {
                    int expected = 0;
                    int horizon = move == Move.HAIL ? 16 : 12;
                    for (int age = t + 1; age <= t + horizon && age < move.duration(); age++)
                        if (move.pulse(age) && !CombatMechanics.missingBolt(horns, move, age)) {
                            expected = age - t;
                            break;
                        }
                    if (Presentation.warningTicks(move, t, horns) != expected)
                        fail("Wrong warning: " + move + " at " + t + " horns=" + horns);
                }
            }
        }
        assertTrue(Telegraph.progress(Move.HAIL, Battle.HAIL_LOCK) == 0
                && Telegraph.progress(Move.HAIL, Battle.HAIL_REPEAT) == 1);
        assertTrue(Presentation.warningTicks(Move.HAIL, 1) == 16
                && Presentation.warningTicks(Move.HAIL, Battle.HAIL_REPEAT) == 0);
        assertTrue(!Presentation.evadeHint(Move.PETAL, -1).equals(Presentation.evadeHint(Move.PETAL, 1)));
    }
}
