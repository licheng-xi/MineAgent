package local.mineagent;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;

/** One torch on the current support or one item from the ordinary food whitelist. */
final class Provisions {
    private final Drive d;
    private int wait,attempts,before,food;
    private BlockPos ground;
    private boolean started;
    Provisions(Drive d){this.d=d;}
    private static boolean meal(ItemStack s) {
        return s.is(Items.BREAD) || s.is(Items.BAKED_POTATO) || s.is(Items.COOKED_BEEF) ||
               s.is(Items.COOKED_CHICKEN) || s.is(Items.COOKED_MUTTON) || s.is(Items.COOKED_PORKCHOP) ||
               s.is(Items.COOKED_COD) || s.is(Items.COOKED_SALMON) || s.is(Items.APPLE) ||
               s.is(Items.CARROT) || s.is(Items.MELON_SLICE);
    }
    String eat(Minecraft m) {
        if(wait-->0)return null;
        if(started) {
            if(d.p.isUsingItem())return null;
            d.use(m,false);
            return d.p.getFoodData().getFoodLevel()>food && Recipes.amount(m,Provisions::meal)<before?"fed":"food_interrupted";
        }
        food=d.p.getFoodData().getFoodLevel();
        if(food>=20)return "already_full";
        int slot=Recipes.readySlot(m,Provisions::meal);
        if(slot==-2){wait=4;return null;}
        if(slot<0)return "need_food";
        if(d.p.getInventory().getSelectedSlot()!=slot){d.p.getInventory().setSelectedSlot(slot);wait=3;return null;}
        before=Recipes.amount(m,Provisions::meal);
        d.use(m,true);m.gameMode.useItem(d.p,InteractionHand.MAIN_HAND);
        started=d.p.isUsingItem();
        if(!started){d.use(m,false);return "cannot_eat";}
        wait=3;return null;
    }
    String light(Minecraft m,Camp camp){
        if(wait-->0)return null;
        if(ground==null){ground=d.p.blockPosition().below();before=Workshop.count(m,Items.TORCH);}
        if(!d.p.onGround() || !ground.equals(d.p.blockPosition().below()))return "unstable";
        var b=m.level.getBlockState(ground.above());
        if(b.is(Blocks.TORCH))return Workshop.count(m,Items.TORCH)<before?"illuminated":"already_lit";
        if(!b.isAir())return "need_clear_floor";
        var floor=m.level.getBlockState(ground);
        if(!floor.isCollisionShapeFullBlock(m.level,ground) || floor.is(Blocks.CRAFTING_TABLE) ||
            floor.is(Blocks.FURNACE) || m.level.getBlockEntity(ground)!=null)return "unsafe_support";
        int slot=Recipes.readySlot(m,s->s.is(Items.TORCH));
        if(slot==-2){wait=4;return null;}
        if(slot<0)return "need_torch";
        if(d.p.getInventory().getSelectedSlot()!=slot){d.p.getInventory().setSelectedSlot(slot);wait=3;return null;}
        if(!camp.point(m,ground,Direction.UP))return null;
        if(++attempts>2)return "light_failed";
        camp.click(m);wait=6;return null;
    }
}
