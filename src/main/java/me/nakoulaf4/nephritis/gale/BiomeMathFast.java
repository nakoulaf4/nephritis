package me.nakoulaf4.nephritis.gale;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.util.LinearCongruentialGenerator;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;

public final class BiomeMathFast {
    private static final double[] FIDDLE_TABLE = new double[1024];

    static {
        for (int i = 0; i < 1024; i++) {
            FIDDLE_TABLE[i] = ((double) i / 1024.0D - 0.5D) * 0.9D;
        }
    }

    private BiomeMathFast() {}

    private static double getFiddle(long rval) {
        return FIDDLE_TABLE[(int) (rval >>> 24) & 1023];
    }

    public static Holder<Biome> getBiomeUnrolled(BiomeManager.NoiseBiomeSource source, long seed, BlockPos pos) {
        int absX = pos.getX() - 2;
        int absY = pos.getY() - 2;
        int absZ = pos.getZ() - 2;
        int parentX = absX >> 2;
        int parentY = absY >> 2;
        int parentZ = absZ >> 2;
        double fractX = (absX & 3) * 0.25D;
        double fractY = (absY & 3) * 0.25D;
        double fractZ = (absZ & 3) * 0.25D;

        int parentX1 = parentX + 1;
        int parentY1 = parentY + 1;
        int parentZ1 = parentZ + 1;
        double fx1 = fractX - 1.0D;
        double fy1 = fractY - 1.0D;
        double fz1 = fractZ - 1.0D;

        int biomeX = parentX;
        int biomeY = parentY;
        int biomeZ = parentZ;

        long rvalX = LinearCongruentialGenerator.next(seed, parentX);
        long rvalX1 = LinearCongruentialGenerator.next(seed, parentX1);
        long rvalXY = LinearCongruentialGenerator.next(rvalX, parentY);
        long rvalXY1 = LinearCongruentialGenerator.next(rvalX, parentY1);
        long rvalX1Y = LinearCongruentialGenerator.next(rvalX1, parentY);
        long rvalX1Y1 = LinearCongruentialGenerator.next(rvalX1, parentY1);

        double minDist;
        {
            long r = LinearCongruentialGenerator.next(rvalXY, parentZ);
            r = LinearCongruentialGenerator.next(r, parentX);
            r = LinearCongruentialGenerator.next(r, parentY);
            r = LinearCongruentialGenerator.next(r, parentZ);
            double dx = getFiddle(r);
            r = LinearCongruentialGenerator.next(r, seed);
            double dy = getFiddle(r);
            r = LinearCongruentialGenerator.next(r, seed);
            double dz = getFiddle(r);
            minDist = Mth.square(fractZ + dz) + Mth.square(fractY + dy) + Mth.square(fractX + dx);
        }
        {
            long r = LinearCongruentialGenerator.next(rvalXY, parentZ1);
            r = LinearCongruentialGenerator.next(r, parentX);
            r = LinearCongruentialGenerator.next(r, parentY);
            r = LinearCongruentialGenerator.next(r, parentZ1);
            double dx = getFiddle(r);
            r = LinearCongruentialGenerator.next(r, seed);
            double dy = getFiddle(r);
            r = LinearCongruentialGenerator.next(r, seed);
            double dz = getFiddle(r);
            double next = Mth.square(fz1 + dz) + Mth.square(fractY + dy) + Mth.square(fractX + dx);
            if (minDist > next) {
                biomeZ = parentZ1;
                minDist = next;
            }
        }
        {
            long r = LinearCongruentialGenerator.next(rvalXY1, parentZ);
            r = LinearCongruentialGenerator.next(r, parentX);
            r = LinearCongruentialGenerator.next(r, parentY1);
            r = LinearCongruentialGenerator.next(r, parentZ);
            double dx = getFiddle(r);
            r = LinearCongruentialGenerator.next(r, seed);
            double dy = getFiddle(r);
            r = LinearCongruentialGenerator.next(r, seed);
            double dz = getFiddle(r);
            double next = Mth.square(fractZ + dz) + Mth.square(fy1 + dy) + Mth.square(fractX + dx);
            if (minDist > next) {
                biomeY = parentY1;
                biomeZ = parentZ;
                minDist = next;
            }
        }
        {
            long r = LinearCongruentialGenerator.next(rvalXY1, parentZ1);
            r = LinearCongruentialGenerator.next(r, parentX);
            r = LinearCongruentialGenerator.next(r, parentY1);
            r = LinearCongruentialGenerator.next(r, parentZ1);
            double dx = getFiddle(r);
            r = LinearCongruentialGenerator.next(r, seed);
            double dy = getFiddle(r);
            r = LinearCongruentialGenerator.next(r, seed);
            double dz = getFiddle(r);
            double next = Mth.square(fz1 + dz) + Mth.square(fy1 + dy) + Mth.square(fractX + dx);
            if (minDist > next) {
                biomeX = parentX;
                biomeY = parentY1;
                biomeZ = parentZ1;
                minDist = next;
            }
        }
        {
            long r = LinearCongruentialGenerator.next(rvalX1Y, parentZ);
            r = LinearCongruentialGenerator.next(r, parentX1);
            r = LinearCongruentialGenerator.next(r, parentY);
            r = LinearCongruentialGenerator.next(r, parentZ);
            double dx = getFiddle(r);
            r = LinearCongruentialGenerator.next(r, seed);
            double dy = getFiddle(r);
            r = LinearCongruentialGenerator.next(r, seed);
            double dz = getFiddle(r);
            double next = Mth.square(fractZ + dz) + Mth.square(fractY + dy) + Mth.square(fx1 + dx);
            if (minDist > next) {
                biomeX = parentX1;
                biomeY = parentY;
                biomeZ = parentZ;
                minDist = next;
            }
        }
        {
            long r = LinearCongruentialGenerator.next(rvalX1Y, parentZ1);
            r = LinearCongruentialGenerator.next(r, parentX1);
            r = LinearCongruentialGenerator.next(r, parentY);
            r = LinearCongruentialGenerator.next(r, parentZ1);
            double dx = getFiddle(r);
            r = LinearCongruentialGenerator.next(r, seed);
            double dy = getFiddle(r);
            r = LinearCongruentialGenerator.next(r, seed);
            double dz = getFiddle(r);
            double next = Mth.square(fz1 + dz) + Mth.square(fractY + dy) + Mth.square(fx1 + dx);
            if (minDist > next) {
                biomeX = parentX1;
                biomeY = parentY;
                biomeZ = parentZ1;
                minDist = next;
            }
        }
        {
            long r = LinearCongruentialGenerator.next(rvalX1Y1, parentZ);
            r = LinearCongruentialGenerator.next(r, parentX1);
            r = LinearCongruentialGenerator.next(r, parentY1);
            r = LinearCongruentialGenerator.next(r, parentZ);
            double dx = getFiddle(r);
            r = LinearCongruentialGenerator.next(r, seed);
            double dy = getFiddle(r);
            r = LinearCongruentialGenerator.next(r, seed);
            double dz = getFiddle(r);
            double next = Mth.square(fractZ + dz) + Mth.square(fy1 + dy) + Mth.square(fx1 + dx);
            if (minDist > next) {
                biomeX = parentX1;
                biomeY = parentY1;
                biomeZ = parentZ;
                minDist = next;
            }
        }
        {
            long r = LinearCongruentialGenerator.next(rvalX1Y1, parentZ1);
            r = LinearCongruentialGenerator.next(r, parentX1);
            r = LinearCongruentialGenerator.next(r, parentY1);
            r = LinearCongruentialGenerator.next(r, parentZ1);
            double dx = getFiddle(r);
            r = LinearCongruentialGenerator.next(r, seed);
            double dy = getFiddle(r);
            r = LinearCongruentialGenerator.next(r, seed);
            double dz = getFiddle(r);
            double next = Mth.square(fz1 + dz) + Mth.square(fy1 + dy) + Mth.square(fx1 + dx);
            if (minDist > next) {
                biomeX = parentX1;
                biomeY = parentY1;
                biomeZ = parentZ1;
            }
        }
        return source.getNoiseBiome(biomeX, biomeY, biomeZ);
    }
}
