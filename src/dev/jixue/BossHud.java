package dev.jixue;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.LerpingBossEvent;
import net.minecraft.client.gui.components.toasts.AdvancementToast;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Elden Ring / Black Myth inspired celestial Boss HUD:
 * - Delayed trailing gold damage bar + rolling burst damage readout
 * - Symmetrical center-outward stance/posture gauge with stagger countdown
 * - Subtle screen-edge storm vignette & parry/shatter rim flashes
 * - Ceremonial opening, phase-transition, and victory banners
 */
public final class BossHud {
    private static final List<WhiteDragon> DRAGONS = new ArrayList<>();
    private static final Presentation.HudModel MODEL = new Presentation.HudModel();

    private static WhiteDragon tracked;
    private static int lastCueSeq = -1;
    private static int activePhase = 1;
    private static int activeStance, activeStagger, activePosture, activeClock;
    private static Battle.Move activeMove;
    private static String warning;
    private static int warningTicks;
    private static Vec3 activeBossPos = Vec3.ZERO;
    private static boolean activeJade = true, activeAscended;
    private static boolean bossVisible, otherBars;
    private static int whooshCooldown;
    private static int toastWidth;
    private static long lastFrameNanos;

    static final HudElement ELEMENT = BossHud::render;

    private BossHud() {
    }

