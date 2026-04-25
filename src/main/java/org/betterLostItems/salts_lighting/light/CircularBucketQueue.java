package org.betterLostItems.salts_lighting.light;

import it.unimi.dsi.fastutil.longs.LongArrayList;

public final class CircularBucketQueue {
    private final LongArrayList[] buckets;
    private int highestNonEmpty = -1;
    private int currentLevel;
    private int size;

    public CircularBucketQueue(int maxLevel) {
        this.buckets = new LongArrayList[maxLevel + 1];
    }

    public void clear() {
        for (LongArrayList bucket : this.buckets) {
            if (bucket != null) {
                bucket.clear();
            }
        }

        this.highestNonEmpty = -1;
        this.currentLevel = 0;
        this.size = 0;
    }

    public boolean isEmpty() {
        return this.size == 0;
    }

    public int size() {
        return this.size;
    }

    public void enqueue(long blockPos, int preciseLevel) {
        if (preciseLevel <= 0) {
            return;
        }

        int clampedLevel = Math.min(preciseLevel, this.buckets.length - 1);
        LongArrayList bucket = this.buckets[clampedLevel];
        if (bucket == null) {
            bucket = new LongArrayList();
            this.buckets[clampedLevel] = bucket;
        }

        bucket.add(blockPos);
        this.size++;
        if (clampedLevel > this.highestNonEmpty) {
            this.highestNonEmpty = clampedLevel;
        }
    }

    public long removeFirstLong() {
        while (this.highestNonEmpty >= 0) {
            LongArrayList bucket = this.buckets[this.highestNonEmpty];
            if (bucket != null && !bucket.isEmpty()) {
                this.currentLevel = this.highestNonEmpty;
                this.size--;
                return bucket.removeLong(bucket.size() - 1);
            }

            this.highestNonEmpty--;
        }

        this.currentLevel = 0;
        return 0L;
    }

    public int currentLevel() {
        return this.currentLevel;
    }
}
