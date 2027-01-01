package dev.jixue.client;

import static dev.jixue.client.VoxelDraw.packArgb;

import dev.jixue.math.Easing;
import dev.jixue.combat.Battle;
import dev.jixue.combat.Presentation;
import dev.jixue.combat.StormBanks;
import dev.jixue.combat.Telegraph;
import dev.jixue.config.BossConfig.HudHintLevel;
import dev.jixue.config.BossConfig;
import dev.jixue.content.ModItems;
import dev.jixue.entity.DragonRemains;
import dev.jixue.entity.WhiteDragon;
import dev.jixue.flight.Descent;
import dev.jixue.flight.Flight;
import dev.jixue.world.ModBlocks;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.LerpingBossEvent;
import net.minecraft.client.gui.components.toasts.AdvancementToast;
import net.minecraft.client.gui.components.toasts.RecipeToast;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;

/**
 * Elden Ring / Black Myth inspired celestial Boss HUD:
 * - Delayed trailing gold damage bar + rolling burst damage readout
 * - Symmetrical center-outward stance/posture gauge with stagger countdown
 * - Subtle screen-edge storm vignette & parry/shatter rim flashes
 * - Ceremonial opening, phase-transition, and victory banners
 */
public final class BossHud {
    private static final List<WhiteDragon> DRAGONS = new ArrayList<>();
    private static final List<DragonRemains> REMAINS = new ArrayList<>();
    private static final List<DragonRemains> VISIBLE_BODIES = new ArrayList<>();
    private static final java.util.Comparator<DragonRemains> NEWEST = java.util.Comparator
            .comparingLong(DragonRemains::fallenAt).thenComparingInt(DragonRemains::getId).reversed();
    private static boolean sortBodies;
    private static DragonRemains offering;
    private static int offeredStage;
    private static Component instruction;
    private static String actionHint;
    private static final Presentation.HudModel MODEL = new Presentation.HudModel();

    private static WhiteDragon tracked;
    private static int lastCueSeq = -1;
    private static int activePhase = 1;
    private static int activeStance, activeStagger, activePosture, activeClock;
    private static Battle.Move activeMove;
    private static Presentation.Response response = Presentation.Response.NONE;
    private static String warning;
    private static int warningTicks;
    private static Vec3 activeBossPos = Vec3.ZERO;
    private static boolean activeJade = true, activeAscended;
    private static boolean bossVisible, otherBars;
    private static int whooshCooldown;
    private static int toastWidth;
    private static long lastFrameNanos;

    private BossHud() {
    }

    static void init(IEventBus bus) {
        bus.addListener((EntityJoinLevelEvent event) -> {
            if (!event.getLevel().isClientSide())
                return;
            var entity = event.getEntity();
            if (entity instanceof WhiteDragon d)
                DRAGONS.add(d);
            if (entity instanceof DragonRemains body) {
                REMAINS.add(body);
                sortBodies = true;
            }
        });
        bus.addListener((EntityLeaveLevelEvent event) -> {
            if (!event.getLevel().isClientSide())
                return;
            var entity = event.getEntity();
            if (entity instanceof WhiteDragon d)
                DRAGONS.remove(d);
            if (entity instanceof DragonRemains body)
                REMAINS.remove(body);
        });
        bus.addListener((LevelEvent.Load event) -> {
            var level = event.getLevel();
            if (!level.isClientSide())
                return;
            DRAGONS.removeIf(d -> d.level() != level);
            REMAINS.removeIf(body -> body.level() != level);
            reset();
        });
    }

    static void disconnect() {
        DRAGONS.clear();
        REMAINS.clear();
        reset();
    }

    static boolean tracks(WhiteDragon dragon) {
        return tracked == dragon;
    }

    private static void reset() {
        MODEL.reset();
        CameraImpulse.reset();
        VISIBLE_BODIES.clear();
        BossAtmosphere.reset();
        StormHorizon.reset();
        BossMusic.reset();
        tracked = null;
        offering = null;
        instruction = null;
        actionHint = null;
        lastCueSeq = -1;
        activePhase = 1;
        activeStance = activeStagger = activePosture = activeClock = 0;
        activeMove = null;
        response = Presentation.Response.NONE;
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
        if (tracked == null || events.size() != 1)
            return false;
        var contents = events.iterator().next().getName().getContents();
        otherBars = !(contents instanceof TranslatableContents key && (key.getKey().startsWith("bar.jixue.")
                || key.getKey().equals("combat.jixue.dragon")));
        return !otherBars;
    }

