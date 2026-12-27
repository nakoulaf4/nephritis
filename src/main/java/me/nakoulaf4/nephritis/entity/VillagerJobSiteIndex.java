package me.nakoulaf4.nephritis.entity;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
//? if >=1.21.11 {
/*import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
*///? } else {
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
//? }

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;

public final class VillagerJobSiteIndex {
    private static final Object MULTI_CLAIMANT = new Object();
    private static final Map<ServerLevel, LevelIndex> LEVELS = new IdentityHashMap<>();
    private static volatile int jobSiteEpoch = 1;
    private static ServerLevel lastLevel;
    private static LevelIndex lastIndex;

    private VillagerJobSiteIndex() {}

    public static void bumpEpoch() {
        int next = jobSiteEpoch + 1;
        jobSiteEpoch = next <= 0 ? 1 : next;
    }

    public static void onVillagerChange(ServerLevel level) {
        if (level == null) return;
        bumpEpoch();
    }

    public static void onLevelUnload(ServerLevel level) {
        if (level == null) return;
        synchronized (LEVELS) {
            LEVELS.remove(level);
            if (lastLevel == level) {
                lastLevel = null;
                lastIndex = null;
            }
        }
    }

    public static void onServerStopping() {
        synchronized (LEVELS) {
            LEVELS.clear();
            lastLevel = null;
            lastIndex = null;
        }
        bumpEpoch();
    }

    public static boolean isSoleJobSiteClaimant(ServerLevel level, Villager villager, GlobalPos jobSite) {
        if (level == null || villager == null || jobSite == null) return false;
        if (!level.dimension().equals(jobSite.dimension())) return false;
        LevelIndex idx = getSynced(level);
        if (idx == null) return false;
        Object owner = idx.claimants.get(jobSite.pos().asLong());
        return owner == villager;
    }

    public static boolean hasOtherUnemployedVillager(ServerLevel level, Villager self) {
        if (level == null || self == null) return true;
        LevelIndex idx = getSynced(level);
        if (idx == null) return true;
        int count = idx.unemployedCount;
        if (count <= 0) return false;
        if (count == 1 && idx.soleUnemployed == self) return false;
        return true;
    }

    private static LevelIndex getSynced(ServerLevel level) {
        if (!level.getServer().isSameThread()) return null;
        LevelIndex idx = (lastLevel == level) ? lastIndex : null;
        if (idx == null) {
            synchronized (LEVELS) {
                idx = LEVELS.computeIfAbsent(level, k -> new LevelIndex());
                lastLevel = level;
                lastIndex = idx;
            }
        }
        int curEpoch = jobSiteEpoch;
        if (idx.builtEpoch != curEpoch) {
            idx.rebuild(level, curEpoch);
        }
        return idx;
    }

    private static boolean isUnemployedAdult(Villager v) {
        if (v.isBaby() || !v.isAlive()) return false;
        //? if >=1.21.5 {
        /*return v.getVillagerData().profession().is(VillagerProfession.NONE);
        *///? } else {
        return v.getVillagerData().getProfession() == VillagerProfession.NONE;
        //? }
    }

    private static final class LevelIndex {
        private final Long2ObjectOpenHashMap<Object> claimants = new Long2ObjectOpenHashMap<>();
        private int builtEpoch = -1;
        private int unemployedCount;
        private Villager soleUnemployed;

        private void rebuild(ServerLevel level, int epoch) {
            claimants.clear();
            unemployedCount = 0;
            soleUnemployed = null;
            var dim = level.dimension();
            for (Entity entity : level.getAllEntities()) {
                if (!(entity instanceof Villager v) || !v.isAlive() || v.isRemoved()) continue;
                if (isUnemployedAdult(v)) {
                    unemployedCount++;
                    soleUnemployed = (unemployedCount == 1) ? v : null;
                }
                Optional<GlobalPos> siteOpt = v.getBrain().getMemory(MemoryModuleType.JOB_SITE);
                if (siteOpt.isPresent()) {
                    GlobalPos gp = siteOpt.get();
                    if (dim.equals(gp.dimension())) {
                        long key = gp.pos().asLong();
                        Object prev = claimants.putIfAbsent(key, v);
                        if (prev != null && prev != v) {
                            claimants.put(key, MULTI_CLAIMANT);
                        }
                    }
                }
            }
            builtEpoch = epoch;
        }
    }
}
