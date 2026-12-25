package me.nakoulaf4.nephritis.entity;

import net.minecraft.world.entity.LivingEntity;

import java.util.List;

public final class NearestLivingEntitySort {
    private static final ThreadLocal<Scratch> SCRATCH = ThreadLocal.withInitial(Scratch::new);

    private static final class Scratch {
        double[] dists = new double[64];
        double[] auxDists = new double[64];
        LivingEntity[] items = new LivingEntity[64];
        LivingEntity[] auxItems = new LivingEntity[64];

        void ensure(int n) {
            if (dists.length < n) {
                int cap = Math.max(n, dists.length << 1);
                dists = new double[cap];
                auxDists = new double[cap];
                items = new LivingEntity[cap];
                auxItems = new LivingEntity[cap];
            }
        }
    }

    private NearestLivingEntitySort() {}

    public static void sortByDistance(List<LivingEntity> list, LivingEntity origin) {
        int n = list.size();
        if (n <= 1) return;
        Scratch sc = SCRATCH.get();
        sc.ensure(n);
        double[] d = sc.dists;
        LivingEntity[] a = sc.items;
        double ex = origin.getX();
        double ey = origin.getY();
        double ez = origin.getZ();
        for (int i = 0; i < n; i++) {
            LivingEntity e = list.get(i);
            a[i] = e;
            double dx = ex - e.getX();
            double dy = ey - e.getY();
            double dz = ez - e.getZ();
            d[i] = dx * dx + dy * dy + dz * dz;
        }
        if (n <= 24) {
            insertionSort(d, a, 0, n);
        } else {
            mergeSort(d, a, sc.auxDists, sc.auxItems, n);
        }
        for (int i = 0; i < n; i++) {
            list.set(i, a[i]);
            a[i] = null;
            sc.auxItems[i] = null;
        }
    }

    private static void insertionSort(double[] d, LivingEntity[] a, int lo, int hi) {
        for (int i = lo + 1; i < hi; i++) {
            double keyD = d[i];
            LivingEntity keyE = a[i];
            int j = i - 1;
            while (j >= lo && Double.compare(d[j], keyD) > 0) {
                d[j + 1] = d[j];
                a[j + 1] = a[j];
                j--;
            }
            d[j + 1] = keyD;
            a[j + 1] = keyE;
        }
    }

    private static void mergeSort(double[] d, LivingEntity[] a, double[] auxD, LivingEntity[] auxA, int n) {
        final int run = 16;
        for (int i = 0; i < n; i += run) {
            insertionSort(d, a, i, Math.min(i + run, n));
        }
        double[] srcD = d;
        LivingEntity[] srcA = a;
        double[] dstD = auxD;
        LivingEntity[] dstA = auxA;
        for (int width = run; width < n; width <<= 1) {
            for (int left = 0; left < n; left += width << 1) {
                int mid = Math.min(left + width, n);
                int right = Math.min(left + (width << 1), n);
                if (mid >= right) {
                    System.arraycopy(srcD, left, dstD, left, right - left);
                    System.arraycopy(srcA, left, dstA, left, right - left);
                    continue;
                }
                int i = left;
                int j = mid;
                int k = left;
                while (i < mid && j < right) {
                    if (Double.compare(srcD[i], srcD[j]) <= 0) {
                        dstD[k] = srcD[i];
                        dstA[k] = srcA[i];
                        i++;
                    } else {
                        dstD[k] = srcD[j];
                        dstA[k] = srcA[j];
                        j++;
                    }
                    k++;
                }
                while (i < mid) {
                    dstD[k] = srcD[i];
                    dstA[k] = srcA[i];
                    i++;
                    k++;
                }
                while (j < right) {
                    dstD[k] = srcD[j];
                    dstA[k] = srcA[j];
                    j++;
                    k++;
                }
            }
            double[] tmpD = srcD; srcD = dstD; dstD = tmpD;
            LivingEntity[] tmpA = srcA; srcA = dstA; dstA = tmpA;
        }
        if (srcA != a) {
            System.arraycopy(srcD, 0, d, 0, n);
            System.arraycopy(srcA, 0, a, 0, n);
        }
    }
}