    static void tick(Minecraft mc) {
        if (mc.level == null || mc.player == null || mc.isPaused())
            return;
        CameraImpulse.tickRide();
        RainCourt.tick(mc, DRAGONS);
        BossMusic.tick(mc, DRAGONS, REMAINS);
        selectBodies(mc);
        trackOffering(mc);
        if (whooshCooldown > 0)
            whooshCooldown--;
        // Picking up debris can unlock a recipe during the dive. Give both
        // families of toasts room so they cannot cover the next jump prompt.
        if (tracked != null || !DRAGONS.isEmpty() || MODEL.hasEffects()) {
            var manager = mc.gui.toastManager();
            var advancement = manager.getToast(AdvancementToast.class, Toast.NO_TOKEN);
            var recipe = manager.getToast(RecipeToast.class, Toast.NO_TOKEN);
            toastWidth = Math.max(advancement == null ? 0 : advancement.width(), recipe == null ? 0 : recipe.width());
        }
        WhiteDragon nearest = null;
        double bestD2 = 84.0 * 84.0;
        for (int i = 0; i < DRAGONS.size(); i++) {
            WhiteDragon d = DRAGONS.get(i);
            if (d.level() != mc.level || d.isRemoved())
                continue;
            double d2 = d.distanceToSqr(mc.player);
            if (d2 < bestD2 && (d.isAlive() || d.deathTime < Presentation.DEATH_TICKS)) {
                bestD2 = d2;
                nearest = d;
            }
        }
        actionHint = BossConfig.get().hudHintLevel() == HudHintLevel.FULL && !mc.player.isSpectator() ? actionHint(mc, nearest) : null;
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
        bossVisible = nearest.isAlive() && (nearest.arrivalAge() < 0 || nearest.arrivalAge() >= Descent.ROAR);
        activeBossPos = nearest.getEyePosition();
        float health = nearest.getHealth(), maxHealth = nearest.getMaxHealth();
        activePhase = nearest.visualPhase();
        activeStance = nearest.stanceMeter();
        activeStagger = nearest.staggerTicks();
        activePosture = nearest.posture();
        if (nearest.isAlive() && nearest.canMount(mc.player))
            highlightSpine(mc, nearest);
        activeMove = Battle.Move.fromCast(nearest.casting());
        activeClock = nearest.clock();
        response = Presentation.Response.NONE;
        if (activeMove == Battle.Move.ECLIPSE && activeClock < Battle.AFTERSHOCK) {
            Vec3 delta = mc.player.position().subtract(nearest.castOrigin());
            if (activeClock < 24 && !nearest.sigils(0).isEmpty())
                delta = delta.subtract(nearest.sigils(0).getFirst());
            response = Presentation.eclipseResponse(activeClock, delta.x, delta.y, delta.z, nearest.cutChannels());
        } else if (activeMove == Battle.Move.WAVE || activeMove == Battle.Move.TAIL || activeMove == Battle.Move.SKYFALL) {
            Vec3 delta = mc.player.position().subtract(nearest.castOrigin());
            double radius = delta.horizontalDistance();
            if (activeMove == Battle.Move.TAIL)
                response = Presentation.tailResponse(activeClock, radius, delta.yRot((float) Math.toRadians(nearest.aim())).z, delta.y);
            else if (activeMove == Battle.Move.SKYFALL)
                response = Presentation.skyfallResponse(activeClock, radius, delta.y);
            else
                response = Presentation.clawResponse(activeClock, radius, delta.y);
        }
        warningTicks = Presentation.warningTicks(activeMove, activeClock, nearest.severedHorns());
        if (activeMove == Battle.Move.TAIL || activeMove == Battle.Move.SKYFALL)
            warningTicks = 0;
        if (activeMove == Battle.Move.THUNDER && StormBanks.quiet(nearest.cloudState(), activeClock))
            warningTicks = 0;
        // The player often looks up at the dragon. Only direct them across a boundary
        // when their feet are inside the footprint of the upcoming strike.
        if (warningTicks > 0 && (activeMove == Battle.Move.RING || activeMove == Battle.Move.PETAL
                || activeMove == Battle.Move.STAR)) {
            Vec3 delta = mc.player.position().subtract(nearest.castOrigin());
            if (activeMove == Battle.Move.STAR) {
                Vec3 local = delta.yRot((float) Math.toRadians(nearest.aim()));
                if (!Battle.crossing(local.x, local.z, activeClock >= 0))
                    response = Presentation.Response.SAFE;
            } else if (activeMove == Battle.Move.RING || !nearest.sigils(0).isEmpty()) {
                if (activeMove == Battle.Move.PETAL)
                    delta = delta.subtract(nearest.sigils(0).getFirst());
                response = Presentation.ringResponse(activeMove, activeClock, delta.horizontalDistance());
            }
        }
        warning = warningTicks > 0 ? local(activeMove.title) + " · " + local(Presentation.evadeHint(activeMove, activeClock)) : null;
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
                && (move != null && (move.lowPass() || move == Battle.Move.ECLIPSE))
                && activeClock >= 0 && activeClock <= 16) {
            whooshCooldown = 14;
            double fall = Presentation.distanceFalloff(distance, 15.5);
            CameraImpulse.addDirect(0.78 * fall, 12.0, 5.6, 1.15 * fall, 1.05);
        }
    }

    // Reserve the full silhouette for a live encounter or the last fall at
    // this site. A grip always brings that particular saved body into view.
    private static void selectBodies(Minecraft mc) {
        VISIBLE_BODIES.clear();
        if (REMAINS.isEmpty())
            return;
        if (sortBodies) {
            REMAINS.sort(NEWEST);
            sortBodies = false;
        }
        for (int i = 0; i < REMAINS.size(); i++) {
            DragonRemains r = REMAINS.get(i);
            boolean interacting = r.holder() >= 0 || r.released();
            if (interacting)
                VISIBLE_BODIES.add(r);
        }
        for (int i = 0; i < REMAINS.size(); i++) {
            DragonRemains r = REMAINS.get(i);
            r.passThrough = r.markerOnly = false;
            if (r.holder() >= 0 || r.released() || r.waiting())
                continue;
            for (int j = 0; j < DRAGONS.size(); j++) {
                WhiteDragon d = DRAGONS.get(j);
                if (d.isAlive() && !d.isRemoved() && (d.isEngaged() ? d.stormCenter().closerToCenterThan(r.position(), 64)
                        : d.distanceToSqr(r) < 64 * 64)) {
                    r.markerOnly = true;
                    break;
                }
            }
            for (int j = 0; j < VISIBLE_BODIES.size() && !r.markerOnly; j++)
                r.markerOnly = VISIBLE_BODIES.get(j).distanceToSqr(r) < 48 * 48;
            if (r.markerOnly)
                r.passThrough = !mc.player.getMainHandItem().isEmpty();
            else
                VISIBLE_BODIES.add(r);
        }
    }

    private static void trackOffering(Minecraft mc) {
        DragonRemains previous = offering;
        offering = null;
        instruction = null;
        if (REMAINS.isEmpty() || mc.player.isSpectator())
            return;
        int id = mc.player.getId();
        if (previous != null && previous.released() && previous.holder() == id && previous.pull() == 100)
            CameraImpulse.addDirect(.70, 14, 6.5, 1.55, .62);
        for (int i = 0; i < REMAINS.size(); i++) {
            DragonRemains r = REMAINS.get(i);
            if (r.holder() == id && !r.released() && !r.isRemoved()) {
                offering = r;
                break;
            }
        }
        if (offering == null && mc.hitResult instanceof EntityHitResult hit
                && hit.getEntity() instanceof DragonRemains r && r.isPickable())
            offering = r;
        if (offering == null)
            return;
        int holder = offering.holder();
        if (holder == id) {
            int pull = offering.pull();
            if (offering != previous)
                offeredStage = 0;
            int stage = Presentation.sinewStage(pull);
            if (stage > offeredStage) {
                offeredStage = stage;
                CameraImpulse.addDirect(.23, 11, 8.5, -.54, .36);
            }
            instruction = Component.translatable(pull < 0 ? "tip.jixue.sinew.bow" : "tip.jixue.sinew.draw", Math.abs(pull));
        } else {
            offeredStage = 0;
            String key = holder >= 0 ? "busy" : mc.player.getMainHandItem().isEmpty() ? "grip" : "empty";
            instruction = Component.translatable("tip.jixue.sinew." + key);
        }
    }

    // Only the server's current eligible rider sees the moving route.
    // Use solved joints so the glints bank with the neck through the turn.
    private static void highlightSpine(Minecraft mc, WhiteDragon dragon) {
        Flight flight = dragon.flight;
        if (flight == null || !flight.hasPose() || dragon.tickCount % 2 != 0)
            return;
        Vec3 root = flight.solvedOrigin();
        int slot = 9 - (dragon.tickCount / 2 % 8);
        Vec3 p = flight.partCenter(root, slot);
        double rise = (.55 * Flight.PART_SPECS[slot].height() + .28) * dragon.bodyScale();
        mc.level.addParticle(ParticleTypes.GLOW, p.x, p.y + rise, p.z, 0, .02, 0);
        Vec3 nape = flight.partCenter(root, 2).add(0, 1.65 * dragon.bodyScale(), 0);
        double a = dragon.tickCount * .37;
        mc.level.addParticle(ParticleTypes.WAX_ON, nape.x + Math.cos(a) * .75, nape.y,
                nape.z + Math.sin(a) * .75, 0, .03, 0);
        if (dragon.warded() && dragon.reverseScale())
            mc.level.addParticle(ParticleTypes.END_ROD, nape.x, nape.y, nape.z, 0, .035, 0);
    }

    private static String actionHint(Minecraft mc, WhiteDragon dragon) {
        if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK) {
            var pos = hit.getBlockPos();
            var state = mc.level.getBlockState(pos);
            if (state.is(ModBlocks.FROST_ALTAR) && state.getValue(ModBlocks.BLESSED) && mc.player.getMainHandItem().isEmpty())
                return local("hud.jixue.pray");
            if (state.is(ModBlocks.RUIN_SEAL)
                    && dragon != null && dragon.isEngaged() && !dragon.inRite())
                return local(dragon.sealReady() ? "combat.jixue.interrupt" : "combat.jixue.seal");
            if (state.is(ModBlocks.STORM_PYLON)) {
                if (dragon == null || !dragon.isAlive()) {
                    for (var dir : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                        var altar = mc.level.getBlockState(pos.relative(dir, 11).below());
                        if (altar.is(ModBlocks.FROST_ALTAR) && altar.getValue(ModBlocks.LIT))
                            return local("hud.jixue.lure");
                    }
                    return null;
                }
                boolean charged = state.getValue(ModBlocks.LIT);
                if (Battle.Move.fromCast(dragon.casting()) == Battle.Move.ECLIPSE) {
                    if (!Battle.eyeOpen(dragon.clock()))
                        return null;
                    return charged ? local("hud.jixue.ground") : local("hud.jixue.empty");
                }
                if (charged && !dragon.inRite() && !mc.player.isShiftKeyDown()) {
                    if (!dragon.canMount(mc.player))
                        return dragon.canMount() ? local("hud.jixue.priority")
                                : dragon.lastStand() ? null : local("hud.jixue.wait_opening");
                    return dragon.canVault() && dragon.getY() >= mc.player.getY() + 6
                            ? local("hud.jixue.vault") : local("hud.jixue.mount");
                }
                if (dragon.hasCall())
                    return local("hud.jixue.sidestep");
                if (dragon.canCall())
                    return local(charged ? "hud.jixue.crouch" : "hud.jixue.lure");
                return null;
            }
        }
        if (dragon != null && dragon.isAlive() && dragon.isEngaged() && !dragon.lastStand()
                && dragon.visualPhase() >= 2 && mc.player.getXRot() < -19 && mc.player.distanceToSqr(dragon) < 58 * 58
                && (mc.player.isHolding(net.minecraft.world.item.Items.BOW)
                        || mc.player.isHolding(net.minecraft.world.item.Items.CROSSBOW))) {
            boolean eclipse = Battle.Move.fromCast(dragon.casting()) == Battle.Move.ECLIPSE;
            var sky = StormBanks.Sky.at(mc.level.getGameTime(), eclipse, dragon.clock());
            Vec3 origin = Vec3.atCenterOf(dragon.stormCenter());
            if (eclipse)
                origin = origin.lerp(dragon.castOrigin(), sky.storm());
            Vec3 eye = mc.player.getEyePosition().subtract(origin);
            if (sky.hitTile(eye, eye.add(mc.player.getLookAngle().scale(115)), dragon.cloudState(),
                    eclipse ? dragon.cutChannels() : 0) >= 0)
                return eclipse && Battle.eyeOpen(dragon.clock()) ? local("hud.jixue.cloud")
                        : StormBanks.stored(dragon.cloudState()) == 2 ? local("hud.jixue.stored") : local("hud.jixue.store");
        }
        if (dragon == null || !dragon.isAlive() || !dragon.canCall() || dragon.staggerTicks() > 0
                || !mc.player.isShiftKeyDown() || !mc.player.onGround() || mc.player.isUsingItem())
            return null;
        Vec3 delta = dragon.getEyePosition().subtract(mc.player.getEyePosition());
        return delta.y >= 7 && delta.lengthSqr() <= 52 * 52 && mc.player.getLookAngle().dot(delta.normalize()) >= .935
                && mc.player.hasLineOfSight(dragon) ? local("hud.jixue.call") : null;
    }

    private static void drawOffering(GuiGraphicsExtractor g, Minecraft mc) {
        int w = g.guiWidth(), h = g.guiHeight();
        int cx = w / 2, y = h / 2 + 21;
        int tw = mc.font.width(instruction);
        int half = Math.max(59, tw / 2 + 8);
        int pull = offering.pull(), color = pull < 0 ? 0xFF92EFE8 : 0xFFFFD580;
        boolean active = offering.holder() == mc.player.getId();
        g.fill(cx - half, y - 4, cx + half, y + (active ? 16 : 12), 0xDB0C1924);
        g.fill(cx - half, y - 4, cx - half + 1, y + 12, color);
        g.fill(cx + half - 1, y - 4, cx + half, y + 12, color);
        g.text(mc.font, instruction, cx - tw / 2, y, color, true);
        if (active) {
            int left = cx - half + 5, span = 2 * half - 10;
            g.fill(left, y + 11, left + span, y + 13, 0xFF455463);
            g.fill(left, y + 11, left + span * Math.abs(pull) / 100, y + 13, color);
            for (int i = 1; i <= 2; i++) {
                int x = left + span * i / 3;
                int ink = Presentation.sinewStage(Math.abs(pull)) >= i ? 0xFFFFFEF0 : 0xFF142433;
                g.fill(x - 1, y + 10, x + 1, y + 14, ink);
            }
        }
    }

    static void render(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.gui.hud.isHidden())
            return;
        if (instruction != null && BossConfig.get().hudHintLevel() == HudHintLevel.FULL)
            drawOffering(g, mc);
        else if (actionHint != null && BossConfig.get().hudHintLevel() == HudHintLevel.FULL) {
            int cx = g.guiWidth() / 2, y = g.guiHeight() / 2 + 17, span = mc.font.width(actionHint);
            g.fill(cx - span / 2 - 5, y - 3, cx + span / 2 + 5, y + 11, 0xC50C1924);
            g.text(mc.font, actionHint, cx - span / 2, y, 0xFFFFDC8A, true);
        }
        if (!bossVisible && !MODEL.hasEffects())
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
        HudHintLevel mode = BossConfig.get().hudHintLevel();
        if (mode != HudHintLevel.FULL) {
            if (bossVisible && !otherBars)
                drawCompact(g, mc.font, Presentation.hudWidth(w, toastWidth), mode == HudHintLevel.MINIMAL);
            if (mode == HudHintLevel.MINIMAL && bossVisible) {
                drawOffscreenThreat(g, mc, w, h, now * 1e-9);
                if (MODEL.hitConfirmAlpha() > .01)
                    drawCrosshairConfirm(g, w, h);
            }
            return;
        }
        int hudWidth = Presentation.hudWidth(w, toastWidth);
        if (bossVisible) {
            if (!otherBars) {
                int entry = tracked.arrivalAge();
                if (entry >= Descent.ROAR && entry < Descent.ROAR + 14) {
                    float x = (float)Descent.ramp(entry + mc.getDeltaTracker().getGameTimeDeltaPartialTick(false), Descent.ROAR, Descent.ROAR + 14);
                    g.pose().pushMatrix();
                    g.pose().translate(hudWidth * (1-x) * .5f, 0);
                    g.pose().scale(Math.max(.001f, x), 1);
                    drawBossBar(g, mc.font, hudWidth, now * 1e-9);
                    g.pose().popMatrix();
                } else
                    drawBossBar(g, mc.font, hudWidth, now * 1e-9);
            }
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
        int col = packArgb(MODEL.hitConfirmRgb, alpha * 0.92);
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
        if (move == null || activeClock >= move.duration()
                || move != Battle.Move.ECLIPSE && activeClock < -move.lead)
            return;
        Camera cam = mc.gameRenderer.mainCamera();
        if (cam == null || !cam.isInitialized())
            return;
        var fwd = cam.forwardVector();
        var left = cam.leftVector();
        var up = cam.upVector();
        Vec3 to = activeBossPos.subtract(cam.position());
        boolean urgent = Battle.isRush(move) || move == Battle.Move.TAIL
                || move == Battle.Move.SKYFALL || move == Battle.Move.REBOUND || move == Battle.Move.ECLIPSE;
        var arrow = Presentation.offscreenThreat(fwd.x(), fwd.y(), fwd.z(), -left.x(), -left.y(), -left.z(),
                up.x(), up.y(), up.z(), to.x, to.y, to.z, urgent);
        if (!arrow.visible())
            return;
        double rad = Math.min(w, h) * 0.25;
        int px = (int) Math.round(w * 0.5 + arrow.sx() * rad);
        int py = (int) Math.round(h * 0.5 + arrow.sy() * rad);
        double pulse = urgent ? 0.62 + 0.38 * Math.sin(sec * 14.0) : 0.68;
        int rgb = urgent ? 0xFFCE63 : 0x7CEBFF;
        int col = packArgb(rgb, pulse * 0.90);
        int core = packArgb(0xFFFFFF, pulse * 0.95);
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
        if (CameraImpulse.edge > .01) {
            int bright = packArgb(CameraImpulse.edgeColor, CameraImpulse.edge);
            int fade = packArgb(CameraImpulse.edgeColor, 0);
            g.fillGradient(0, 0, w, h / 7, bright, fade);
            g.fillGradient(0, h - h / 7, w, h, fade, bright);
            for (int i = 0; i < 7; i++) {
                int ink = packArgb(CameraImpulse.edgeColor, CameraImpulse.edge * (7 - i) / 10);
                g.fill(i * 2, 0, i * 2 + 2, h, ink);
                g.fill(w - i * 2 - 2, 0, w - i * 2, h, ink);
            }
        }
        double vig = MODEL.vignetteAlpha * scale;
        if (vig > 0.005) {
            double breath = 0.86 + 0.14 * Math.sin(sec * (activePosture == Flight.ROARING ? 6.0 : 2.1));
            int rgb = activePhase == 3 ? 0x1D1136 : activePhase == 2 ? 0x0C2338 : 0x102C34;
            int edge = packArgb(rgb, vig * breath * 0.72);
            int clear = packArgb(rgb, 0.);
            int band = Math.max(22, h / 11);
            g.fillGradient(0, 0, w, band, edge, clear);
            g.fillGradient(0, h - band, w, h, clear, edge);
        }
        double flash = MODEL.currentFlashAlpha() * scale;
        if (flash > 0.005) {
            int edge = packArgb(MODEL.flashRgb, flash * 0.85);
            int clear = packArgb(MODEL.flashRgb, 0.);
            int band = Math.max(28, h / 9);
            g.fillGradient(0, 0, w, band, edge, clear);
            g.fillGradient(0, h - band, w, h, clear, edge);
            // Crisp slim side rim highlights
            int sideW = Math.max(10, w / 42);
            int sideCol = packArgb(MODEL.flashRgb, flash * 0.48);
            g.fill(0, 0, sideW, h, sideCol);
            g.fill(w - sideW, 0, w, h, sideCol);
        }
    }

    private static void drawCompact(GuiGraphicsExtractor g, Font font, int width, boolean symbols) {
        int span = Math.max(32, Math.min(204, width - 56)), x = (width - span) / 2;
        int y = 7, h = symbols ? 4 : 2;
        g.fill(x, y, x + span, y + h + 2, 0xB408121B);
        g.fill(x, y, x + (int) (span * MODEL.hpRatio), y + h, activeAscended ? 0xFFD2A4FF : 0xFF8BE8F8);
        g.fill(x, y + h + 1, x + (int) (span * MODEL.smoothStance), y + h + 2, 0xFFFFDA80);
        if (!symbols)
            return;
        boolean counter = activeStagger > 0 || activePosture == 1 || Battle.exposed(activeMove, activeClock);
        String icon = counter ? "✦" : switch (response) {
            case JUMP, BRACE, RISE -> "↑";
            case CENTRE, IN -> "→←";
            case AWAY, OUT, OUTSIDE, EXIT -> "←→";
            case GALE -> "↓";
            case STEP -> "↔";
            case SHELTER, SAFE, HOLD -> "◇";
            default -> warning != null ? "!" : "";
        };
        g.text(font, icon, x + span + 4, y - 1, threatColor(counter), true);
        g.text(font, "◆".repeat(Math.clamp(activePhase, 1, 3)), x - 23, y - 1, 0xFFAEDDE9, true);
    }

    private static int threatColor(boolean counter) {
        if (activeMove == null)
            return 0xFF8CF6D8;
        return switch (Telegraph.of(activeMove, activePhase, activeAscended, activeClock, counter || response == Presentation.Response.SAFE
                || response == Presentation.Response.SHELTER || response == Presentation.Response.HOLD)) {
            case ICE -> 0xFF90E6FF;
            case SOLAR_GOLD -> 0xFFFFCA59;
            case JADE -> 0xFF8CF6D8;
        };
    }

    // Keep one layout per header slot. Component refreshes visual order on language changes.
    private static final class Label {
        private String value;
        private Component text;

        Component of(String next) {
            if (!next.equals(value)) {
                value = next;
                text = Component.literal(next);
            }
            return text;
        }
    }

    private static final Label NAME = new Label(), PHASE = new Label(), BADGE = new Label();
    private static final Component SEPARATOR = Component.literal("  ·  ");

    private static String local(String key) {
        return net.minecraft.locale.Language.getInstance().getOrDefault(key);
    }

    private static void drawBossBar(GuiGraphicsExtractor g, Font font, int screenW, double sec) {
        int barW = Math.min(252, screenW - 60);
        int barH = 6;
        int x = (screenW - barW) / 2;
        int y = 16;

        // Title & Phase Header (drawn cleanly in separate color segments so accent stays vivid)
        boolean duel = tracked != null && tracked.lastStand();
        boolean ward = tracked != null && tracked.warded();
        String phaseTitle = local(duel ? "hud.jixue.duel" : ward
                ? "hud.jixue.ward" : WhiteDragon.phaseTitle(activePhase));
        int accent = duel ? 0xFFFFDB87 : activeAscended ? 0xFFE6A4FF
                : activePhase == 3 ? 0xFFD8AEFF : activePhase == 2 ? 0xFF7CE0FF : activeJade ? 0xFF8EF7E6 : 0xFFC5B3FF;
        String namePart = activeAscended && barW >= 196 ? local("hud.jixue.ascended") : local("hud.jixue.name");
        int nameWidth = font.width(namePart);
        g.text(font, NAME.of(namePart), x, y - 11, activeAscended ? 0xFFFFE7A4 : 0xFFF5FAFF, true);

        // Combat state cue badge (right-aligned above bar, crisp & minimal)
        Battle.Move move = activeMove;
        String badge = null;
        int badgeColor = 0xFFFFDF8A;
        if (tracked != null && tracked.canMount()) {
            if (!tracked.canMount(Minecraft.getInstance().player))
                badge = local("hud.jixue.priority");
            else if (ward)
                badge = local(tracked.reverseScale() ? "hud.jixue.mount_scale" : "hud.jixue.ward_mount");
            else
                badge = local(activeStagger > 0 ? "hud.jixue.mount_break" : "hud.jixue.mount");
        } else if (activeStagger > 0) {
            badge = tracked != null && tracked.bracingForDuel() ? local("hud.jixue.brace") : local("hud.jixue.stagger");
            badgeColor = 0xFFFFE98A;
        } else if (activePosture == 1) {
            badge = local(ward && !tracked.carryingRider() ? "hud.jixue.ward_strike" : "hud.jixue.pursue");
            badgeColor = 0xFF8CF6D8;
        } else if (duel && move == Battle.Move.DASH && activeClock <= 5 && (activeClock >= 0 || warning != null)) {
            badge = activeClock < -1 ? local("hud.jixue.talon") : local("hud.jixue.parry");
            badgeColor = activeClock < -1 ? 0xFFFFE5A7 : 0xFFFFA56A;
        } else if (Battle.exposed(move, activeClock)) {
            double pulse = 0.65 + 0.35 * Math.sin(sec * 16.0);
            badge = local("hud.jixue.weak");
            badgeColor = packArgb(Telegraph.JADE.edge, Math.max(.78, pulse));
        } else if (response != Presentation.Response.NONE) {
            badge = move == Battle.Move.TAIL && response == Presentation.Response.JUMP
                    ? local("hud.jixue.jump") : local(response.text);
            badgeColor = response.color;
        } else if (move == Battle.Move.WAVE && activeClock < 0 && warning != null) {
            badge = local("hud.jixue.wave");
        } else if (move == Battle.Move.THUNDER && StormBanks.quiet(tracked.cloudState(), activeClock)) {
            badge = local("hud.jixue.quiet");
            badgeColor = 0xFF8CF6D8;
        } else if (warning != null && move != Battle.Move.ECLIPSE && move != Battle.Move.WAVE) {
            badge = warning;
            if (nameWidth + font.width(badge) + 4 > barW)
                badge = local(Presentation.evadeHint(move, activeClock));
            badgeColor = threatColor(false);
        }
        int right = x + barW;
        if (badge != null) {
            int available = barW - nameWidth - 5;
            int width = font.width(badge);
            if (width > available) {
                badge = font.plainSubstrByWidth(badge, Math.max(0, available - font.width("…"))) + "…";
                width = font.width(badge);
            }
            right -= width;
            g.text(font, BADGE.of(badge), right, y - 11, badgeColor, true);
        }
        int sepX = x + nameWidth;
        int phaseX = sepX + font.width(SEPARATOR);
        if (phaseX + font.width(phaseTitle) + 4 <= right) {
            g.text(font, SEPARATOR, sepX, y - 11, 0xFF7B90A6, true);
            g.text(font, PHASE.of(phaseTitle), phaseX, y - 11, accent, true);
        }

        // Frame & Obsidian Backing (crimson-gold heartbeat during the final stand)
        boolean desperate = duel && activeStagger == 0;
        int frameCol = activeStagger > 0 ? 0xFFF3D57C
                : desperate ? packArgb(0xFFCA70, 0.80 + 0.20 * Math.sin(sec * 6.0))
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
            if (duel) {
                topCol = 0xFFFFDC89;
                botCol = 0xFFBE5326;
            } else if (activePhase == 3) {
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
            double fade = Easing.smooth(MODEL.comboTimerSec / 0.45);
            String dmg = "-" + Math.round(MODEL.comboDamage);
            g.text(font, dmg, x + barW + 7, y - 1, packArgb(0xFCE49A, fade), true);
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
            int stCol = activeStagger > 0 ? packArgb(0xFFF3A1, glow)
                    : MODEL.stanceFlashSec > 0. ? 0xFFFFF4BC
                            : activeStance >= 75 ? packArgb(0xFFDA68, glow) : 0xFFE2A84B;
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
            int bg = packArgb(0x05080F, alpha * 0.62);
            int clear = packArgb(0x05080F, 0.);
            g.fillGradient(0, cy - bandH, screenW, cy - 14, clear, bg);
            g.fill(0, cy - 14, screenW, cy + 20, bg);
            g.fillGradient(0, cy + 20, screenW, cy + bandH, bg, clear);
        }

        // Expanding center-outward calligraphic divider lines
        int maxHalf = MODEL.bannerVictory ? Math.min(180, screenW / 3) : Math.min(128, screenW / 4);
        int half = (int) Math.round(maxHalf * expand);
        double lineAlpha = alpha * Easing.smooth((alpha - 0.04) / 0.14);
        int lineCol = packArgb(MODEL.bannerAccent, lineAlpha * 0.82);
        int tipCol = packArgb(0xFFFFFF, lineAlpha * 0.90);
        if (half > 2 && lineAlpha > 0.02) {
            g.fill(cx - half, cy - 12, cx + half, cy - 11, lineCol);
            g.fill(cx - half, cy + 12, cx + half, cy + 13, lineCol);
            // Center diamond accent
            g.fill(cx - 2, cy - 13, cx + 2, cy - 10, tipCol);
            g.fill(cx - 2, cy + 11, cx + 2, cy + 14, tipCol);
        }

        // Scaled Title
        int tw = font.width(local(MODEL.bannerTitle));
        float scale = Math.min(MODEL.bannerVictory ? 1.55f : 1.25f, (screenW - 12f) / Math.max(1, tw));
        int titleCol = packArgb(MODEL.bannerVictory ? 0xF8DC88 : 0xF4FAFF, alpha);
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(cx, cy - 4);
        pose.scale(scale, scale);
        g.text(font, local(MODEL.bannerTitle), -tw / 2, -4, titleCol, true);
        pose.popMatrix();

        // Poetic Subtitle
        if (MODEL.bannerSub != null && !MODEL.bannerSub.isEmpty()) {
            int subCol = packArgb(MODEL.bannerAccent, alpha * 0.92);
            g.centeredText(font, local(MODEL.bannerSub), cx, cy + 17, subCol);
        }
    }
}
