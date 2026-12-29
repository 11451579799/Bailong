package dev.jixue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.jixue.Battle.Move;
import static dev.jixue.ScoreMix.*;
import static dev.jixue.SelfTest.check;

final class SpectacleTest {
    private static JsonObject json(String path) throws Exception {
        try (var stream = SpectacleTest.class.getResourceAsStream("/" + path)) {
            return JsonParser.parseString(new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8))
                    .getAsJsonObject();
        }
    }

    static void run() throws Exception {
        var form = json("assets/jixue/items/cloud_cleaver.json").getAsJsonObject("model");
        check(form.get("value").getAsString().equals("{whip:1b}")
                && form.getAsJsonObject("on_true").get("model").getAsString().equals("jixue:item/spine_whip"));
        var forge = json("data/jixue/recipe/frost_netherite_sword.json");
        var copy = json("data/jixue/recipe/copy_frost_template.json").getAsJsonObject("result");
        check(forge.get("template").equals(copy.get("id")) && copy.get("count").getAsInt() == 2
                && forge.getAsJsonObject("result").get("id").getAsString().equals("jixue:cloud_cleaver"));
        check(json("data/jixue/advancement/farewell_cloud.json").getAsJsonObject("display").get("hidden").getAsBoolean());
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
            check(clip.get("name").getAsString().equals("jixue:" + file));
            check(music ? clip.get("stream").getAsBoolean() : lang.has(sound.get("subtitle").getAsString()));
            try (var ogg = SpectacleTest.class.getResourceAsStream("/assets/jixue/sounds/" + file + ".ogg")) {
                check(ogg.read() == 'O' && ogg.read() == 'g' && ogg.read() == 'g' && ogg.read() == 'S');
            }
        }
        var song = json("data/jixue/jukebox_song/frost_thunder.json");
        check(song.get("sound_event").getAsString().equals("jixue:music_disc.frost_thunder"));
        check(song.get("length_in_seconds").getAsDouble() == 84.553 && song.get("comparator_output").getAsInt() == 13);
        check(lang.has(song.getAsJsonObject("description").get("translate").getAsString()));
        for (String file : new String[] {"items/music_disc_frost_thunder.json", "models/item/music_disc_frost_thunder.json",
                "textures/item/music_disc_frost_thunder.png"})
            check(SpectacleTest.class.getResource("/assets/jixue/" + file) != null);
        check(select(false, false, null, 0) == APPROACH);
        check(select(false, true, Move.WAVE, 5) == BATTLE);
        check(select(true, true, Move.ECLIPSE, 12) == LAST_STAND);
        float battle = 1, hush = 0;
        for (int tick = -72; tick < Battle.SLAM; tick++) {
            ScoreMix mode = select(false, true, Move.ECLIPSE, tick);
            check(mode == ECLIPSE_HUSH);
            battle = BATTLE.step(battle, mode, false);
            hush = ECLIPSE_HUSH.step(hush, mode, false);
        }
        check(battle == .12f && hush == 1);
        check(select(false, true, Move.ECLIPSE, Battle.SLAM) == BATTLE);
        check(BATTLE.step(battle, BATTLE, true) == 1 && ECLIPSE_HUSH.step(hush, BATTLE, true) == 0);
        float outro = 1;
        for (int i = 0; i < 42; i++)
            outro = LAST_STAND.step(outro, null, false);
        check(outro == 0);
        for (Move move : Move.values()) {
            check(Telegraph.of(move, 3, true, 0, true) == Telegraph.JADE);
            check(Telegraph.progress(move, -move.spec.lead) == 0 && Telegraph.progress(move, 0) == 1);
            check(Telegraph.progress(move, -move.spec.lead * .5) == .5);
        }
        check(Telegraph.of(Move.FROST, 3, true, -4, false) == Telegraph.ICE);
        check(Telegraph.of(Move.LANCE, 2, false, Battle.RETURN_LOCK, false) == Telegraph.SOLAR_GOLD);
        check(Telegraph.of(Move.WAVE, 1, false, -1, false) == Telegraph.SOLAR_GOLD);
        check(Telegraph.progress(Move.LANCE, Battle.RETURN_BITE) == 1);
        check(Telegraph.progress(Move.ECLIPSE, Battle.SECOND_BLOOM) == 1);
        for (int kind : new int[] {Presentation.PARRY, Presentation.SHATTER, Presentation.EXECUTION,
                Presentation.REVERSAL_RELEASE, Presentation.FIRST_EYE}) {
            check(Presentation.punch(kind, 0) < 0 && Presentation.punch(kind, 2) > 0);
            check(Presentation.punch(kind, 4) == 0);
        }
        check(Presentation.punch(Presentation.BUCK, 1) == 0);
        check(Presentation.horizon(65) == 0 && Presentation.horizon(290) == 0);
        check(Presentation.horizon(150) == 1 && Presentation.horizon(260) == 1);
    }
}
