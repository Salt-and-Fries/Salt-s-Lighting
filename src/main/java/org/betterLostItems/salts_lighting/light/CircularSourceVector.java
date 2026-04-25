package org.betterLostItems.salts_lighting.light;

import net.minecraft.core.BlockPos;

public final class CircularSourceVector {
    public static final int INVALID = 0xFFFF;
    private static final int AXIS_BITS = 5;
    private static final int AXIS_MASK = (1 << AXIS_BITS) - 1;
    private static final int AXIS_BIAS = CircularNeighborStep.LIGHT_RADIUS;

    private CircularSourceVector() {
    }

    public static int packRelative(int offsetX, int offsetY, int offsetZ) {
        if (!isInRange(offsetX) || !isInRange(offsetY) || !isInRange(offsetZ)) {
            return INVALID;
        }

        return (offsetX + AXIS_BIAS)
            | ((offsetY + AXIS_BIAS) << AXIS_BITS)
            | ((offsetZ + AXIS_BIAS) << (AXIS_BITS * 2));
    }

    public static int packSourceForBlock(long sourcePos, long blockPos) {
        return packRelative(
            BlockPos.getX(sourcePos) - BlockPos.getX(blockPos),
            BlockPos.getY(sourcePos) - BlockPos.getY(blockPos),
            BlockPos.getZ(sourcePos) - BlockPos.getZ(blockPos)
        );
    }

    public static int self() {
        return packRelative(0, 0, 0);
    }

    public static boolean isValid(int packedVector) {
        return packedVector != INVALID;
    }

    public static long unpackSourcePos(long blockPos, int packedVector) {
        if (!isValid(packedVector)) {
            return blockPos;
        }

        return BlockPos.asLong(
            BlockPos.getX(blockPos) + unpackAxis(packedVector, 0),
            BlockPos.getY(blockPos) + unpackAxis(packedVector, AXIS_BITS),
            BlockPos.getZ(blockPos) + unpackAxis(packedVector, AXIS_BITS * 2)
        );
    }

    private static int unpackAxis(int packedVector, int shift) {
        return ((packedVector >> shift) & AXIS_MASK) - AXIS_BIAS;
    }

    private static boolean isInRange(int offset) {
        return offset >= -AXIS_BIAS && offset <= AXIS_BIAS;
    }
}