    static void init() {
        ClientEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof WhiteDragon d)
                DRAGONS.add(d);
        });
        ClientEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            if (entity instanceof WhiteDragon d)
                DRAGONS.remove(d);
        });
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register((mc, level) -> {
            DRAGONS.removeIf(d -> d.level() != level);
            reset();
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> {
            DRAGONS.clear();
            reset();
        });
    }

    static boolean tracks(WhiteDragon dragon) {
        return tracked == dragon;
    }

    private static void reset() {
        MODEL.reset();
        CameraImpulse.reset();
        BossAtmosphere.reset();
        tracked = null;
        lastCueSeq = -1;
        activePhase = 1;
        activeStance = activeStagger = activePosture = activeClock = 0;
        activeMove = null;
        activeBossPos = Vec3.ZERO;
        bossVisible = false;
        otherBars = false;
        toastWidth = 0;
        whooshCooldown = 0;
        lastFrameNanos = 0L;
    }

    public static boolean shouldSuppressVanillaBar(Collection<LerpingBossEvent> events) {
        // When several bars share the screen let vanilla lay them all out, including the dragon's.
        otherBars = events.size() > 1;
        if (!BossConfig.get().customHud || tracked == null || events.size() != 1)
            return false;
        String name = events.iterator().next().getName().getString();
        otherBars = !name.startsWith(WhiteDragon.STANDARD_PREFIX) && !name.startsWith(WhiteDragon.ASCENDED_PREFIX);
        return !otherBars;
    }

    static void tick(Minecraft mc) {
        if (mc.level == null || mc.player == null || mc.isPaused())
            return;
        if (whooshCooldown > 0)
            whooshCooldown--;
        // Advancement toasts share the top of the screen with the title, stagger cue and damage readout.
        if (tracked != null || !DRAGONS.isEmpty() || MODEL.hasEffects()) {
            var toast = mc.gui.toastManager().getToast(AdvancementToast.class, Toast.NO_TOKEN);
            toastWidth = toast == null ? 0 : toast.width();
        }
        WhiteDragon nearest = null;
        double bestD2 = 64.0 * 64.0;
        for (int i = 0; i < DRAGONS.size(); i++) {
            WhiteDragon d = DRAGONS.get(i);
            if (d.level() != mc.level || d.isRemoved())
                continue;
            double d2 = d.distanceToSqr(mc.player);
            if (d2 < bestD2 && (d.isAlive() || d.deathTime <= 22)) {
                bestD2 = d2;
                nearest = d;
            }
        }
        if (nearest == null) {
            bossVisible = false;
            tracked = null;
            lastCueSeq = -1;
            BossAtmosphere.tick(mc, null, 1, 999.0);
            return;
        }
        activeJade = JixueClient.isJadeActive();
        boolean changed = tracked != nearest;
        if (changed) {
            MODEL.reset();
            CameraImpulse.reset();
            whooshCooldown = 0;
            lastFrameNanos = 0L;
            tracked = nearest;
        }
        activeAscended = nearest.isAscended();
        int packed = nearest.cuePacked();
        int seq = Presentation.cueSeq(packed);
        int kind = Presentation.cueKind(packed);
        boolean arriving = kind == Presentation.DEATH
                || (kind == Presentation.OPENING && nearest.posture() == Flight.ROARING);
        if (seq > 0 && (changed ? arriving : seq != lastCueSeq)) {
            CameraImpulse.onCue(kind, nearest.position().add(nearest.cueOffset()));
            MODEL.triggerCue(kind, activeJade, activeAscended);
        }
        lastCueSeq = seq;
        bossVisible = nearest.isAlive();
        activeBossPos = nearest.getEyePosition();
        float health = nearest.getHealth(), maxHealth = nearest.getMaxHealth();
        activePhase = nearest.visualPhase();
        activeStance = nearest.stanceMeter();
        activeStagger = nearest.staggerTicks();
        activePosture = nearest.posture();
        activeMove = Battle.Move.fromCast(nearest.casting());
        activeClock = nearest.clock();
        warningTicks = Presentation.warningTicks(activeMove, activeClock, nearest.severedHorns());
        warning = warningTicks > 0 ? activeMove.title + " · " + Presentation.evadeHint(activeMove, activeClock) : null;
        MODEL.syncHealth(health, maxHealth, 0.05);
        MODEL.syncStance(activeStance, activeStagger, 0.05);
        double distance = Math.sqrt(bestD2);
        BossAtmosphere.tick(mc, nearest, activePhase, distance);

        // Shoulder-orbiting miniature pearl visual sparkle when carrying Sky Pearl
        if (mc.player.getMainHandItem().is(ModItems.SKY_PEARL) || mc.player.getOffhandItem().is(ModItems.SKY_PEARL)) {
            if (mc.player.tickCount % 3 == 0) {
                double ang = mc.player.tickCount * 0.25;
                Vec3 right = Vec3.directionFromRotation(0, mc.player.getYRot() + 90F).scale(0.85);
                Vec3 p = mc.player.getEyePosition().add(right).add(Math.cos(ang) * 0.22,
                        0.15 + Math.sin(ang * 1.4) * 0.14, Math.sin(ang) * 0.22);
                mc.level.addParticle(net.minecraft.core.particles.ParticleTypes.END_ROD, p.x, p.y, p.z, 0, 0.01, 0);
            }
        }
        // Close high-speed aerial dive / swoop aerodynamic camera buffeting
        Battle.Move move = activeMove;
        if (bossVisible && whooshCooldown == 0 && bestD2 < 14.5 * 14.5
                && (move == Battle.Move.DASH || move == Battle.Move.LANCE || move == Battle.Move.TAIL
                        || move == Battle.Move.WAVE || move == Battle.Move.ECLIPSE)
                && activeClock >= 0 && activeClock <= 16) {
            whooshCooldown = 14;
            double fall = Presentation.distanceFalloff(distance, 15.5);
            CameraImpulse.addDirect(0.78 * fall, 12.0, 5.6, 1.15 * fall, 1.05);
        }
    }

    private static int argb(int rgb, double alpha) {
        int a = (int) Math.round(Math.clamp(alpha, 0., 1.) * 255.);
        return (a << 24) | (rgb & 0xFFFFFF);
    }

    private static void render(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        if ((!bossVisible && !MODEL.hasEffects()) || mc.level == null || mc.player == null || mc.gui.hud.isHidden())
            return;
        long now = System.nanoTime();
        double dt = lastFrameNanos == 0L ? 0.016 : Math.clamp((now - lastFrameNanos) * 1e-9, 0.0, 0.10);
        lastFrameNanos = now;
        if (!mc.isPaused()) {
            MODEL.advanceEffects(dt, activePhase, activePosture == Flight.ROARING, bossVisible);
        }
        int w = g.guiWidth(), h = g.guiHeight();
        double effScale = mc.options.screenEffectScale().get();
        if (effScale > 0.01)
            drawAtmosphere(g, w, h, effScale, now * 1e-9);
        if (!BossConfig.get().customHud)
            return;
        int hudWidth = Presentation.hudWidth(w, toastWidth);
        if (bossVisible) {
            if (!otherBars)
                drawBossBar(g, mc.font, hudWidth, now * 1e-9);
            drawOffscreenThreat(g, mc, w, h, now * 1e-9);
        }
        if (MODEL.hitConfirmAlpha() > 0.01)
            drawCrosshairConfirm(g, w, h);
        if (MODEL.bannerAlpha() > 0.04)
            drawBanner(g, mc.font, hudWidth, h);
    }

    /** Crisp 4-corner Sekiro / Black Myth hit-confirm pip around the crosshair. */
    private static void drawCrosshairConfirm(GuiGraphicsExtractor g, int w, int h) {
        double alpha = MODEL.hitConfirmAlpha();
        int cx = w / 2, cy = h / 2;
        int gap = MODEL.hitConfirmMajor ? 6 : 5;
        int len = MODEL.hitConfirmMajor ? 4 : 3;
        int col = argb(MODEL.hitConfirmRgb, alpha * 0.92);
        for (int sx = -1; sx <= 1; sx += 2) {
            for (int sy = -1; sy <= 1; sy += 2) {
                int x0 = cx + sx * gap, y0 = cy + sy * gap;
                g.fill(Math.min(x0, x0 + sx * len), y0, Math.max(x0, x0 + sx * len) + 1, y0 + 1, col);
                g.fill(x0, Math.min(y0, y0 + sy * len), x0 + 1, Math.max(y0, y0 + sy * len) + 1, col);
            }
        }
    }

    /** Minimal peripheral chevron when an active aerial cast lies outside the player's front cone. */
    private static void drawOffscreenThreat(GuiGraphicsExtractor g, Minecraft mc, int w, int h, double sec) {
        Battle.Move move = activeMove;
        if (move == null)
            return;
        Camera cam = mc.gameRenderer.mainCamera();
        if (cam == null || !cam.isInitialized())
            return;
        var fwd = cam.forwardVector();
        var left = cam.leftVector();
        var up = cam.upVector();
        Vec3 to = activeBossPos.subtract(cam.position());
        boolean urgent = move == Battle.Move.DASH || move == Battle.Move.LANCE || move == Battle.Move.TAIL
                || move == Battle.Move.ECLIPSE;
        var arrow = Presentation.offscreenThreat(fwd.x(), fwd.y(), fwd.z(), -left.x(), -left.y(), -left.z(),
                up.x(), up.y(), up.z(), to.x, to.y, to.z, urgent);
        if (!arrow.visible())
            return;
        double rad = Math.min(w, h) * 0.25;
        int px = (int) Math.round(w * 0.5 + arrow.sx() * rad);
        int py = (int) Math.round(h * 0.5 + arrow.sy() * rad);
        double pulse = urgent ? 0.62 + 0.38 * Math.sin(sec * 14.0) : 0.68;
        int rgb = urgent ? 0xFFCE63 : 0x7CEBFF;
        int col = argb(rgb, pulse * 0.90);
        int core = argb(0xFFFFFF, pulse * 0.95);
        // Clean oriented 3-dot diamond chevron pointing toward the off-screen dragon
        int tipX = (int) Math.round(px + arrow.sx() * 4.0);
        int tipY = (int) Math.round(py + arrow.sy() * 4.0);
        double nx = -arrow.sy(), ny = arrow.sx();
        int wing1X = (int) Math.round(px - arrow.sx() * 2.5 + nx * 4.0);
        int wing1Y = (int) Math.round(py - arrow.sy() * 2.5 + ny * 4.0);
        int wing2X = (int) Math.round(px - arrow.sx() * 2.5 - nx * 4.0);
        int wing2Y = (int) Math.round(py - arrow.sy() * 2.5 - ny * 4.0);
        g.fill(tipX - 1, tipY - 1, tipX + 2, tipY + 2, core);
        g.fill(wing1X - 1, wing1Y - 1, wing1X + 1, wing1Y + 1, col);
        g.fill(wing2X - 1, wing2Y - 1, wing2X + 1, wing2Y + 1, col);
        g.fill(px - 1, py - 1, px + 1, py + 1, col);
    }

    private static void drawAtmosphere(GuiGraphicsExtractor g, int w, int h, double scale, double sec) {
        double vig = MODEL.vignetteAlpha * scale;
        if (vig > 0.005) {
            double breath = 0.86 + 0.14 * Math.sin(sec * (activePosture == Flight.ROARING ? 6.0 : 2.1));
            int rgb = activePhase == 3 ? 0x1D1136 : activePhase == 2 ? 0x0C2338 : 0x102C34;
            int edge = argb(rgb, vig * breath * 0.72);
            int clear = argb(rgb, 0.);
            int band = Math.max(22, h / 11);
            g.fillGradient(0, 0, w, band, edge, clear);
            g.fillGradient(0, h - band, w, h, clear, edge);
        }
        double flash = MODEL.currentFlashAlpha() * scale;
        if (flash > 0.005) {
            int edge = argb(MODEL.flashRgb, flash * 0.85);
            int clear = argb(MODEL.flashRgb, 0.);
            int band = Math.max(28, h / 9);
            g.fillGradient(0, 0, w, band, edge, clear);
            g.fillGradient(0, h - band, w, h, clear, edge);
            // Crisp slim side rim highlights
            int sideW = Math.max(10, w / 42);
            int sideCol = argb(MODEL.flashRgb, flash * 0.48);
            g.fill(0, 0, sideW, h, sideCol);
            g.fill(w - sideW, 0, w, h, sideCol);
        }
    }

    private static void drawBossBar(GuiGraphicsExtractor g, Font font, int screenW, double sec) {
        int barW = Math.min(252, screenW - 60);
        int barH = 6;
        int x = (screenW - barW) / 2;
        int y = 16;

        // Title & Phase Header (drawn cleanly in separate color segments so accent stays vivid)
        String phaseTitle = WhiteDragon.phaseTitle(activePhase);
        int accent = activeAscended ? 0xFFE6A4FF
                : activePhase == 3 ? 0xFFD8AEFF : activePhase == 2 ? 0xFF7CE0FF : activeJade ? 0xFF8EF7E6 : 0xFFC5B3FF;
        String namePart = activeAscended && barW >= 196 ? "天 劫 真 龙 · 霁 雪" : "霁 雪";
        String sepPart = "  ·  ";
        g.text(font, namePart, x, y - 11, activeAscended ? 0xFFFFE7A4 : 0xFFF5FAFF, true);

        // Combat state cue badge (right-aligned above bar, crisp & minimal)
        Battle.Move move = activeMove;
        String badge = null;
        int badgeColor = 0xFFFFDF8A;
        if (activeStagger > 0) {
            badge = "❖ 破势 · 攻眼";
            badgeColor = 0xFFFFE98A;
        } else if (Battle.exposed(move, activeClock)) {
            double pulse = 0.65 + 0.35 * Math.sin(sec * 16.0);
            badge = "✦ 逆鳞显露";
            badgeColor = argb(0xFFE06B, pulse);
        } else if (move == Battle.Move.ECLIPSE && activeClock < -10) {
            badge = "卷雪 · 蹲伏避风";
            badgeColor = 0xFF91E9FF;
        } else if (move == Battle.Move.ECLIPSE && activeClock >= Battle.FAULT_WARNING
                && activeClock < Battle.AFTERSHOCK) {
            badge = "⚡ 裂地回雷";
            badgeColor = 0xFF8EF4FF;
        } else if (warning != null) {
            badge = warning;
            if (font.width(namePart) + font.width(badge) + 4 > barW)
                badge = Presentation.evadeHint(move, activeClock);
            badgeColor = warningTicks <= 6 ? 0xFFFF9F80 : 0xFFFFE5A7;
        }
        int right = x + barW;
        if (badge != null) {
            right -= font.width(badge);
            g.text(font, badge, right, y - 11, badgeColor, true);
        }
        int sepX = x + font.width(namePart);
        int phaseX = sepX + font.width(sepPart);
        if (phaseX + font.width(phaseTitle) + 4 <= right) {
            g.text(font, sepPart, sepX, y - 11, 0xFF7B90A6, true);
            g.text(font, phaseTitle, phaseX, y - 11, accent, true);
        }

        // Frame & Obsidian Backing (subtle crimson-gold heartbeat pulse in Phase 3 final stand < 15% HP)
        boolean desperate = activePhase == 3 && MODEL.hpRatio < 0.16 && activeStagger == 0;
        int frameCol = activeStagger > 0 ? 0xFFF3D57C
                : desperate ? argb(0xE89CFF, 0.72 + 0.28 * Math.sin(sec * 8.0))
                        : activePhase == 3 ? 0xCC9D7BE0 : 0xCCA8BFC8;
        g.fill(x - 2, y - 2, x + barW + 2, y + barH + 2, 0xC8091018);
        g.outline(x - 1, y - 1, barW + 2, barH + 2, frameCol);
        // End-cap diamond finials (Eastern celestial framing)
        g.fill(x - 4, y + 2, x - 2, y + barH - 2, frameCol);
        g.fill(x + barW + 2, y + 2, x + barW + 4, y + barH - 2, frameCol);

        // Elden Ring Delayed Trailing Gold Damage Bar
        int trailW = (int) Math.round(barW * MODEL.trailRatio);
        int hpW = (int) Math.round(barW * MODEL.hpRatio);
        if (trailW > hpW) {
            g.fillGradient(x + hpW, y, x + trailW, y + barH, 0xFFF7E5A0, 0xFFD9AE54);
        }

        // Live Health Fill (Phase & Palette Reactive)
        if (hpW > 0) {
            int topCol, botCol;
            if (activePhase == 3) {
                topCol = 0xFFD39CFF;
                botCol = 0xFF6B39B8;
            } else if (activePhase == 2) {
                topCol = 0xFF6BD4FF;
                botCol = 0xFF235CB8;
            } else if (activeJade) {
                topCol = 0xFF83F2DF;
                botCol = 0xFF1F7C8C;
            } else {
                topCol = 0xFFC5B4FF;
                botCol = 0xFF5A4BA6;
            }
            g.fillGradient(x, y, x + hpW, y + barH, topCol, botCol);
            // Crisp top specular highlight
            g.fill(x, y, x + hpW, y + 1, 0x55FFFFFF);
        }

        // Phase Threshold Notches (66% and 33%)
        for (int i = 1; i <= 2; i++) {
            int nx = x + (int) Math.round(barW * (0.33 * i));
            g.fill(nx, y, nx + 1, y + barH, 0xBB0A111A);
            g.fill(nx, y - 1, nx + 1, y, 0xCCE8D28E);
        }

        // Rolling Combo Burst Damage Readout (Elden Ring style)
        if (MODEL.comboDamage >= 1.0 && MODEL.comboTimerSec > 0.) {
            double fade = Presentation.smooth(MODEL.comboTimerSec / 0.45);
            String dmg = "-" + Math.round(MODEL.comboDamage);
            g.text(font, dmg, x + barW + 7, y - 1, argb(0xFCE49A, fade), true);
        }

        // Symmetrical Stance / Posture Gauge (Sekiro / Black Myth style)
        int stanceW = Math.min(184, barW - 32);
        int sx = (screenW - stanceW) / 2;
        int sy = y + barH + 4;
        g.fill(sx - 1, sy - 1, sx + stanceW + 1, sy + 3, 0xB8080E16);
        int fillHalf = (int) Math.round((stanceW * 0.5) * MODEL.smoothStance);
        int mid = sx + stanceW / 2;
        if (fillHalf > 0) {
            boolean high = activeStagger > 0 || activeStance >= 75;
            double glow = high ? 0.80 + 0.20 * Math.sin(sec * 12.0) : 1.0;
            int stCol = activeStagger > 0 ? argb(0xFFF3A1, glow)
                    : MODEL.stanceFlashSec > 0. ? 0xFFFFF4BC
                            : activeStance >= 75 ? argb(0xFFDA68, glow) : 0xFFE2A84B;
            g.fill(mid - fillHalf, sy, mid + fillHalf, sy + 2, stCol);
        }
        // Center diamond tick on stance gauge
        g.fill(mid - 1, sy - 1, mid + 1, sy + 3, activeStagger > 0 ? 0xFFFFF6B8 : 0xCCD5E4EC);
    }

    private static void drawBanner(GuiGraphicsExtractor g, Font font, int screenW, int screenH) {
        double alpha = MODEL.bannerAlpha();
        double expand = MODEL.bannerLineExpand();
        int cx = screenW / 2;
        int cy = MODEL.bannerVictory ? screenH / 3 : Math.max(58, screenH / 5 + 8);

        if (MODEL.bannerVictory) {
            int bandH = 44;
            int bg = argb(0x05080F, alpha * 0.62);
            int clear = argb(0x05080F, 0.);
            g.fillGradient(0, cy - bandH, screenW, cy - 14, clear, bg);
            g.fill(0, cy - 14, screenW, cy + 20, bg);
            g.fillGradient(0, cy + 20, screenW, cy + bandH, bg, clear);
        }

        // Expanding center-outward calligraphic divider lines
        int maxHalf = MODEL.bannerVictory ? Math.min(180, screenW / 3) : Math.min(128, screenW / 4);
        int half = (int) Math.round(maxHalf * expand);
        double lineAlpha = alpha * Presentation.smooth((alpha - 0.04) / 0.14);
        int lineCol = argb(MODEL.bannerAccent, lineAlpha * 0.82);
        int tipCol = argb(0xFFFFFF, lineAlpha * 0.90);
        if (half > 2 && lineAlpha > 0.02) {
            g.fill(cx - half, cy - 12, cx + half, cy - 11, lineCol);
            g.fill(cx - half, cy + 12, cx + half, cy + 13, lineCol);
            // Center diamond accent
            g.fill(cx - 2, cy - 13, cx + 2, cy - 10, tipCol);
            g.fill(cx - 2, cy + 11, cx + 2, cy + 14, tipCol);
        }

        // Scaled Title
        int tw = font.width(MODEL.bannerTitle);
        float scale = Math.min(MODEL.bannerVictory ? 1.55f : 1.25f, (screenW - 12f) / Math.max(1, tw));
        int titleCol = argb(MODEL.bannerVictory ? 0xF8DC88 : 0xF4FAFF, alpha);
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(cx, cy - 4);
        pose.scale(scale, scale);
        g.text(font, MODEL.bannerTitle, -tw / 2, -4, titleCol, true);
        pose.popMatrix();

        // Poetic Subtitle
        if (MODEL.bannerSub != null && !MODEL.bannerSub.isEmpty()) {
            int subCol = argb(MODEL.bannerAccent, alpha * 0.92);
            g.centeredText(font, MODEL.bannerSub, cx, cy + 17, subCol);
        }
    }
}
