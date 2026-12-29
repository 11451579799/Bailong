package dev.jixue.world;

import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** Isolate section scheduling from camera, AI, combat damage and player collisions. */
public final class RiseTrial {
    public final CompletableFuture<Void> finished = new CompletableFuture<>();
    private static RiseTrial active;
    private final int period;
    private final long[] ticks = new long[CloudseaSanctum.RISE_END + 8], placement = new long[ticks.length];
    private int samples;
    private final BlockPos altar;
    private final RuinLayout.Cell[] plan;
    private long start;
    private int cursor;

    public RiseTrial(boolean staged, BlockPos altar) {
        period = staged ? RuinLayout.RISE_PERIOD : 4;
        this.altar = altar;
        plan = RuinLayout.risePlan(altar, period);
    }

    public void start(ServerLevel level) {
        start = level.getGameTime();
        active = this;
    }

    public static void tick(ServerLevel level) {
        if (active != null)
            active.place(level);
    }

    private void place(ServerLevel level) {
        long age = level.getGameTime() - start;
        var server = level.getServer();
        long[] recent = server.getTickTimesNanos();
        if (samples > 0)
            ticks[samples-1] = recent[Math.floorMod(server.getTickCount()-1, recent.length)];
        long begin = System.nanoTime();
        for (int n = 0; n < RuinLayout.BATCH && cursor < plan.length; ++n) {
            var cell = plan[cursor];
            if (RuinLayout.riseTick(cell, altar, period) > age)
                break;
            BlockPos pos = altar.offset(cell.offset());
            if (!level.isEmptyBlock(pos))
                throw new IllegalStateException("Obstruction in test volume " + pos);
            level.setBlock(pos, ModBlocks.ruinState(cell.carving()), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            cursor++;
        }
        if (age < CloudseaSanctum.RISE_END + 6) {
            placement[samples++] = System.nanoTime() - begin;
        } else {
            active = null;
            if (cursor != plan.length)
                throw new IllegalStateException("Incomplete test build");
            finished.complete(null);
        }
    }

    public void report() {
        java.util.Arrays.sort(ticks, 0, samples);
        java.util.Arrays.sort(placement, 0, samples);
        int p99 = samples * 99 / 100;
        System.out.printf("RUINS_PASS period=%d ticks=%d serverMean=%.3f serverP99=%.3f placeMean=%.3f placeP99=%.3f%n",
                period, samples, java.util.Arrays.stream(ticks,0,samples).average().orElseThrow()/1e6,
                ticks[p99]/1e6, java.util.Arrays.stream(placement,0,samples).average().orElseThrow()/1e6, placement[p99]/1e6);
    }

    public void clear(ServerLevel level) {
        for (var cell : plan)
            level.setBlock(altar.offset(cell.offset()), Blocks.AIR.defaultBlockState(),
                    Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
    }
}
