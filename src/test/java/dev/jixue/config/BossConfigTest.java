package dev.jixue.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

final class BossConfigTest {
    @Test
    void parsingAndMultiplayerScaling() {
        var cfg = BossConfig.parse("""
                {"healthScale":1.5, "damageScale":99, "worldTerrainDestruction":false, "shakeIntensity":-2}
                """);
        assertEquals(1.5, cfg.healthScale());
        assertEquals(4, cfg.damageScale());
        assertFalse(cfg.worldTerrainDestruction());
        assertEquals(0, cfg.shakeIntensity());
        assertEquals(cfg, BossConfig.parse(cfg.serialize()));
        var def = BossConfig.DEFAULTS;
        assertEquals(360, def.scaledMaxHealth(360F, 1, false));
        assertTrue(def.scaledMaxHealth(360F, 3, false) > 360 && def.scaledMaxHealth(360F, 1, true) > 500);
        assertEquals(100, def.scaledStanceThreshold(1, false));
        assertTrue(def.scaledStanceThreshold(3, true) > 150);
    }

    @Test
    void defaultsAndRoundTrip() {
        var defaults = BossConfig.parse("{}");
        assertEquals(BossConfig.DEFAULTS, defaults);
        assertTrue(defaults.ruinDestruction() && defaults.worldTerrainDestruction() && !defaults.perPlayerLoot());
        assertEquals(BossConfig.HudHintLevel.FULL, defaults.hudHintLevel());
        assertEquals(820, defaults.scaledMaxHealth(BossConfig.BASE_HEALTH, 1, false));
        assertEquals(1250, BossConfig.parse(defaults.serialize()).scaledMaxHealth(BossConfig.BASE_HEALTH, 1, true));
        var cfg = BossConfig.parse("""
                {"hudHintLevel":"MINIMAL", "worldTerrainDestruction":false, "perPlayerLoot":true}
                """);
        var restored = BossConfig.parse(cfg.serialize());
        assertEquals(BossConfig.HudHintLevel.MINIMAL, restored.hudHintLevel());
        assertTrue(!restored.allowWorld(true) && restored.ruinDestruction() && restored.perPlayerLoot());
        assertFalse(defaults.allowWorld(false));
        var ruins = BossConfig.parse("{\"ruinDestruction\":false}");
        assertTrue(ruins.allowWorld(true) && !BossConfig.parse(ruins.serialize()).ruinDestruction());
    }

    @Test
    void commentDoesNotDiscardProtection() {
        assertFalse(BossConfig.parse("""
                {"_comment":"keep terrain intact","worldTerrainDestruction":false}
                """).worldTerrainDestruction());
    }

    @Test
    void rejectsUnknownOrInvalidValues() {
        for (String value : new String[]{"[]", "null", "{\"obsolete\":true}", "{\"hudHintLevel\":\"incorrect\"}",
                "{\"damageScale\":1e999}", "{\"shakeIntensity\":null}", "{\"worldTerrainDestruction\":1}"})
            assertThrows(IllegalArgumentException.class, () -> BossConfig.parse(value), value);
    }

    @Test
    void invalidReloadPreservesLastSnapshot(@TempDir Path dir) throws IOException {
        BossConfig.init(dir);
        Path file = dir.resolve("jixue-boss.json");
        assertEquals(BossConfig.DEFAULTS, BossConfig.parse(Files.readString(file)));
        try {
            Files.writeString(file, "{\"worldTerrainDestruction\":false}");
            assertTrue(BossConfig.reload());
            var current = BossConfig.get();
            assertFalse(current.allowWorld(true));
            Files.writeString(file, "{\"healthScale\":");
            assertFalse(BossConfig.reload());
            assertSame(current, BossConfig.get());
        } finally {
            Files.writeString(file, BossConfig.DEFAULTS.serialize());
            assertTrue(BossConfig.reload());
        }
    }
}
