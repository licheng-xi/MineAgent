package local.mineagent;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import local.mineagent.Route.Cell;

/** Mine one adjacent column and walk onto it. Leave four blocks of clearance
 * on stairs so the ordinary jump planner can also walk the route backwards. */
final class Excavation {
    private static final Direction[] SIDES={Direction.NORTH,Direction.EAST,Direction.SOUTH,Direction.WEST};
    private final Drive d;
    private final Direction dir;
    private final int count,dy;
    private final Cell origin;
    private Cell current;
    private BlockPos focus;
    private BlockState initial;
    private int wait,age,steady,done,cleared,walkTime;
    private boolean swung,walking;
    String task="check";
    Cell goal;
    Excavation(Drive drive,int steps,int facing,boolean down) {
        d=drive;dir=SIDES[facing];count=steps;dy=down?-1:0;
        current=origin=d.feet();goal=next();
    }
    private Cell next() {return current.offset(dir.getStepX(),dy,dir.getStepZ());}
    Map<String,Object> progress() {
        return Map.of("origin",origin,"feet",current,"steps",done,"blocks",cleared,"face",dir.getName(),"down",dy<0);
    }
    private static boolean earth(BlockState b){
        return b.is(Blocks.GRASS_BLOCK)||b.is(Blocks.DIRT)||b.is(Blocks.COARSE_DIRT)||b.is(Blocks.PODZOL)||
               b.is(Blocks.ROOTED_DIRT)||b.is(Blocks.MOSS_BLOCK);
    }
    private static boolean rock(BlockState b){
        return b.is(Blocks.STONE)||b.is(Blocks.ANDESITE)||b.is(Blocks.GRANITE)||b.is(Blocks.DIORITE)||
               b.is(Blocks.TUFF)||b.is(Blocks.COAL_ORE)||b.is(Blocks.IRON_ORE)||b.is(Blocks.COPPER_ORE);
    }
    private static boolean stable(Minecraft m,BlockPos target) {
        if(m.level.getBlockState(target.above()).getBlock() instanceof FallingBlock)return false;
        for(var side:Direction.values()) {
            var b=m.level.getBlockState(target.relative(side));
            if(!b.getFluidState().isEmpty() || b.is(Blocks.FIRE) || b.is(Blocks.MAGMA_BLOCK)
                || b.is(Blocks.POINTED_DRIPSTONE) || b.is(Blocks.POWDER_SNOW))return false;
        }
        return true;
    }
    private int equip(Minecraft m,BlockState b) {
        if(earth(b)) {
            for(int i=0;i<9;i++)if(d.p.getInventory().getItem(i).isEmpty())return i;
            return Recipes.readySlot(m,s->s.is(Items.DIRT)||s.is(Items.COBBLESTONE)||s.is(Items.STICK));
        }
        int slot=Recipes.readySlot(m,s->(s.is(Items.IRON_PICKAXE)||s.is(Items.STONE_PICKAXE)) &&
                                   s.getMaxDamage()-s.getDamageValue()>2);
        if(slot!=-1 || b.is(Blocks.IRON_ORE) || b.is(Blocks.COPPER_ORE))return slot;
        return Recipes.readySlot(m,s->s.is(Items.WOODEN_PICKAXE) && s.getMaxDamage()-s.getDamageValue()>2);
    }
    private String cut(Minecraft m){
        var b=m.level.getBlockState(focus);
        if(b!=initial) {
            d.idle(m);
            if(!swung || !b.isAir())return "face_changed";
            cleared++;wait=5;focus=null;age=0;task="verify";return null;
        }
        if(!stable(m,focus) || !d.p.isWithinBlockInteractionRange(focus,0))return "unsafe_face";
        if(++age>100)return "aim_timeout";
        int slot=equip(m,b);
        if(slot==-2){wait=4;return null;}
        if(slot<0)return earth(b)?"need_free_hand":b.is(Blocks.IRON_ORE)||b.is(Blocks.COPPER_ORE)?"need_stone_pick":"need_pickaxe";
        if(d.p.getInventory().getSelectedSlot()!=slot) {
            d.idle(m);d.p.getInventory().setSelectedSlot(slot);wait=3;return null;
        }
        Vec3 target=Vec3.atCenterOf(focus).add(-dir.getStepX()*.43,0,-dir.getStepZ()*.43);
        if(!Timber.hit(Timber.see(m,d.p.getEyePosition(),target),focus))target=Vec3.atCenterOf(focus);
        if(!Timber.hit(Timber.see(m,d.p.getEyePosition(),target),focus))return "occluded";
        d.aim(target.x,target.y,target.z);
        boolean match=Timber.hit(m.hitResult,focus) && Timber.hit(d.p.pick(d.p.blockInteractionRange(),1,false),focus);
        steady=match?steady+1:0;swung|=steady>=2;
        task=steady>=2?"break":"aim";
        d.keys(m,false,false,false,steady>=2);
        return null;
    }
    private String advance(Minecraft m,Terrain t){
        task="advance";
        if(++walkTime>60 || !t.stand(goal) || !t.stand(current))return "step_blocked";
        if(!d.feet().equals(current) && (d.feet().x()!=goal.x() || d.feet().z()!=goal.z()))return "off_path";
        double dist=goal.distance(d.p.getX(),d.p.getZ());
        if(dist<.28 || d.feet().equals(goal) && walkTime>28 && dist<.42) {
            d.idle(m);
            if(!d.p.onGround() || d.p.getDeltaMovement().horizontalDistance()>.02)return null;
            if(!d.feet().equals(goal))return "landing_changed";
            current=goal;done++;walking=false;walkTime=0;wait=6;
            if(done==count){goal=null;task="finish";}else goal=next();
            return null;
        }
        d.yaw=Route.yaw(goal.x()+.5-d.p.getX(),goal.z()+.5-d.p.getZ());d.pitch=24;
        boolean forward=Math.abs(Route.wrap(d.yaw-d.p.getYRot()))<10;
        d.keys(m,forward && dist>.24,false,false,false);
        return null;
    }
    String step(Minecraft m) {
        if(wait-->0)return null;
        if(done==count)return "excavated";
        if(Recipes.empty(m)<2)return "bag_full";
        var t=new Terrain(m.level);
        if(walking)return advance(m,t);
        if(!d.p.onGround() || !d.feet().equals(current) || !t.stand(current))return "unstable";
        if(d.p.getDeltaMovement().horizontalDistance()>.02){d.idle(m);return null;}
        if(focus!=null)return cut(m);
        var support=goal.offset(0,-1,0);
        if(t.read(support)!=Terrain.FLOOR || m.level.getBlockState(Terrain.pos(support)).getBlock() instanceof FallingBlock)
            return "unsafe_landing";
        if(dy<0 && !t.clear(current.offset(0,3,0)))return "need_stair_headroom";
        for(int i=dy<0?3:1;i>=0;i--){
            Cell c=goal.offset(0,i,0);
            if(t.clear(c))continue;
            var pos=Terrain.pos(c);var b=m.level.getBlockState(pos);
            if(!earth(b)&&!rock(b))return "protected_face";
            if(!stable(m,pos))return "unsafe_face";
            focus=pos;initial=b;steady=age=0;swung=false;return cut(m);
        }
        if(!t.step(current,goal) || !t.step(goal,current))return "unsafe_return";
        walking=true;return advance(m,t);
    }
}
