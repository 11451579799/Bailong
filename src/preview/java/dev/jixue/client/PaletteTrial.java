package dev.jixue.client;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;
import net.minecraft.client.Minecraft;

/** Exercise the registered client command and observe the palette baked into visible dragon frames. */
public final class PaletteTrial {
    private static final class Watch {
        final boolean jade;
        final CountDownLatch frames = new CountDownLatch(4);
        volatile int extractions, dragons;
        boolean shader, batched;

        Watch(boolean jade) { this.jade = jade; }
    }
    private static volatile Watch pending;

    public static void init() {
        // Iris owns the later render passes. Inspect the complete entity
        // snapshot before render submission consumes those states.
        LevelExtractionEvents.END_EXTRACTION.register(context -> {
            Watch watch = pending;
            if (watch == null || IrisCompat.isRenderingShadowPass() || Minecraft.getInstance().gui.overlay() != null)
                return;
            watch.extractions++;
            for (var entity : context.levelState().entityRenderStates) {
                if (!(entity instanceof DragonFrame frame))
                    continue;
                watch.dragons++;
                if (frame.spine != null && frame.parts != null && frame.fx != null && frame.fx.frame().jade() == watch.jade) {
                    watch.shader = frame.fx.frame().shaderMode();
                    watch.batched = frame.batch != null && frame.batch.length > 0;
                    watch.frames.countDown();
                    break;
                }
            }
        });
    }

    public static void run(Minecraft mc, String step) throws Exception {
        boolean reload = step.equals("reload");
        if (reload)
            mc.submit(() -> mc.reloadResourcePacks()).get().get(90, TimeUnit.SECONDS);
        DragonPalette expected = reload ? DragonPalette.VIOLET : DragonPalette.parse(step);
        Watch watch = mc.submit(() -> {
            if (!reload) {
                var source = (FabricClientCommandSource) mc.getConnection().getSuggestionsProvider();
                try {
                    if (ClientCommands.getActiveDispatcher().execute("jixueskin " + step, source) != 1)
                        throw new IllegalStateException("Failed /jixueskin " + step);
                } catch (CommandSyntaxException e) {
                    throw new IllegalStateException("Invalid /jixueskin " + step, e);
                }
            }
            if (JixueClient.preference() != expected)
                throw new IllegalStateException("Unexpected preference after " + step);
            boolean jade = expected.resolve(JixueClient.packPalette()) == DragonPalette.JADE;
            return pending = new Watch(jade);
        }).get();
        try {
            if (!watch.frames.await(30, TimeUnit.SECONDS))
                throw new IllegalStateException("No matching dragon frames after " + step
                        + ", extractions=" + watch.extractions + ", dragons=" + watch.dragons);
            if (!watch.batched || watch.shader != Boolean.getBoolean("jixue.preview.shader"))
                throw new IllegalStateException("Unexpected render path after " + step
                        + ", shader=" + watch.shader + ", batched=" + watch.batched);
            System.out.println("PALETTE_PASS " + step + " jade=" + watch.jade
                    + " shader=" + watch.shader + " batched=" + watch.batched);
        } finally {
            pending = null;
        }
    }
}
