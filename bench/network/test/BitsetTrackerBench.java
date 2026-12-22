package me.nakoulaf4.nephritis.network;

import java.util.HashSet;
import java.util.Random;

/**
 * Pure-Java single-threaded microbenchmark comparing vanilla O(E * P) entity tracking
 * (per-player move scan + HashSet seenBy + cylindrical ChunkTrackingView) against
 * BitsetTrackerCore 3-Tier SoA on identical workloads and verifying 0/0 mismatches.
 */
public final class BitsetTrackerBench {
    private static boolean cylindrical(int pcx, int pcz, int vd, int ecx, int ecz) {
        int dx = Math.max(0, Math.abs(ecx - pcx) - 1);
        int dz = Math.max(0, Math.abs(ecz - pcz) - 1);
        long d0 = Math.max(0, dx - 1);
        long d1 = Math.max(0, dz - 1);
        return d0 * d0 + d1 * d1 < (long) vd * vd;
    }

    private static void benchCase(int players, int mobs, int vd, int warmup, int ticks) {
        int totalEntities = players + mobs;
        Random rng = new Random(20261222L + players * 31L + mobs);

        double[] px = new double[players], pz = new double[players];
        double[] pvx = new double[players], pvz = new double[players];
        int[] pvd = new int[players];
        boolean[] pSpec = new boolean[players];

        double[] ex = new double[totalEntities], ez = new double[totalEntities];
        double[] evx = new double[totalEntities], evz = new double[totalEntities];
        int[] eRange = new int[totalEntities];

        // Spread players and mobs across a 1200x1200 SMP world
        for (int p = 0; p < players; p++) {
            px[p] = (rng.nextDouble() - 0.5) * 1200.0;
            pz[p] = (rng.nextDouble() - 0.5) * 1200.0;
            pvx[p] = (rng.nextDouble() - 0.5) * 0.6;
            pvz[p] = (rng.nextDouble() - 0.5) * 0.6;
            pvd[p] = vd;
            pSpec[p] = (p % 20 == 0);
            ex[p] = px[p];
            ez[p] = pz[p];
            eRange[p] = 512;
        }
        for (int m = 0; m < mobs; m++) {
            int i = players + m;
            // Cluster mobs near players as on real SMP servers
            int anchor = rng.nextInt(players);
            ex[i] = px[anchor] + (rng.nextDouble() - 0.5) * 180.0;
            ez[i] = pz[anchor] + (rng.nextDouble() - 0.5) * 180.0;
            boolean mobile = (m % 3 == 0);
            evx[i] = mobile ? (rng.nextDouble() - 0.5) * 0.25 : 0.0;
            evz[i] = mobile ? (rng.nextDouble() - 0.5) * 0.25 : 0.0;
            eRange[i] = (m % 20 == 0) ? 160 : ((m % 10 == 0) ? 128 : 64);
        }

        // 1. Setup Vanilla O(E*P) reference tracker (HashSet seenBy, ChunkMap.move + ChunkMap.tick)
        @SuppressWarnings("unchecked")
        HashSet<Integer>[] vSeen = new HashSet[totalEntities];
        int[] vLastCx = new int[totalEntities], vLastCz = new int[totalEntities];
        for (int i = 0; i < totalEntities; i++) {
            vSeen[i] = new HashSet<>(4);
            vLastCx[i] = ((int) Math.floor(ex[i])) >> 4;
            vLastCz[i] = ((int) Math.floor(ez[i])) >> 4;
        }

        // 2. Setup BitsetTrackerCore 3-Tier
        BitsetTrackerCore core = new BitsetTrackerCore();
        long[] bitEvents = new long[2];
        double[] bpx = px.clone(), bpz = pz.clone();
        BitsetTrackerCore.Host host = new BitsetTrackerCore.Host() {
            @Override public boolean isChunkTracked(int pid, int ecx, int ecz) {
                return cylindrical(((int) Math.floor(bpx[pid])) >> 4, ((int) Math.floor(bpz[pid])) >> 4, pvd[pid], ecx, ecz);
            }
            @Override public boolean broadcastToPlayer(int entitySlot, int pid) {
                return entitySlot >= players || !pSpec[entitySlot] || pSpec[pid];
            }
            @Override public void onSpawn(int entitySlot, int pid) { bitEvents[0]++; }
            @Override public void onDespawn(int entitySlot, int pid) { bitEvents[1]++; }
            @Override public void onSlotMoved(int oldSlot, int newSlot) {}
        };
        for (int p = 0; p < players; p++) {
            core.addPlayer(bpx[p], bpz[p], pvd[p], pSpec[p]);
        }
        for (int i = 0; i < totalEntities; i++) {
            int selfPid = i < players ? i : -1;
            core.addEntity(ex[i], 64.0, ez[i], eRange[i], selfPid, selfPid >= 0, selfPid >= 0 && pSpec[selfPid]);
        }
        core.tick(host);

        // Initialize vanilla seenBy identically
        long[] vEvents = new long[2];
        for (int i = 0; i < totalEntities; i++) {
            int ecx = ((int) Math.floor(ex[i])) >> 4;
            int ecz = ((int) Math.floor(ez[i])) >> 4;
            for (int p = 0; p < players; p++) {
                if (i == p) continue;
                double d = Math.min(eRange[i], pvd[p] * 16);
                double dx = px[p] - ex[i], dz = pz[p] - ez[i];
                boolean ok = (dx * dx + dz * dz) <= d * d
                    && (i >= players || !pSpec[i] || pSpec[p])
                    && cylindrical(((int) Math.floor(px[p])) >> 4, ((int) Math.floor(pz[p])) >> 4, pvd[p], ecx, ecz);
                if (ok) vSeen[i].add(p);
            }
        }

        // Pre-record exact movement trajectory so both trackers execute the identical simulation
        int totalTicks = warmup + ticks;
        double[] vpx = px.clone(), vpz = pz.clone();
        double[] vex = ex.clone(), vez = ez.clone();
        double[] bex = ex.clone(), bez = ez.clone();

        long vanillaNs = 0L;
        for (int t = 0; t < totalTicks; t++) {
            for (int p = 0; p < players; p++) {
                vpx[p] += pvx[p]; vpz[p] += pvz[p];
                vex[p] = vpx[p]; vez[p] = vpz[p];
            }
            for (int m = 0; m < mobs; m++) {
                int i = players + m;
                vex[i] += evx[i]; vez[i] += evz[i];
            }
            long t0 = System.nanoTime();
            // Vanilla ChunkMap.move(player) scans all entities for each moving player (100% of players move here)
            for (int p = 0; p < players; p++) {
                int pcx = ((int) Math.floor(vpx[p])) >> 4;
                int pcz = ((int) Math.floor(vpz[p])) >> 4;
                int vdBlocks = pvd[p] * 16;
                for (int i = 0; i < totalEntities; i++) {
                    if (i == p) continue;
                    double d = Math.min(eRange[i], vdBlocks);
                    double dx = vpx[p] - vex[i], dz = vpz[p] - vez[i];
                    int ecx = ((int) Math.floor(vex[i])) >> 4;
                    int ecz = ((int) Math.floor(vez[i])) >> 4;
                    boolean vis = (dx * dx + dz * dz) <= d * d
                        && (i >= players || !pSpec[i] || pSpec[p])
                        && cylindrical(pcx, pcz, pvd[p], ecx, ecz);
                    if (vis) {
                        if (vSeen[i].add(p)) vEvents[0]++;
                    } else if (vSeen[i].remove(p)) {
                        vEvents[1]++;
                    }
                }
            }
            // Vanilla ChunkMap.tick() entity section-change checks
            for (int i = 0; i < totalEntities; i++) {
                int ecx = ((int) Math.floor(vex[i])) >> 4;
                int ecz = ((int) Math.floor(vez[i])) >> 4;
                if (ecx != vLastCx[i] || ecz != vLastCz[i]) {
                    vLastCx[i] = ecx; vLastCz[i] = ecz;
                    for (int p = 0; p < players; p++) {
                        if (i == p) continue;
                        double d = Math.min(eRange[i], pvd[p] * 16);
                        double dx = vpx[p] - vex[i], dz = vpz[p] - vez[i];
                        boolean vis = (dx * dx + dz * dz) <= d * d
                            && (i >= players || !pSpec[i] || pSpec[p])
                            && cylindrical(((int) Math.floor(vpx[p])) >> 4, ((int) Math.floor(vpz[p])) >> 4, pvd[p], ecx, ecz);
                        if (vis) {
                            if (vSeen[i].add(p)) vEvents[0]++;
                        } else if (vSeen[i].remove(p)) {
                            vEvents[1]++;
                        }
                    }
                }
            }
            long t1 = System.nanoTime();
            if (t >= warmup) vanillaNs += (t1 - t0);
        }

        bitEvents[0] = bitEvents[1] = 0L;
        long bitsetNs = 0L;
        for (int t = 0; t < totalTicks; t++) {
            for (int p = 0; p < players; p++) {
                bpx[p] += pvx[p]; bpz[p] += pvz[p];
                bex[p] = bpx[p]; bez[p] = bpz[p];
            }
            for (int m = 0; m < mobs; m++) {
                int i = players + m;
                bex[i] += evx[i]; bez[i] += evz[i];
            }
            long t0 = System.nanoTime();
            for (int p = 0; p < players; p++) {
                core.updatePlayerInput(p, bpx[p], bpz[p], pvd[p], pSpec[p]);
            }
            for (int i = 0; i < totalEntities; i++) {
                core.updateEntityInput(i, bex[i], 64.0, bez[i], eRange[i], i < players && pSpec[i], false);
            }
            core.tick(host);
            long t1 = System.nanoTime();
            if (t >= warmup) bitsetNs += (t1 - t0);
        }

        // Verify exact final visibility agreement against brute-force ground truth (0 mismatches)
        int mismatches = 0;
        for (int i = 0; i < totalEntities; i++) {
            int ecx = ((int) Math.floor(bex[i])) >> 4;
            int ecz = ((int) Math.floor(bez[i])) >> 4;
            for (int p = 0; p < players; p++) {
                boolean expected = (i != p)
                    && ((bpx[p] - bex[i]) * (bpx[p] - bex[i]) + (bpz[p] - bez[i]) * (bpz[p] - bez[i]))
                        <= Math.pow(Math.min(eRange[i], pvd[p] * 16), 2)
                    && (i >= players || !pSpec[i] || pSpec[p])
                    && cylindrical(((int) Math.floor(bpx[p])) >> 4, ((int) Math.floor(bpz[p])) >> 4, pvd[p], ecx, ecz);
                if (core.isSeen(i, p) != expected) mismatches++;
            }
        }
        if (mismatches != 0) throw new AssertionError("Mismatches: " + mismatches);

        double vUs = vanillaNs / 1000.0 / ticks;
        double bUs = bitsetNs / 1000.0 / ticks;
        System.out.printf("P=%3d E=%4d VD=%2d | Vanilla: %8.1f us/tick | BitsetSoA 3-Tier: %6.1f us/tick | Speedup: %5.2fx | words=%d | oracle=0/%d%n",
            players, totalEntities, vd, vUs, bUs, vUs / bUs, core.activeWords(), totalEntities * players);
    }

    public static void main(String[] args) {
        benchCase(32, 1000, 10, 200, 500);
        benchCase(64, 2000, 10, 200, 400);
        benchCase(128, 4000, 10, 150, 300);
        benchCase(256, 4000, 10, 100, 200);
    }
}
