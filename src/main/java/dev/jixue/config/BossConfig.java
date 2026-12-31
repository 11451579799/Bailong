package dev.jixue.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** A reload publishes a fully validated snapshot in one write. */
public record BossConfig(double healthScale, double damageScale, double multiplayerHealthBonus,
        double multiplayerStanceBonus, double ascendedHealthScale, double ascendedDamageScale,
        double shakeIntensity, boolean worldTerrainDestruction, boolean ruinDestruction,
        boolean perPlayerLoot, HudHintLevel hudHintLevel, boolean sanctumGeneration) {
    public static final int BASE_HEALTH = 820;
    public enum HudHintLevel { FULL, MINIMAL, IMMERSIVE }

    static final BossConfig DEFAULTS = new BossConfig(1, 1, .35, .25, 1250. / BASE_HEALTH, 1.2,
            1, true, true, false, HudHintLevel.FULL, true);
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Codec<HudHintLevel> HUD = Codec.STRING.comapFlatMap(name -> {
        try {
            return DataResult.success(HudHintLevel.valueOf(name));
        } catch (IllegalArgumentException e) {
            return DataResult.error(() -> "Unknown hudHintLevel: " + name);
        }
    }, HudHintLevel::name);

    private static Codec<Double> bounded(double min, double max) {
        return Codec.DOUBLE.comapFlatMap(n -> Double.isFinite(n)
                ? DataResult.success(Math.clamp(n, min, max))
                : DataResult.error(() -> "Expected a finite number"), n -> n);
    }

    private static final Codec<BossConfig> CODEC = RecordCodecBuilder.create(i -> i.group(
            bounded(.3, 5).fieldOf("healthScale").forGetter(BossConfig::healthScale),
            bounded(.3, 4).fieldOf("damageScale").forGetter(BossConfig::damageScale),
            bounded(0, 1.5).fieldOf("multiplayerHealthBonus").forGetter(BossConfig::multiplayerHealthBonus),
            bounded(0, 1).fieldOf("multiplayerStanceBonus").forGetter(BossConfig::multiplayerStanceBonus),
            bounded(1, 4).fieldOf("ascendedHealthScale").forGetter(BossConfig::ascendedHealthScale),
            bounded(1, 3).fieldOf("ascendedDamageScale").forGetter(BossConfig::ascendedDamageScale),
            bounded(0, 2).fieldOf("shakeIntensity").forGetter(BossConfig::shakeIntensity),
            Codec.BOOL.fieldOf("worldTerrainDestruction").forGetter(BossConfig::worldTerrainDestruction),
            Codec.BOOL.fieldOf("ruinDestruction").forGetter(BossConfig::ruinDestruction),
            Codec.BOOL.fieldOf("perPlayerLoot").forGetter(BossConfig::perPlayerLoot),
            HUD.fieldOf("hudHintLevel").forGetter(BossConfig::hudHintLevel),
            Codec.BOOL.fieldOf("sanctumGeneration").forGetter(BossConfig::sanctumGeneration)
    ).apply(i, BossConfig::new));

    private static volatile BossConfig active = DEFAULTS;
    private static Path file;

    public static BossConfig get() {
        return active;
    }

    public static void init(Path configDir) {
        file = configDir.resolve("jixue-boss.json");
        reload();
    }

    public static boolean reload() {
        if (file == null) return false;
        try {
            if (Files.notExists(file)) {
                Files.createDirectories(file.getParent());
                Files.writeString(file, DEFAULTS.serialize());
            }
            active = parse(Files.readString(file));
            return true;
        } catch (IOException | IllegalArgumentException | JsonParseException e) {
            System.getLogger("jixue").log(System.Logger.Level.WARNING, "Cannot load {0}: {1}", file, e.getMessage());
            return false;
        }
    }

    private JsonObject encode() {
        return CODEC.encodeStart(JsonOps.INSTANCE, this).getOrThrow().getAsJsonObject();
    }

    static BossConfig parse(String text) {
        var input = JsonParser.parseString(text);
        if (!input.isJsonObject())
            throw new IllegalArgumentException("Expected a configuration object");
        var merged = DEFAULTS.encode();
        for (var field : input.getAsJsonObject().entrySet()) {
            var key = field.getKey();
            if (key.equals("_comment")) continue;
            if (!merged.has(key))
                throw new IllegalArgumentException("Unknown option: " + key);
            var expected = merged.getAsJsonPrimitive(key);
            var value = field.getValue();
            if (!value.isJsonPrimitive() || expected.isBoolean() != value.getAsJsonPrimitive().isBoolean()
                    || expected.isNumber() != value.getAsJsonPrimitive().isNumber())
                throw new IllegalArgumentException("Invalid value for " + key);
            merged.add(key, value);
        }
        return CODEC.parse(JsonOps.INSTANCE, merged).getOrThrow(IllegalArgumentException::new);
    }

    String serialize() {
        return JSON.toJson(encode()) + "\n";
    }

    public boolean allowWorld(boolean mobGriefing) {
        return worldTerrainDestruction && mobGriefing;
    }

    public float scaledMaxHealth(float baseHp, int players, boolean ascended) {
        int extra = Math.max(0, players - 1);
        double mult = healthScale * (1.0 + extra * multiplayerHealthBonus) * (ascended ? ascendedHealthScale : 1.0);
        return (float) Math.max(40.0, Math.round(baseHp * mult));
    }

    public int scaledStanceThreshold(int players, boolean ascended) {
        int extra = Math.max(0, players - 1);
        double mult = (1.0 + extra * multiplayerStanceBonus) * (ascended ? 1.15 : 1.0);
        return Math.max(100, (int) Math.round(100.0 * mult));
    }

    public float scaledDamage(float baseDamage, boolean ascended) {
        return (float) (baseDamage * damageScale * (ascended ? ascendedDamageScale : 1.0));
    }
}
