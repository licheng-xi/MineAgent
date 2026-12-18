package local.mineagent;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.phys.*;
import local.mineagent.Route.Cell;

/** Exposed stone or a specifically requested exposed ore only. Retarget between blocks and independently check the inventory delta. */
final class Quarry {
    private final Drive d;
    private final Block target;
    private final Item resource;
    private final Set<BlockPos> ignored=new HashSet<>();
    private BlockPos focus;
    private int scans,wait,settled,age,attempts,removed,start,want;
    private double angle;
    private boolean active;
    Cell goal;
    Quarry(Minecraft m,Drive drive,int count,String op) {
        target=switch(op){case "ore"->Blocks.IRON_ORE;case "coal"->Blocks.COAL_ORE;default->Blocks.STONE;};
        resource=switch(op){case "ore"->Items.RAW_IRON;case "coal"->Items.COAL;default->Items.COBBLESTONE;};
        d=drive;start=Workshop.count(m,resource);
        want=Math.max(1,Math.min(16,count));angle=d.p.getYRot();
    }
    private boolean acceptable(Minecraft m,BlockPos pos) {
        Cell feet=d.feet();
        if(pos.getY()<feet.y() || pos.getY()>feet.y()+3 || ignored.contains(pos))return false;
        if(!m.level.getBlockState(pos).is(target) || !d.p.isWithinBlockInteractionRange(pos,0))return false;
        if(m.level.getBlockState(pos.above()).getBlock() instanceof FallingBlock)return false;
        for(var dir:Direction.values())if(!m.level.getBlockState(pos.relative(dir)).getFluidState().isEmpty())return false;
        return Timber.hit(Timber.see(m,d.p.getEyePosition(),Vec3.atCenterOf(pos)),pos);
    }
    private BlockPos surface(Minecraft m) {
        var eye=d.p.getEyePosition();
        BlockPos best=null;double min=Double.POSITIVE_INFINITY;
        for(int off=-32;off<=32;off+=5)for(int p:new int[]{0,14,30,-14,-27,44}){
            var hit=Timber.see(m,eye,eye.add(Vec3.directionFromRotation(p,d.p.getYRot()+off).scale(5)));
            if(hit.getType()!=HitResult.Type.BLOCK)continue;
            var b=hit.getBlockPos();
            double score=eye.distanceToSqr(Vec3.atCenterOf(b))+.04*Math.abs(off);
            if(score<min && acceptable(m,b)){best=b;min=score;}
        }
        return best;
    }
    private Cell drop(Minecraft m){
        var terrain=new Terrain(m.level);
        for(var e:m.level.entitiesForRendering()) {
            if(e instanceof ItemEntity item && item.getItem().is(resource) &&
                d.p.distanceToSqr(e)<36 && d.p.hasLineOfSight(e)) {
                Cell c=Cell.at(e.getX(),e.getY(),e.getZ());
                if(terrain.stand(c) && Math.abs(c.y()-d.feet().y())<=1)return c;
            }
        }
        return null;
    }
    String step(Minecraft m){
        int total=Workshop.count(m,resource)-start;
        if(total>=want)return target==Blocks.STONE?"stone_gathered":"ore_gathered";
        if(Recipes.empty(m)==0)return "bag_full";
        if(wait-->0)return null;
        if(++age>2400)return "stone_timeout";
        if(goal!=null){
            var result=d.go(m,goal,.82,false);
            if(result!=Drive.Result.MOVING || ++attempts>80) {
                goal=null;attempts=0;d.idle(m);d.clearRoute();wait=8;
            }
            return null;
        }
        if(!d.p.onGround())return "unstable";
        int slot=Recipes.readySlot(m,s->(s.is(Items.IRON_PICKAXE)||target!=Blocks.IRON_ORE && s.is(Items.WOODEN_PICKAXE)||s.is(Items.STONE_PICKAXE))
                                      && s.getMaxDamage()-s.getDamageValue()>1);
        if(slot==-2){wait=3;return null;}
        if(slot<0)return target==Blocks.IRON_ORE?"need_stone_pick":"need_pickaxe";
        if(d.p.getInventory().getSelectedSlot()!=slot) {
            d.p.getInventory().setSelectedSlot(slot);wait=3;return null;
        }
        if(focus==null) {
            if(removed>total && scans<4) {
                goal=drop(m);
                if(goal!=null){scans++;return null;}
            }
            if(removed>=want+2)return "unreachable_drops";
            focus=surface(m);
            if(focus==null) {
                if(scans++>=50)return target==Blocks.STONE?(total>0?"partial_stone":"no_stone_face"):(total>0?"partial_ore":"no_ore_face");
                if(scans%5==1)angle+=41;
                d.yaw=angle;d.pitch=8;return null;
            }
            attempts=settled=scans=0;active=false;
        }
        if(!m.level.getBlockState(focus).is(target)) {
            d.idle(m);
            if(!active || !m.level.getBlockState(focus).isAir())return "target_changed";
            removed++;focus=null;attempts=0;wait=9;angle=d.p.getYRot();return null;
        }
        if(!acceptable(m,focus) || ++attempts>90) {
            d.idle(m);ignored.add(focus);focus=null;return null;
        }
        var v=Vec3.atCenterOf(focus);d.aim(v.x,v.y,v.z);
        boolean on=Timber.hit(m.hitResult,focus) && Timber.hit(d.p.pick(d.p.blockInteractionRange(),1,false),focus);
        settled=on?settled+1:0;
        if(settled>=2)active=true;
        d.keys(m,false,false,false,settled>=2);
        return null;
    }
}
