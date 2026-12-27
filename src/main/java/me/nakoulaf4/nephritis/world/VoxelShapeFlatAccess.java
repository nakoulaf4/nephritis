package me.nakoulaf4.nephritis.world;

import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Arrays;

public final class VoxelShapeFlatAccess {
    public interface ShapeFlat {
        boolean nephritis$isEmptyFast();
        double[] nephritis$flatBoxes();
        void nephritis$seedFlatBoxes(double[] boxes);
    }

    public static final double EPS = 1.0E-7D;
    public static final double[] EMPTY_BOXES = new double[0];
    public static final double[] COMPLEX_MARKER = new double[1];
    private static final int MAX_FLAT_BOXES = 16;

    private VoxelShapeFlatAccess() {}

    public static double[] extractBoxes(VoxelShape shape) {
        double[][] holder = new double[][] { new double[6] };
        int[] state = new int[2]; // [0]=len, [1]=overflow
        shape.forAllBoxes((x0, y0, z0, x1, y1, z1) -> {
            if (state[1] != 0) return;
            int len = state[0];
            if (len >= MAX_FLAT_BOXES * 6) {
                state[1] = 1;
                return;
            }
            double[] arr = holder[0];
            if (len + 6 > arr.length) {
                arr = Arrays.copyOf(arr, Math.min(MAX_FLAT_BOXES * 6, arr.length * 2));
                holder[0] = arr;
            }
            arr[len] = x0;
            arr[len + 1] = y0;
            arr[len + 2] = z0;
            arr[len + 3] = x1;
            arr[len + 4] = y1;
            arr[len + 5] = z1;
            state[0] = len + 6;
        });
        if (state[1] != 0) return COMPLEX_MARKER;
        int len = state[0];
        if (len == 0) return EMPTY_BOXES;
        double[] arr = holder[0];
        return arr.length == len ? arr : Arrays.copyOf(arr, len);
    }

    public static double[] translate(double[] src, double dx, double dy, double dz) {
        int len = src.length;
        double[] out = new double[len];
        for (int i = 0; i < len; i += 6) {
            out[i] = src[i] + dx;
            out[i + 1] = src[i + 1] + dy;
            out[i + 2] = src[i + 2] + dz;
            out[i + 3] = src[i + 3] + dx;
            out[i + 4] = src[i + 4] + dy;
            out[i + 5] = src[i + 5] + dz;
        }
        return out;
    }

    public static boolean intersectsOffset(VoxelShape shape, double ox, double oy, double oz, AABB box) {
        if (!(shape instanceof ShapeFlat flat)) return true;
        if (flat.nephritis$isEmptyFast()) return false;
        double[] boxes = flat.nephritis$flatBoxes();
        int len = boxes.length;
        if (len == 0) return false;
        if (len < 6) return true; // complex marker -> let vanilla handle
        double minX = box.minX - ox;
        double minY = box.minY - oy;
        double minZ = box.minZ - oz;
        double maxX = box.maxX - ox;
        double maxY = box.maxY - oy;
        double maxZ = box.maxZ - oz;
        for (int i = 0; i < len; i += 6) {
            if (boxes[i] + EPS < maxX && minX + EPS < boxes[i + 3]
                && boxes[i + 1] + EPS < maxY && minY + EPS < boxes[i + 4]
                && boxes[i + 2] + EPS < maxZ && minZ + EPS < boxes[i + 5]) {
                return true;
            }
        }
        return false;
    }

    public static int joinAndNotEmpty(VoxelShape first, VoxelShape second) {
        if (!(first instanceof ShapeFlat fa) || !(second instanceof ShapeFlat fb)) return -1;
        if (fa.nephritis$isEmptyFast() || fb.nephritis$isEmptyFast()) return 0;
        if (first == second) return 1;
        double[] a = fa.nephritis$flatBoxes();
        double[] b = fb.nephritis$flatBoxes();
        int al = a.length;
        int bl = b.length;
        if (al == 0 || bl == 0) return 0;
        if (al < 6 || bl < 6) return -1;
        if (al == 6 && bl == 6) {
            return (a[0] + EPS < b[3] && b[0] + EPS < a[3]
                && a[1] + EPS < b[4] && b[1] + EPS < a[4]
                && a[2] + EPS < b[5] && b[2] + EPS < a[5]) ? 1 : 0;
        }
        for (int i = 0; i < al; i += 6) {
            double ax0 = a[i], ay0 = a[i + 1], az0 = a[i + 2];
            double ax1 = a[i + 3], ay1 = a[i + 4], az1 = a[i + 5];
            for (int j = 0; j < bl; j += 6) {
                if (ax0 + EPS < b[j + 3] && b[j] + EPS < ax1
                    && ay0 + EPS < b[j + 4] && b[j + 1] + EPS < ay1
                    && az0 + EPS < b[j + 5] && b[j + 2] + EPS < az1) {
                    return 1;
                }
            }
        }
        return 0;
    }

