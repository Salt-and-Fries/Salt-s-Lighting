package org.betterLostItems.salts_lighting.light;

import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import org.slf4j.Logger;

public final class CircularLightingDebug {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final boolean DEBUG_REMOVAL = isEnabled("saltsLighting.debugRemoval", "SALTS_LIGHTING_DEBUG_REMOVAL");
    private static final int DEBUG_RADIUS = Integer.getInteger("saltsLighting.debugRemovalRadius", 4);
    private static final int DEBUG_RUNS = Integer.getInteger("saltsLighting.debugRemovalRuns", 6);

    private static long focusPos = Long.MIN_VALUE;
    private static int remainingRuns;

    private CircularLightingDebug() {
    }

    public static boolean removalEnabled() {
        return DEBUG_REMOVAL;
    }

    public static boolean isTracing() {
        return DEBUG_REMOVAL && focusPos != Long.MIN_VALUE && remainingRuns > 0;
    }

    public static void beginRemovalTrace(long blockPos, int oldPrecise, int newPrecise) {
        if (!DEBUG_REMOVAL) {
            return;
        }

        focusPos = blockPos;
        remainingRuns = DEBUG_RUNS;
        LOGGER.info(
            "[salts_lighting] Removal trace start at {} oldPrecise={} newPrecise={} radius={} runs={}",
            formatPos(blockPos),
            oldPrecise,
            newPrecise,
            DEBUG_RADIUS,
            DEBUG_RUNS
        );
    }

    public static boolean isWithinFocus(long blockPos) {
        if (!isTracing()) {
            return false;
        }

        return Math.abs(BlockPos.getX(blockPos) - BlockPos.getX(focusPos)) <= DEBUG_RADIUS
            && Math.abs(BlockPos.getY(blockPos) - BlockPos.getY(focusPos)) <= DEBUG_RADIUS
            && Math.abs(BlockPos.getZ(blockPos) - BlockPos.getZ(focusPos)) <= DEBUG_RADIUS;
    }

    public static void logCheckNode(long blockPos, int oldPrecise, int emissionPrecise, int newPrecise) {
        if (!isWithinFocus(blockPos)) {
            return;
        }

        LOGGER.info(
            "[salts_lighting] checkNode {} old={} emission={} new={}",
            formatPos(blockPos),
            oldPrecise,
            emissionPrecise,
            newPrecise
        );
    }

    public static void logDecreaseSummary(long sourcePos, int removedLevel, int affectedNeighbors, int clearedNeighbors, int recheckedNeighbors) {
        if (!isWithinFocus(sourcePos)) {
            return;
        }

        LOGGER.info(
            "[salts_lighting] propagateDecrease {} removedLevel={} affected={} cleared={} rechecked={}",
            formatPos(sourcePos),
            removedLevel,
            affectedNeighbors,
            clearedNeighbors,
            recheckedNeighbors
        );
    }

    public static void logIncreaseWrite(long sourcePos, long targetPos, int level) {
        if (!isWithinFocus(sourcePos) && !isWithinFocus(targetPos)) {
            return;
        }

        LOGGER.info(
            "[salts_lighting] propagateIncrease {} -> {} level={}",
            formatPos(sourcePos),
            formatPos(targetPos),
            level
        );
    }

    public static void logRunSummary(
        CircularPreciseLightStorage preciseStorage,
        LongOpenHashSet nodesToCheck,
        LongArrayFIFOQueue decreaseQueue,
        CircularBucketQueue increaseQueue
    ) {
        if (!isTracing()) {
            return;
        }

        List<String> survivors = new ArrayList<>();
        int nonZeroCount = 0;
        int maxPrecise = 0;
        int minX = BlockPos.getX(focusPos) - DEBUG_RADIUS;
        int maxX = BlockPos.getX(focusPos) + DEBUG_RADIUS;
        int minY = BlockPos.getY(focusPos) - DEBUG_RADIUS;
        int maxY = BlockPos.getY(focusPos) + DEBUG_RADIUS;
        int minZ = BlockPos.getZ(focusPos) - DEBUG_RADIUS;
        int maxZ = BlockPos.getZ(focusPos) + DEBUG_RADIUS;

        for (int y = minY; y <= maxY; y++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int x = minX; x <= maxX; x++) {
                    long blockPos = BlockPos.asLong(x, y, z);
                    int precise = preciseStorage.get(blockPos);
                    if (precise <= 0) {
                        continue;
                    }

                    nonZeroCount++;
                    if (precise > maxPrecise) {
                        maxPrecise = precise;
                    }

                    if (survivors.size() < 20) {
                        survivors.add(formatPos(blockPos) + "=" + precise);
                    }
                }
            }
        }

        LOGGER.info(
            "[salts_lighting] removal trace summary focus={} litCount={} maxPrecise={} pendingChecks={} pendingDecreases={} pendingIncreases={} survivors={}",
            formatPos(focusPos),
            nonZeroCount,
            maxPrecise,
            nodesToCheck.size(),
            decreaseQueue.size() / 2,
            increaseQueue.size(),
            survivors
        );

        remainingRuns--;
        if (remainingRuns <= 0 || (nodesToCheck.isEmpty() && decreaseQueue.isEmpty() && increaseQueue.isEmpty())) {
            LOGGER.info("[salts_lighting] Removal trace end at {}", formatPos(focusPos));
            focusPos = Long.MIN_VALUE;
            remainingRuns = 0;
        }
    }

    private static boolean isEnabled(String propertyName, String envName) {
        String propertyValue = System.getProperty(propertyName);
        if (propertyValue != null) {
            return Boolean.parseBoolean(propertyValue);
        }

        String envValue = System.getenv(envName);
        return envValue != null && Boolean.parseBoolean(envValue);
    }

    private static String formatPos(long blockPos) {
        return "(" + BlockPos.getX(blockPos) + ", " + BlockPos.getY(blockPos) + ", " + BlockPos.getZ(blockPos) + ")";
    }
}
