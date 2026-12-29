package dev.jixue.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.jixue.combat.Battle.Move;
import dev.jixue.combat.Battle;
import dev.jixue.combat.Presentation;
import dev.jixue.combat.ScoreMix;
import dev.jixue.combat.Telegraph;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static dev.jixue.combat.ScoreMix.*;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class SpectacleTest {
    private static JsonObject json(String path) throws Exception {
        try (var stream = SpectacleTest.class.getResourceAsStream("/" + path)) {
            return JsonParser.parseString(new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8))
                    .getAsJsonObject();
        }
    }

    @Test
    void courtSeals() {
        var cache = new CourtSeals();
        var first = new Object();
        var second = new Object();
        var center = new BlockPos(-107, 78, 224);
        cache.remember(first, 7, center, 15);
        assertTrue(cache.matches(first, 7, center));
        assertTrue(!cache.matches(second, 7, center));
        assertTrue(!cache.matches(first, 8, center));
        assertTrue(!cache.matches(first, 7, center.above()));
        Vec3 origin = new Vec3(-104.25, 86.47, 203.343);
        var snapshot = cache.snapshot(origin);
        assertTrue(!snapshot.position(0).equals(cache.snapshot(origin.add(1, 0, 0)).position(0)));
        cache.invalidate();
        assertTrue(!cache.matches(first, 7, center) && cache.snapshot(origin) == CourtSeals.Snapshot.NONE);
        cache.remember(second, 7, center, 0);
        int side = 0;
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            Vec3 expected = Vec3.atCenterOf(center.relative(direction, 21).above()).subtract(origin).add(0, .55, 0);
            assertTrue(snapshot.position(side++).equals(expected));
        }
        assertTrue(side == 4 && snapshot.mask() == 15 && CourtSeals.Snapshot.NONE.mask() == 0);
    }

    @Test
    void itemModelsRecipesAndAdvancements() throws Exception {
        var form = json("assets/jixue/items/cloud_cleaver.json").getAsJsonObject("model");
        assertTrue(form.get("value").getAsString().equals("{whip:1b}")
                && form.getAsJsonObject("on_true").get("model").getAsString().equals("jixue:item/spine_whip"));
        var forge = json("data/jixue/recipe/frost_netherite_sword.json");
        var copy = json("data/jixue/recipe/copy_frost_template.json").getAsJsonObject("result");
        assertTrue(forge.get("template").equals(copy.get("id")) && copy.get("count").getAsInt() == 2
                && forge.getAsJsonObject("result").get("id").getAsString().equals("jixue:cloud_cleaver"));
        assertTrue(json("data/jixue/advancement/farewell_cloud.json").getAsJsonObject("display").get("hidden").getAsBoolean());
    }

    @Test
    void soundAndDiscResources() throws Exception {
        var sounds = json("assets/jixue/sounds.json");
        var lang = json("assets/jixue/lang/en_us.json");
        for (String name : new String[] {"approach", "battle", "eclipse_hush", "last_stand", "disc_frost_thunder",
                "parry_clang", "double_parry", "reversal_catch", "reversal_release", "horn_break", "frost_shatter"}) {
            boolean disc = name.startsWith("disc_");
            boolean music = disc || sounds.has("music." + name);
            String event = disc ? "music_disc.frost_thunder" : (music ? "music." : "sfx.") + name;
            var sound = sounds.getAsJsonObject(event);
            var clip = sound.getAsJsonArray("sounds").get(0).getAsJsonObject();
            String file = (music ? "music/" : "sfx/") + name;
            assertTrue(clip.get("name").getAsString().equals("jixue:" + file));
            assertTrue(music ? clip.get("stream").getAsBoolean() : lang.has(sound.get("subtitle").getAsString()));
            try (var ogg = SpectacleTest.class.getResourceAsStream("/assets/jixue/sounds/" + file + ".ogg")) {
                assertTrue(ogg.read() == 'O' && ogg.read() == 'g' && ogg.read() == 'g' && ogg.read() == 'S');
            }
        }
        var song = json("data/jixue/jukebox_song/frost_thunder.json");
        assertTrue(song.get("sound_event").getAsString().equals("jixue:music_disc.frost_thunder"));
        assertTrue(song.get("length_in_seconds").getAsDouble() == 84.553 && song.get("comparator_output").getAsInt() == 13);
        assertTrue(lang.has(song.getAsJsonObject("description").get("translate").getAsString()));
        for (String file : new String[] {"items/music_disc_frost_thunder.json", "models/item/music_disc_frost_thunder.json",
                "textures/item/music_disc_frost_thunder.png"})
            assertTrue(SpectacleTest.class.getResource("/assets/jixue/" + file) != null);
    }

    @Test
    void scoreTransitions() {
        assertTrue(select(false, false, null, 0) == APPROACH);
        assertTrue(select(false, true, Move.WAVE, 5) == BATTLE);
        assertTrue(select(true, true, Move.ECLIPSE, 12) == LAST_STAND);
        float battle = 1, hush = 0;
        for (int tick = -72; tick < Battle.SLAM; tick++) {
            ScoreMix mode = select(false, true, Move.ECLIPSE, tick);
            assertTrue(mode == ECLIPSE_HUSH);
            battle = BATTLE.step(battle, mode, false);
            hush = ECLIPSE_HUSH.step(hush, mode, false);
        }
        assertTrue(battle == .12f && hush == 1);
        assertTrue(select(false, true, Move.ECLIPSE, Battle.SLAM) == BATTLE);
        assertTrue(BATTLE.step(battle, BATTLE, true) == 1 && ECLIPSE_HUSH.step(hush, BATTLE, true) == 0);
        float outro = 1;
        for (int i = 0; i < 42; i++)
            outro = LAST_STAND.step(outro, null, false);
        assertTrue(outro == 0);
    }

    @Test
    void telegraphsAndCameraEffects() {
        for (Move move : Move.values()) {
            assertTrue(Telegraph.of(move, 3, true, 0, true) == Telegraph.JADE);
            assertTrue(Telegraph.progress(move, -move.spec.lead) == 0 && Telegraph.progress(move, 0) == 1);
            assertTrue(Telegraph.progress(move, -move.spec.lead * .5) == .5);
        }
        assertTrue(Telegraph.of(Move.FROST, 3, true, -4, false) == Telegraph.ICE);
        assertTrue(Telegraph.of(Move.LANCE, 2, false, Battle.RETURN_LOCK, false) == Telegraph.SOLAR_GOLD);
        assertTrue(Telegraph.of(Move.WAVE, 1, false, -1, false) == Telegraph.SOLAR_GOLD);
        assertTrue(Telegraph.progress(Move.LANCE, Battle.RETURN_BITE) == 1);
        assertTrue(Telegraph.progress(Move.ECLIPSE, Battle.SECOND_BLOOM) == 1);
        for (int kind : new int[] {Presentation.PARRY, Presentation.SHATTER, Presentation.EXECUTION,
                Presentation.REVERSAL_RELEASE, Presentation.FIRST_EYE}) {
            assertTrue(Presentation.punch(kind, 0) < 0 && Presentation.punch(kind, 2) > 0);
            assertTrue(Presentation.punch(kind, 4) == 0);
        }
        assertTrue(Presentation.punch(Presentation.BUCK, 1) == 0);
        assertTrue(Presentation.horizon(65) == 0 && Presentation.horizon(290) == 0);
        assertTrue(Presentation.horizon(150) == 1 && Presentation.horizon(260) == 1);
    }
}
