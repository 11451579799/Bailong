package dev.jixue.client;

import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import dev.jixue.combat.Battle.Move;
import dev.jixue.combat.Presentation;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

final class ClientResourcesTest {
    @Test
    void languageKeysAndFormatArguments() throws Exception {
        try (var zh = ClientResourcesTest.class.getResourceAsStream("/assets/jixue/lang/zh_cn.json");
                var en = ClientResourcesTest.class.getResourceAsStream("/assets/jixue/lang/en_us.json")) {
            var chinese = JsonParser.parseString(new String(zh.readAllBytes(), UTF_8)).getAsJsonObject();
            var english = JsonParser.parseString(new String(en.readAllBytes(), UTF_8)).getAsJsonObject();
            assertTrue(chinese.keySet().equals(english.keySet()));
            for (var key : chinese.keySet()) {
                String a = chinese.get(key).getAsString(), b = english.get(key).getAsString();
                assertTrue(!a.isBlank() && !b.isBlank() && b.codePoints().noneMatch(cp ->
                        Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN));
                assertTrue(a.split("%s", -1).length == b.split("%s", -1).length);
            }
            for (Move move : Move.values()) {
                assertTrue(english.has(move.title));
                for (int age : new int[] {-1, 1, 25, 50})
                    assertTrue(english.has(Presentation.evadeHint(move, age)));
            }
            for (var response : Presentation.Response.values())
                assertTrue(response == Presentation.Response.NONE || english.has(response.text));
        }
    }

    @Test
    void paletteOverridesAndPersistence(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("jixue-dragon.json");
        assertTrue(DragonPalette.load(file) == DragonPalette.AUTO);
        assertTrue(DragonPalette.AUTO.resolve(DragonPalette.AUTO) == DragonPalette.JADE);
        assertTrue(DragonPalette.AUTO.resolve(DragonPalette.VIOLET) == DragonPalette.VIOLET);
        assertTrue(DragonPalette.AUTO.resolve(DragonPalette.JADE) == DragonPalette.JADE);
        assertTrue(DragonPalette.JADE.resolve(DragonPalette.VIOLET) == DragonPalette.JADE);
        assertTrue(DragonPalette.VIOLET.resolve(DragonPalette.JADE) == DragonPalette.VIOLET);
        Files.writeString(file, "{\"palette\":\"Violet\"}");
        assertTrue(DragonPalette.load(file) == DragonPalette.VIOLET);
        for (var choice : DragonPalette.values()) {
            choice.save(file);
            assertTrue(DragonPalette.load(file) == choice);
        }
        Files.writeString(file, "{\"palette\":\"missing\"}");
        assertThrows(IllegalArgumentException.class, () -> DragonPalette.load(file));
        Files.writeString(file, "{");
        assertThrows(IllegalArgumentException.class, () -> DragonPalette.load(file));
    }

    @Test
    void fogRemainsUnderVanillaOrShaderControl() {
        // The built client must leave fog color and distance to vanilla or the shader pack.
        try (var stream = ClientResourcesTest.class.getResourceAsStream("/jixue.mixins.json")) {
            var client = JsonParser.parseString(new String(stream.readAllBytes(), UTF_8))
                    .getAsJsonObject().getAsJsonArray("client");
            assertTrue(!client.contains(new JsonPrimitive("FogRendererMixin")));
            assertTrue(ClientResourcesTest.class.getResource("/dev/jixue/mixin/FogRendererMixin.class") == null);
        } catch (java.io.IOException e) {
            fail(e);
        }
    }
}
