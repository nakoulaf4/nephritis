package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.entity.EntityQueryIndex;
import me.nakoulaf4.nephritis.world.SectionVersionStamp;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
//? if >=1.21.11 {
/*import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
*///? } else {
import net.minecraft.world.entity.projectile.AbstractArrow;
//? }
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = AbstractArrow.class, priority = 900)
public abstract class ArrowStuckCacheMixin {
    //? if >=1.21.4 {
    /*@Shadow public abstract boolean isInGround();
    *///? } else {
    @Shadow protected boolean inGround;
    //? }

    @Unique private double nephritis$sfX = Double.NaN;
    @Unique private double nephritis$sfY;
    @Unique private double nephritis$sfZ;
    @Unique private int nephritis$sfCx;
    @Unique private int nephritis$sfSy;
    @Unique private int nephritis$sfCz;
    @Unique private int nephritis$sfVer = -1;
    @Unique private SectionVersionStamp nephritis$sfStamp;
    @Unique private boolean nephritis$sfValid;

    @Inject(method = "shouldFall()Z", at = @At("HEAD"), cancellable = true)
    private void nephritis$cachedStuckShouldFall(CallbackInfoReturnable<Boolean> cir) {
        Entity self = (Entity) (Object) this;
        //? if >=1.21.4 {
        /*boolean grounded = this.isInGround();
        *///? } else {
        boolean grounded = this.inGround;
        //? }
        if (!grounded || self.noPhysics) {
            this.nephritis$sfValid = false;
            return;
        }
        if (!(self.level() instanceof ServerLevel sl)) return;
        double x = self.getX(), y = self.getY(), z = self.getZ();
        if (this.nephritis$sfValid && x == this.nephritis$sfX && y == this.nephritis$sfY && z == this.nephritis$sfZ) {
            boolean blocksUnchanged;
            if (this.nephritis$sfVer > 0) {
                blocksUnchanged = SectionVersionStamp.singleSectionVersion(sl, this.nephritis$sfCx, this.nephritis$sfSy, this.nephritis$sfCz) == this.nephritis$sfVer;
            } else {
                blocksUnchanged = this.nephritis$sfStamp != null && this.nephritis$sfStamp.matches(sl);
            }
            if (blocksUnchanged) {
                cir.setReturnValue(false);
                return;
            }
        }
    }

    @Inject(method = "shouldFall()Z", at = @At("RETURN"))
    private void nephritis$recordStuckShouldFall(CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) {
            this.nephritis$sfValid = false;
            return;
        }
        Entity self = (Entity) (Object) this;
        //? if >=1.21.4 {
        /*if (!this.isInGround() || self.noPhysics) {
            this.nephritis$sfValid = false;
            return;
        }
        *///? } else {
        if (!this.inGround || self.noPhysics) {
            this.nephritis$sfValid = false;
            return;
        }
        //? }
        if (!(self.level() instanceof ServerLevel sl)) return;
        double x = self.getX(), y = self.getY(), z = self.getZ();
        if (!EntityQueryIndex.hasNoCollidables(sl)) {
            AABB checkBox = new AABB(x - 0.06D, y - 0.06D, z - 0.06D, x + 0.06D, y + 0.06D, z + 0.06D);
            if (!EntityQueryIndex.isProvablyEmptyForCollision(sl, self, checkBox)) {
                this.nephritis$sfValid = false;
                return;
            }
        }
        int minX = Mth.floor(x - 0.06D), maxX = Mth.floor(x + 0.06D);
        int minY = Mth.floor(y - 0.06D), maxY = Mth.floor(y + 0.06D);
        int minZ = Mth.floor(z - 0.06D), maxZ = Mth.floor(z + 0.06D);
        int cx0 = minX >> 4, cx1 = maxX >> 4;
        int cz0 = minZ >> 4, cz1 = maxZ >> 4;
        int sy0 = sl.getSectionIndex(minY), sy1 = sl.getSectionIndex(maxY);
        if (cx0 == cx1 && cz0 == cz1 && sy0 == sy1) {
            int ver = SectionVersionStamp.singleSectionVersion(sl, cx0, sy0, cz0);
            if (ver > 0) {
                this.nephritis$sfX = x;
                this.nephritis$sfY = y;
                this.nephritis$sfZ = z;
                this.nephritis$sfCx = cx0;
                this.nephritis$sfSy = sy0;
                this.nephritis$sfCz = cz0;
                this.nephritis$sfVer = ver;
                this.nephritis$sfStamp = null;
                this.nephritis$sfValid = true;
                return;
            }
        } else {
            SectionVersionStamp stamp = SectionVersionStamp.capture(sl, minX, minY, minZ, maxX, maxY, maxZ);
            if (stamp != null) {
                this.nephritis$sfX = x;
                this.nephritis$sfY = y;
                this.nephritis$sfZ = z;
                this.nephritis$sfVer = -1;
                this.nephritis$sfStamp = stamp;
                this.nephritis$sfValid = true;
                return;
            }
        }
        this.nephritis$sfValid = false;
    }
}
