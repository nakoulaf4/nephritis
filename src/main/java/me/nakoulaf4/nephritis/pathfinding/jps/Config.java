package me.nakoulaf4.nephritis.pathfinding.jps;

public final class Config {

    public int maxStepUp = 1;

    public int jump16 = 18;

    public int maxFall = 3;

    public double hWeight = 1.0;

    public int maxNodes = 4096;

    public double maxRange = 64;

    public int[] rangeCenter;

    public int reach = 0;

    public boolean lazy = true;

    public double scanSlack = 0;

    public boolean expandPath = true;

    public static final int AUTO = -1;

    public int scanLimit = AUTO;

    public Config copy() {
        Config c = new Config();
        c.copyFrom(this);
        return c;
    }

    public void copyFrom(Config o) {
        maxStepUp = o.maxStepUp;
        jump16 = o.jump16;
        maxFall = o.maxFall;
        hWeight = o.hWeight;
        maxNodes = o.maxNodes;
        maxRange = o.maxRange;
        rangeCenter = o.rangeCenter == null ? null : o.rangeCenter.clone();
        reach = o.reach;
        lazy = o.lazy;
        scanSlack = o.scanSlack;
        expandPath = o.expandPath;
        scanLimit = o.scanLimit;
    }
}
