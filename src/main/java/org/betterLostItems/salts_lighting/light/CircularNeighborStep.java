package org.betterLostItems.salts_lighting.light;

import net.minecraft.core.Direction;

public record CircularNeighborStep(int offsetX, int offsetY, int offsetZ, int stepCost, Direction[][] axisOrders) {
    public static final int LIGHT_SCALE = 1024;
    public static final int MAX_VANILLA_LEVEL = 15;
    public static final int MAX_PRECISE_LEVEL = MAX_VANILLA_LEVEL * LIGHT_SCALE;
    public static final int LIGHT_RADIUS = 15;
    public static final int LOCAL_SIZE = LIGHT_RADIUS * 2 + 1;
    public static final int LOCAL_AREA = LOCAL_SIZE * LOCAL_SIZE;
    public static final int LOCAL_VOLUME = LOCAL_AREA * LOCAL_SIZE;
    public static final int AXIS_STEP_COST = LIGHT_SCALE;
    public static final int DIAGONAL_2_STEP_COST = 1448;
    public static final int DIAGONAL_3_STEP_COST = 1774;
    public static final CircularNeighborStep[] STEPS = createSteps();

    private static CircularNeighborStep[] createSteps() {
        CircularNeighborStep[] steps = new CircularNeighborStep[26];
        int index = 0;

        for (int offsetX = -1; offsetX <= 1; offsetX++) {
            for (int offsetY = -1; offsetY <= 1; offsetY++) {
                for (int offsetZ = -1; offsetZ <= 1; offsetZ++) {
                    if (offsetX == 0 && offsetY == 0 && offsetZ == 0) {
                        continue;
                    }

                    Direction[] axes = new Direction[Math.abs(Integer.signum(offsetX)) + Math.abs(Integer.signum(offsetY)) + Math.abs(Integer.signum(offsetZ))];
                    int axisIndex = 0;
                    if (offsetX != 0) {
                        axes[axisIndex++] = offsetX > 0 ? Direction.EAST : Direction.WEST;
                    }
                    if (offsetY != 0) {
                        axes[axisIndex++] = offsetY > 0 ? Direction.UP : Direction.DOWN;
                    }
                    if (offsetZ != 0) {
                        axes[axisIndex] = offsetZ > 0 ? Direction.SOUTH : Direction.NORTH;
                    }

                    int stepCost = switch (axes.length) {
                        case 1 -> AXIS_STEP_COST;
                        case 2 -> DIAGONAL_2_STEP_COST;
                        default -> DIAGONAL_3_STEP_COST;
                    };
                    steps[index++] = new CircularNeighborStep(offsetX, offsetY, offsetZ, stepCost, createAxisOrders(axes));
                }
            }
        }

        return steps;
    }

    private static Direction[][] createAxisOrders(Direction[] axes) {
        if (axes.length == 1) {
            return new Direction[][] { new Direction[] { axes[0] } };
        }

        if (axes.length == 2) {
            return new Direction[][] {
                new Direction[] { axes[0], axes[1] },
                new Direction[] { axes[1], axes[0] }
            };
        }

        return new Direction[][] {
            new Direction[] { axes[0], axes[1], axes[2] },
            new Direction[] { axes[0], axes[2], axes[1] },
            new Direction[] { axes[1], axes[0], axes[2] },
            new Direction[] { axes[1], axes[2], axes[0] },
            new Direction[] { axes[2], axes[0], axes[1] },
            new Direction[] { axes[2], axes[1], axes[0] }
        };
    }
}