    public static double collide(double[] boxes, Direction.Axis axis, AABB box, double maxDist) {
        int len = boxes.length;
        boolean single = len == 6;
        if (axis == Direction.Axis.Y) {
            double bMinX = box.minX + EPS, bMaxX = box.maxX - EPS;
            double bMinZ = box.minZ + EPS, bMaxZ = box.maxZ - EPS;
            if (maxDist > 0.0D) {
                double bMaxY = box.maxY;
                double limit = bMaxY - EPS;
                for (int i = 0; i < len; i += 6) {
                    if (boxes[i + 3] > bMinX && boxes[i] < bMaxX && boxes[i + 5] > bMinZ && boxes[i + 2] < bMaxZ) {
                        double y0 = boxes[i + 1];
                        if (y0 >= limit) {
                            double d = y0 - bMaxY;
                            if (d < maxDist) maxDist = d;
                        } else if (!single && boxes[i + 4] > limit) {
                            return Double.NaN;
                        }
                    }
                }
            } else {
                double bMinY = box.minY;
                double limit = bMinY + EPS;
                for (int i = 0; i < len; i += 6) {
                    if (boxes[i + 3] > bMinX && boxes[i] < bMaxX && boxes[i + 5] > bMinZ && boxes[i + 2] < bMaxZ) {
                        double y1 = boxes[i + 4];
                        if (y1 <= limit) {
                            double d = y1 - bMinY;
                            if (d > maxDist) maxDist = d;
                        } else if (!single && boxes[i + 1] < limit) {
                            return Double.NaN;
                        }
                    }
                }
            }
            return maxDist;
        }
        if (axis == Direction.Axis.X) {
            double bMinY = box.minY + EPS, bMaxY = box.maxY - EPS;
            double bMinZ = box.minZ + EPS, bMaxZ = box.maxZ - EPS;
            if (maxDist > 0.0D) {
                double bMaxX = box.maxX;
                double limit = bMaxX - EPS;
                for (int i = 0; i < len; i += 6) {
                    if (boxes[i + 4] > bMinY && boxes[i + 1] < bMaxY && boxes[i + 5] > bMinZ && boxes[i + 2] < bMaxZ) {
                        double x0 = boxes[i];
                        if (x0 >= limit) {
                            double d = x0 - bMaxX;
                            if (d < maxDist) maxDist = d;
                        } else if (!single && boxes[i + 3] > limit) {
                            return Double.NaN;
                        }
                    }
                }
            } else {
                double bMinX = box.minX;
                double limit = bMinX + EPS;
                for (int i = 0; i < len; i += 6) {
                    if (boxes[i + 4] > bMinY && boxes[i + 1] < bMaxY && boxes[i + 5] > bMinZ && boxes[i + 2] < bMaxZ) {
                        double x1 = boxes[i + 3];
                        if (x1 <= limit) {
                            double d = x1 - bMinX;
                            if (d > maxDist) maxDist = d;
                        } else if (!single && boxes[i] < limit) {
                            return Double.NaN;
                        }
                    }
                }
            }
            return maxDist;
        }
        double bMinX = box.minX + EPS, bMaxX = box.maxX - EPS;
        double bMinY = box.minY + EPS, bMaxY = box.maxY - EPS;
        if (maxDist > 0.0D) {
            double bMaxZ = box.maxZ;
            double limit = bMaxZ - EPS;
            for (int i = 0; i < len; i += 6) {
                if (boxes[i + 3] > bMinX && boxes[i] < bMaxX && boxes[i + 4] > bMinY && boxes[i + 1] < bMaxY) {
                    double z0 = boxes[i + 2];
                    if (z0 >= limit) {
                        double d = z0 - bMaxZ;
                        if (d < maxDist) maxDist = d;
                    } else if (!single && boxes[i + 5] > limit) {
                        return Double.NaN;
                    }
                }
            }
        } else {
            double bMinZ = box.minZ;
            double limit = bMinZ + EPS;
            for (int i = 0; i < len; i += 6) {
                if (boxes[i + 3] > bMinX && boxes[i] < bMaxX && boxes[i + 4] > bMinY && boxes[i + 1] < bMaxY) {
                    double z1 = boxes[i + 5];
                    if (z1 <= limit) {
                        double d = z1 - bMinZ;
                        if (d > maxDist) maxDist = d;
                    } else if (!single && boxes[i + 2] < limit) {
                        return Double.NaN;
                    }
                }
            }
        }
        return maxDist;
    }
}
