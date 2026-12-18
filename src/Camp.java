package local.mineagent;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.*;
import local.mineagent.Route.Cell;

/** A temporary one-player shelter. All interactions go through the displayed crosshair. */
final class Camp {
    private static final Direction[] sides={Direction.NORTH,Direction.EAST,Direction.WEST,Direction.SOUTH};
    final Drive d;
    private final Set<Cell> misses=new HashSet<>();
    Cell site;
    BlockPos floorSpot;
    int wall,wait,settle,attempts,age,stuck;
    private BlockPos pending,looking;
    boolean table;
    private final Set<BlockPos> placed=new HashSet<>();
    Camp(Drive drive){d=drive;}
    BlockPos tableSpot(){return floorSpot.east().south();}
    private static boolean natural(Minecraft m,BlockPos p) {
        var s=m.level.getBlockState(p);
        return Terrain.soil(s)||s.is(Blocks.STONE)||s.is(Blocks.GRAVEL)||s.is(Blocks.SAND);
    }
    private static boolean grass(Minecraft m,BlockPos p) {
        var v=m.level.getBlockState(p);
        return v.is(Blocks.SHORT_GRASS)||v.is(Blocks.TALL_GRASS)||v.is(Blocks.FERN);
    }
    private boolean suitable(Minecraft m,Cell candidate,Terrain t) {
        for(int i=-1;i<=1;i++)for(int j=-1;j<=1;j++) {
            if(i!=0 && j!=0 && !(i==1 && j==1))continue;
            Cell col=candidate.offset(i,0,j);
            BlockPos bottom=Terrain.pos(col);
            if(!t.stand(col) || !natural(m,bottom.below()) ||
               !t.clear(col.offset(0,2,0)) || !t.clear(col.offset(0,3,0)))return false;
            if(!m.level.getBlockState(bottom).isAir() && !grass(m,bottom))return false;
            if(!m.level.getBlockState(bottom.above()).isAir() && !grass(m,bottom.above()))return false;
        }
        return true;
    }
    boolean choose(Minecraft m) {
        var t=new Terrain(m.level);
        Cell p=d.feet();
        double score=Double.POSITIVE_INFINITY;
        Cell best=null;
        for(int radius=0;radius<=8;radius++)for(int x=-radius;x<=radius;x++) for(int z=-radius;z<=radius;z++) {
            if(Math.max(Math.abs(x),Math.abs(z))!=radius)continue;
            Cell c=t.support(p.offset(x,0,z));
            if(c==null || misses.contains(c) || !suitable(m,c,t))continue;
            BlockPos b=Terrain.pos(c);
            if(radius>1 && Timber.see(m,d.p.getEyePosition(),Vec3.atCenterOf(b.above(2))).getType()==HitResult.Type.BLOCK) continue;
            double value=c.distance(d.p.getX(),d.p.getZ());
            if(grass(m,b.east().south()))value+=9;
            if(grass(m,b))value+=4;
            for(var side:sides)if(grass(m,b.relative(side)))value+=2;
            if(value<score && fireSafe(m,b)){best=c;score=value;}
        }
        if(best==null)return false;
        site=best;floorSpot=Terrain.pos(best);age=stuck=0;return true;
    }
    private boolean fireSafe(Minecraft m,BlockPos p) {
        for(var q:BlockPos.betweenClosed(p.offset(-4,-1,-4),p.offset(4,2,4))) {
            var v=m.level.getBlockState(q);
            if(v.is(Blocks.LAVA) || v.is(Blocks.FIRE) || v.is(Blocks.SOUL_FIRE))return false;
        }
        return true;
    }
    String approach(Minecraft m){
        if(++age>220){misses.add(site);site=null;return "retry";}
        double dist=site.distance(d.p.getX(),d.p.getZ());
        if(!d.feet().equals(site) || !d.p.onGround()){
            var res=d.go(m,site,.46,false);
            if(res==Drive.Result.STUCK || res==Drive.Result.NO_ROUTE) {
                misses.add(site);site=null;return "retry";
            }
            return null;
        }
        if(dist>.265) {
            d.yaw=Route.yaw(site.x()+.5-d.p.getX(),site.z()+.5-d.p.getZ());d.pitch=16;
            boolean forward=Math.abs(Route.wrap(d.yaw-d.p.getYRot()))<12;
            d.keys(m,forward,false,false,false);
            return null;
        }
        d.idle(m);
        if(d.p.getDeltaMovement().horizontalDistance()>.02)return null;
        if(!d.feet().equals(site) || !suitable(m,site,new Terrain(m.level))) {
            misses.add(site);site=null;return "retry";
        }
        return "done";
    }
    String placeTable(Minecraft m){return place(m,tableSpot(),Direction.UP,true);}
    String useTable(Minecraft m,Recipes recipes){
        if(!m.level.getBlockState(tableSpot()).is(Blocks.CRAFTING_TABLE))return "table_missing";
        if(recipes.owns(m)){attempts=0;settle=0;return "done";}
        if(wait-->0)return null;
        if(!point(m,tableSpot(),Direction.UP))return null;
        if(++attempts>2)return "table_busy";
        recipes.expect();
        click(m);
        wait=9;return null;
    }
    boolean point(Minecraft m,BlockPos b,Direction face) {
        if(!b.equals(looking)){looking=b;settle=0;}
        Vec3 target=Vec3.atCenterOf(b).add(face.getStepX()*.49,face.getStepY()*.49,face.getStepZ()*.49);
        d.aim(target.x,target.y,target.z);
        boolean match=m.hitResult instanceof BlockHitResult h && Timber.hit(h,b) &&
            h.getDirection()==face && Timber.hit(d.p.pick(d.p.blockInteractionRange(),1,false),b) &&
            d.p.isWithinBlockInteractionRange(b,0);
        if(!match){settle=0;return false;}
        return ++settle>=2;
    }
    void click(Minecraft m) {
        if(!(m.hitResult instanceof BlockHitResult h))return;
        var item=d.p.getMainHandItem();
        var anim=item.getInteractAnimation();
        int count=item.getCount();
        var r=m.gameMode.useItemOn(d.p,InteractionHand.MAIN_HAND,h);
        if(r instanceof net.minecraft.world.InteractionResult.Success success &&
           success.swingSource()==net.minecraft.world.InteractionResult.SwingSource.PREDICTED) {
            d.p.swing(InteractionHand.MAIN_HAND,anim,false);
            if(item.getCount()!=count)d.p.itemUsed(InteractionHand.MAIN_HAND);
        }
    }
    private String place(Minecraft m,BlockPos dest,Direction face,boolean bench) {
        if(wait-->0)return null;
        if(pending!=null) {
            var s=m.level.getBlockState(pending);
            if(bench?s.is(Blocks.CRAFTING_TABLE):s.is(BlockTags.PLANKS)) {
                placed.add(pending);pending=null;attempts=0;settle=0;looking=null;
                if(bench)table=true;
                return "done";
            }
            if(!s.isAir() && !grass(m,pending))return "site_changed";
            pending=null;
        }
        boolean plant=face==Direction.UP && grass(m,dest);
        if(!m.level.getBlockState(dest).isAir() && !plant)return "obstructed";
        int slot=Recipes.readySlot(m,s->bench?s.is(Items.CRAFTING_TABLE):s.is(ItemTags.PLANKS));
        if(slot==-2){wait=3;return null;}
        if(slot==-1)return "material_not_in_hotbar";
        if(d.p.getInventory().getSelectedSlot()!=slot){
            d.p.getInventory().setSelectedSlot(slot);wait=2;return null;
        }
        BlockPos support=dest.relative(face.getOpposite());
        if(plant) {
            d.aim(dest.getX()+.5,dest.getY()+.18,dest.getZ()+.5);
            if(!Timber.hit(m.hitResult,dest) || !Timber.hit(d.p.pick(d.p.blockInteractionRange(),1,false),dest))return null;
        } else if(!point(m,support,face))return null;
        if(++attempts>3)return "placement_failed";
        click(m);pending=dest;wait=4;
        return null;
    }
    private boolean reuse;
    boolean resumeShelter(Minecraft m,Cell center) {
        if(!d.feet().equals(center) || !m.level.getBlockState(Terrain.pos(center).east().south()).is(Blocks.CRAFTING_TABLE))
            return false;
        floorSpot=Terrain.pos(center);site=center;
        if(!enclosed(m) || !m.level.getBlockState(floorSpot.south().above(2)).is(BlockTags.PLANKS)){
            floorSpot=null;site=null;return false;
        }
        placed.add(floorSpot.north());placed.add(floorSpot.north().above());
        wall=10;table=true;return true;
    }
    boolean reusable(Minecraft m) {
        if(floorSpot==null || !m.level.getBlockState(floorSpot.above(2)).is(BlockTags.PLANKS) ||
           !m.level.getBlockState(floorSpot.south().above(2)).is(BlockTags.PLANKS))return false;
        for(int i=0;i<2;i++){
            if(!m.level.getBlockState(floorSpot.north().above(i)).isAir())return false;
            for(int j=1;j<4;j++)
                if(!m.level.getBlockState(floorSpot.relative(sides[j]).above(i)).is(BlockTags.PLANKS))return false;
        }
        return true;
    }
    void reseal() {
        reuse=true;wall=exitIndex=settle=wait=attempts=0;pending=looking=null;
    }
    boolean opened(){return exitIndex==2;}
    String build(Minecraft m) {
        boolean top=wall==8;
        if(top && d.jump)d.idle(m);
        if(d.p.blockPosition().getX()!=site.x() || d.p.blockPosition().getZ()!=site.z())return "moved";
        BlockPos dest;
        Direction face=Direction.UP;
        if(wall<8)dest=floorSpot.relative(sides[wall/2]).above(wall%2);
        else if(top) {
            dest=floorSpot.south().above(2);
            if(pending==null && wait<=0 && d.p.onGround()) {
                d.aim(dest.getX()+.5,dest.getY(),dest.getZ()+.5);
                if(Math.abs(Route.wrap(d.p.getYRot()-d.yaw))<3 && Math.abs(d.p.getXRot()-d.pitch)<4) {
                    if(++stuck>5)return "roof_unreachable";
                    d.keys(m,false,false,true,false);
                }
                return null;
            }
        } else {dest=floorSpot.above(2);face=Direction.NORTH;}
        var r=place(m,dest,face,false);
        if("done".equals(r)){
            wall++;
            if(reuse && wall==2){reuse=false;wall=10;}
            if(wall==10)return "done";
            wait=4;stuck=0;return null;
        }
        return r;
    }
    boolean enclosed(Minecraft m) {
        if(!m.level.getBlockState(floorSpot.above(2)).is(BlockTags.PLANKS))return false;
        for(var side:sides)for(int i=0;i<=1;i++)
            if(!m.level.getBlockState(floorSpot.relative(side).above(i)).is(BlockTags.PLANKS))return false;
        return d.feet().equals(site);
    }
    private int exitIndex;
    String open(Minecraft m) {
        if(wait-->0)return null;
        var b=floorSpot.north().above(1-exitIndex);
        if(!placed.contains(b))return "unknown_block";
        if(m.level.getBlockState(b).isAir()) {
            d.idle(m);wait=5;
            if(++exitIndex==2)return "done";
            return null;
        }
        if(!m.level.getBlockState(b).is(BlockTags.PLANKS))return "site_changed";
        var center=Vec3.atCenterOf(b);
        d.aim(center.x,center.y,center.z);
        boolean dig=Timber.hit(m.hitResult,b) && Timber.hit(d.p.pick(d.p.blockInteractionRange(),1,false),b);
        d.keys(m,false,false,false,dig);
        return null;
    }
}
