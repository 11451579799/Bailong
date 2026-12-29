package dev.jixue;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Properties;

/**
 * Hot-reloadable mod configuration stored in {@code config/jixue-boss.properties}.
 * Pure parsing/clamping helpers are unit-testable offline without FabricLoader.
 */
public final class BossConfig {
    public double healthScale = 1.0;
    public double damageScale = 1.0;
    public double multiplayerHealthBonus = 0.35;
    public double multiplayerStanceBonus = 0.25;
    static final int BASE_HEALTH = 820;
    private static final double ASCENDED_SCALE = 1250. / BASE_HEALTH;
    public double ascendedHealthScale = ASCENDED_SCALE;
    public double ascendedDamageScale = 1.20;
    public double shakeIntensity = 1.0;
    public enum HudHintLevel { FULL, MINIMAL, IMMERSIVE }

    public boolean worldTerrainDestruction = true;
    public boolean ruinDestruction = true;
    public boolean perPlayerLoot;
    public HudHintLevel hudHintLevel = HudHintLevel.FULL;
    public boolean sanctumGeneration = true;

    private static volatile BossConfig active = new BossConfig();
    private static Path configPath;

    public static BossConfig get() {
        return active;
    }

    public static void init(Path configDir) {
        configPath = configDir.resolve("jixue-boss.properties");
        reload();
    }

    public static boolean reload() {
        if (configPath == null)
            return false;
        try {
            if (Files.notExists(configPath)) {
                Files.createDirectories(configPath.getParent());
                Files.writeString(configPath, new BossConfig().serialize(), StandardCharsets.UTF_8);
            }
            active = parse(Files.readString(configPath, StandardCharsets.UTF_8));
            return true;
        } catch (IOException | IllegalArgumentException e) {
            System.getLogger("jixue").log(System.Logger.Level.WARNING, "Failed to load " + configPath, e);
            return false;
        }
    }

    public static BossConfig parse(String raw) {
        BossConfig cfg = new BossConfig();
        if (raw == null || raw.isBlank())
            return cfg;
        Properties p = new Properties();
        try {
            p.load(new StringReader(raw));
        } catch (IOException ignored) {
            return cfg;
        }
        cfg.healthScale = clampDouble(p, "healthScale", 1.0, 0.3, 5.0);
        cfg.damageScale = clampDouble(p, "damageScale", 1.0, 0.3, 4.0);
        cfg.multiplayerHealthBonus = clampDouble(p, "multiplayerHealthBonus", 0.35, 0.0, 1.5);
        cfg.multiplayerStanceBonus = clampDouble(p, "multiplayerStanceBonus", 0.25, 0.0, 1.0);
        cfg.ascendedHealthScale = clampDouble(p, "ascendedHealthScale", ASCENDED_SCALE, 1.0, 4.0);
        cfg.ascendedDamageScale = clampDouble(p, "ascendedDamageScale", 1.20, 1.0, 3.0);
        cfg.shakeIntensity = clampDouble(p, "shakeIntensity", 1.0, 0.0, 2.0);
        cfg.worldTerrainDestruction = parseBool(p, "worldTerrainDestruction", parseBool(p, "terrainDestruction", true));
        cfg.ruinDestruction = parseBool(p, "ruinDestruction", true);
        cfg.perPlayerLoot = parseBool(p, "perPlayerLoot", false);
        String legacy = parseBool(p, "customHud", true) ? "FULL" : "IMMERSIVE";
        try {
            cfg.hudHintLevel = HudHintLevel.valueOf(p.getProperty("hudHintLevel", legacy).strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            cfg.hudHintLevel = HudHintLevel.FULL;
        }
        cfg.sanctumGeneration = parseBool(p, "sanctumGeneration", true);
        return cfg;
    }

    public String serialize() {
        return String.format(Locale.ROOT, """
                # Jixue: White Dragon Boss Configuration (/jixue reload to apply)
                healthScale=%.2f
                damageScale=%.2f
                multiplayerHealthBonus=%.2f
                multiplayerStanceBonus=%.2f
                ascendedHealthScale=%s
                ascendedDamageScale=%.2f
                shakeIntensity=%.2f
                worldTerrainDestruction=%s
                ruinDestruction=%s
                perPlayerLoot=%s
                hudHintLevel=%s
                sanctumGeneration=%s
                """, healthScale, damageScale, multiplayerHealthBonus, multiplayerStanceBonus,
                ascendedHealthScale, ascendedDamageScale, shakeIntensity,
                worldTerrainDestruction, ruinDestruction, perPlayerLoot, hudHintLevel, sanctumGeneration);
    }

    boolean allowWorld(boolean mobGriefing) {
        return worldTerrainDestruction && mobGriefing;
    }

    /** Computes scaled boss HP for multiplayer party size & ascended eclipse mode. */
    public float scaledMaxHealth(float baseHp, int players, boolean ascended) {
        int extra = Math.max(0, players - 1);
        double mult = healthScale * (1.0 + extra * multiplayerHealthBonus) * (ascended ? ascendedHealthScale : 1.0);
        return (float) Math.max(40.0, Math.round(baseHp * mult));
    }

    /** Computes stance threshold required for stagger break in multiplayer / ascended encounters. */
    public int scaledStanceThreshold(int players, boolean ascended) {
        int extra = Math.max(0, players - 1);
        double mult = (1.0 + extra * multiplayerStanceBonus) * (ascended ? 1.15 : 1.0);
        return Math.max(100, (int) Math.round(100.0 * mult));
    }

    /** Computes scaled attack damage for normal or ascended mode. */
    public float scaledDamage(float baseDamage, boolean ascended) {
        return (float) (baseDamage * damageScale * (ascended ? ascendedDamageScale : 1.0));
    }

    private static double clampDouble(Properties p, String key, double def, double min, double max) {
        String s = p.getProperty(key);
        if (s == null)
            return def;
        try {
            double v = Double.parseDouble(s.trim());
            return Double.isFinite(v) ? Math.clamp(v, min, max) : def;
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static boolean parseBool(Properties p, String key, boolean def) {
        String s = p.getProperty(key);
        if (s == null)
            return def;
        String t = s.trim();
        if ("true".equalsIgnoreCase(t))
            return true;
        if ("false".equalsIgnoreCase(t))
            return false;
        return def;
    }
}
