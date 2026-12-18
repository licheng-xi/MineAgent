package local.mineagent;

import java.util.*;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.*;
import local.mineagent.Route.Cell;

/** Bounded grass collection, seeds on visible tillable soil, and ripe wheat only.
 * All block changes require a real, current crosshair hit and a subsequent observation. */
final class Farm {
    static final class Field {
        final Set<BlockPos> known=new LinkedHashSet<>();
        private int last=-1;
        private Map<String,Object> snapshot=Map.of();
        private List<Cell> positions=List.of();
        List<Cell> positions(){return positions;}
        void remember(BlockPos p){
            if(known.size()>=64 || !known.add(p.immutable()))return;
            positions=known.stream().map(b->new Cell(b.getX(),b.getY(),b.getZ())).toList();
            last=-1;
        }
        void observe(Minecraft m,Drive d) {
            var base=d.p.blockPosition();var eye=d.p.getEyePosition();
            for(var p:BlockPos.betweenClosed(base.offset(-7,-1,-7),base.offset(7,1,7))){
                if(known.contains(p) || !m.level.getBlockState(p).is(Blocks.WHEAT))continue;
                if(Timber.hit(Timber.see(m,eye,Vec3.atCenterOf(p).add(0,-.445,0)),p))remember(p);
            }
        }
        Map<String,Object> summary(Minecraft m){
            if(last>=0 && m.player.tickCount-last<20)return snapshot;
            last=m.player.tickCount;
            int[] ages=new int[8];
            int wet=0,missing=0,outside=0;
            for(var p:known){
                if(m.level.getChunkSource().getChunkNow(p.getX()>>4,p.getZ()>>4)==null){outside++;continue;}
                var b=m.level.getBlockState(p);
                if(!b.is(Blocks.WHEAT)){missing++;continue;}
                ages[b.getValue(CropBlock.AGE)]++;
                var below=m.level.getBlockState(p.below());
                if(below.is(Blocks.FARMLAND) && below.getValue(BlockStateProperties.MOISTURE)>0)wet++;
            }
            var center=known.iterator().next();
            return snapshot=Map.of("anchor",new Cell(center.getX(),center.getY(),center.getZ()),
              "stages",ages,"wet",wet,"ripe",ages[7],"count",known.size()-missing-outside,"outside",outside);
        }
    }
    private final Drive d;
    private final Field field;
    private final String op;
    private final boolean seed,sow;
    private final int count,start;
    private final Cell home,origin;
    private final Set<BlockPos> skip=new HashSet<>();
    private final Set<Integer> dropped=new HashSet<>();
    private final Set<Cell> visited=new HashSet<>();
    private BlockPos focus;
    private int pause,age,attempts,cut,planted,travel,dropId=-1,roams,grace;
    private boolean pressed;
    String task="find";
    Cell goal;
    Farm(Minecraft m,Drive drive,Field field,String op,int count,Cell home) {
        d=drive;this.field=field;this.op=op;this.home=home;this.count=count;
        seed=op.equals("seeds");sow=op.equals("sow");origin=d.feet();
        start=amount(m);
    }
    private int amount(Minecraft m){return Workshop.count(m,seed||sow?Items.WHEAT_SEEDS:Items.WHEAT);}
    Map<String,Object> progress(){return Map.of("cut",cut,"planted",planted,"want",count,"moves",roams);}
    private static boolean weeds(BlockState v){return v.is(Blocks.SHORT_GRASS)||v.is(Blocks.TALL_GRASS);}
    private static boolean ripe(BlockState v){return v.is(Blocks.WHEAT) && ((CropBlock)v.getBlock()).isMaxAge(v);}
    private boolean useful(BlockState v){return seed?weeds(v):ripe(v);}
    private boolean eligible(Minecraft m,BlockPos b){
        if(skip.contains(b))return false;
        var v=m.level.getBlockState(b);
        if(!sow)return useful(v);
        if(!v.isAir() || !m.level.getBlockState(b.above()).isAir())return false;
        if(b.getY()!=d.feet().y() || !m.level.canSeeSky(b))return false;
        var ground=m.level.getBlockState(b.below());
        if(!ground.is(Blocks.GRASS_BLOCK) && !ground.is(Blocks.DIRT) && !ground.is(Blocks.FARMLAND))return false;
        Cell spot=new Cell(b.getX(),b.getY(),b.getZ());
        if(home!=null && (home.distance(spot)<2.8 || home.x()==spot.x() && Math.abs(home.z()-spot.z())<6))return false;
        if(spot.distance(d.p.getX(),d.p.getZ())<1.35)return false;
        return true;
    }
    private Vec3 aim(BlockPos b,BlockState v){
        if(sow)return Vec3.atCenterOf(b.below()).add(0,.395,0);
        return Vec3.atCenterOf(b).add(0,v.is(Blocks.WHEAT)?-.05:-.16,0);
    }
    private boolean seen(Minecraft m,BlockPos b) {
        var p=sow?b.below():b;
        var h=Timber.see(m,d.p.getEyePosition(),aim(b,m.level.getBlockState(b)));
        return Timber.hit(h,p) && (!sow || h.getDirection()==Direction.UP);
    }
    private BlockPos find(Minecraft m) {
        var me=d.p.blockPosition();
        BlockPos best=null;double score=Double.POSITIVE_INFINITY;
        for(var p:BlockPos.betweenClosed(me.offset(-4,-1,-4),me.offset(4,1,4))) {
            if(!eligible(m,p) || !d.p.isWithinBlockInteractionRange(sow?p.below():p,0))continue;
            double x=p.getX()+.5-d.p.getX(),z=p.getZ()+.5-d.p.getZ();
            double range=Math.hypot(x,z);
            if(range>(sow?3.75:4.05))continue;
            double rank=range+.021*Math.abs(Route.wrap(Route.yaw(x,z)-d.p.getYRot()));
            if(sow) {
                if((p.getZ()&1)!=0)rank+=4;
                if(m.level.getBlockState(p.below()).is(Blocks.FARMLAND))rank-=3;
                if(field.known.contains(p.west())||field.known.contains(p.east()))rank-=2;
            }
            if(rank<score && seen(m,p)){score=rank;best=p.immutable();}
        }
        return best;
    }
    private boolean walkToDrop(Minecraft m) {
        var t=new Terrain(m.level);double nearest=Double.POSITIVE_INFINITY;
        int id=-1;Cell dest=null;
        for(var entity:m.level.entitiesForRendering()) {
            if(!(entity instanceof ItemEntity i) || !i.isAlive() || dropped.contains(i.getId()) ||
                !i.getItem().is(seed?Items.WHEAT_SEEDS:Items.WHEAT) || d.p.distanceToSqr(i)>64 ||
                !d.p.hasLineOfSight(i))continue;
            Cell center=Cell.at(i.getX(),i.getY()+.09,i.getZ());
            for(int[] off:new int[][]{{0,0},{1,0},{-1,0},{0,1},{0,-1}}) {
                Cell c=center.offset(off[0],0,off[1]);
                if(!t.stand(c) || Math.abs(c.y()-d.feet().y())>1 || c.distance(i.getX(),i.getZ())>1.29)continue;
                double score=d.feet().distance(c)+3*c.distance(i.getX(),i.getZ());
                if(score<nearest){nearest=score;dest=c;id=i.getId();}
            }
        }
        if(dest==null)return false;
        goal=dest;dropId=id;travel=0;task="pickup";return true;
    }
    private boolean roam(Minecraft m){
        if(++roams>(seed?14:5))return false;
        var t=new Terrain(m.level);var me=d.feet();visited.add(me);
        double best=-100;Cell chosen=null;
        for(int k=0;k<16;k++) {
            var angle=k*Math.PI/8;
            Cell prev=me;
            for(int n=1;n<=6;n++) {
                var c=t.support(Cell.at(d.p.getX()+n*Math.sin(angle),prev.y(),d.p.getZ()+n*Math.cos(angle)));
                if(c==null || !c.equals(prev) && !t.step(prev,c) || c.distance(origin)>13)break;
                prev=c;if(n<3 || visited.contains(c))continue;
                double dist=visited.stream().mapToDouble(a->c.distance(a)).min().orElse(0);
                double value=Math.min(5,dist)-.15*c.distance(origin)-1.5*Math.abs(c.y()-origin.y());
                if(seed && weeds(m.level.getBlockState(Terrain.pos(c))))value+=2;
                if(value>best){best=value;chosen=c;}
            }
        }
        if(chosen==null)return false;
        goal=chosen;task="move";travel=0;dropId=-1;return true;
    }
    private void reset(Minecraft m,boolean exclude){
        if(exclude && focus!=null)skip.add(focus);
        focus=null;d.idle(m);pressed=false;age=attempts=0;task="find";
    }
    private boolean select(Minecraft m,Predicate<ItemStack> acceptable){
        int slot=Recipes.readySlot(m,acceptable);
        if(slot==-2){pause=3;return false;}
        if(slot<0)return false;
        if(slot==d.p.getInventory().getSelectedSlot())return true;
        d.p.getInventory().setSelectedSlot(slot);pause=2;return false;
    }
    private String plant(Minecraft m,Camp camp){
        var b=m.level.getBlockState(focus);
        if(b.is(Blocks.WHEAT)) {
            if(pressed){planted++;field.remember(focus);}
            reset(m,true);return null;
        }
        if(!eligible(m,focus) || !seen(m,focus)){reset(m,true);return null;}
        var soil=focus.below();
        boolean ready=m.level.getBlockState(soil).is(Blocks.FARMLAND);
        task=ready?"plant":"till";
        if(ready) {
            if(!select(m,s->s.is(Items.WHEAT_SEEDS)))return pause>0?null:"need_seeds";
        }else {
            if(!select(m,s->s.is(Items.WOODEN_HOE)||s.is(Items.STONE_HOE)))return pause>0?null:"need_hoe";
        }
        if(!camp.point(m,soil,Direction.UP))return null;
        if(++attempts>4){reset(m,true);return null;}
        camp.click(m);pressed=ready;pause=ready?4:2;return null;
    }
    private String breakPlant(Minecraft m) {
        var v=m.level.getBlockState(focus);
        if(!useful(v)) {
            if(pressed && v.isAir()){cut++;grace=0;}
            reset(m,true);pause=2;return null;
        }
        if(!seen(m,focus)){reset(m,true);return null;}
        if(!select(m,s->s.is(Items.STICK)||s.is(Items.DIRT)||s.is(Items.WHEAT_SEEDS)||s.is(Items.OAK_LOG))){
            if(pause>0)return null;
            int i=0;while(i<9 && !d.p.getInventory().getItem(i).isEmpty())i++;
            if(i==9)return "need_free_hand";
            if(d.p.getInventory().getSelectedSlot()!=i){d.p.getInventory().setSelectedSlot(i);pause=2;return null;}
        }
        Vec3 target=aim(focus,v);
        d.aim(target.x,target.y,target.z);
        boolean match=Timber.hit(m.hitResult,focus) && Timber.hit(d.p.pick(d.p.blockInteractionRange(),1,false),focus);
        task=match?"collect":"aim";
        if(match && !pressed){pressed=true;d.keys(m,false,false,false,true);}
        else {
            d.idle(m);
            if(pressed && ++attempts>5){attempts=0;pressed=false;}
        }
        return null;
    }
    String step(Minecraft m,Camp camp){
        if(pause-->0)return null;
        if(sow && planted>=count)return "sown";
        if(!sow && amount(m)-start>=count)return seed?"seeds_collected":"harvested";
        if(Recipes.empty(m)<2)return "bag_full";
        if(goal!=null) {
            var r=d.go(m,goal,dropId>=0?.40:.8,false);
            if(r!=Drive.Result.MOVING || ++travel>95) {
                if(dropId>=0)dropped.add(dropId);
                d.idle(m);d.clearRoute();goal=null;dropId=-1;pause=7;
            }
            return null;
        }
        if(!d.p.onGround() || d.p.getDeltaMovement().horizontalDistance()>.035){d.idle(m);return null;}
        if(focus==null){
            if(!sow && walkToDrop(m))return null;
            if(seed && cut>=Math.min(250,count*22+10))return "seed_limit";
            if(sow && amount(m)==0)return planted>0?"partial_sow":"need_seeds";
            focus=find(m);age=0;
            if(focus==null){
                if(!sow && grace++<2){pause=5;return null;}
                if(!seed && !sow)return amount(m)>start?"partial_harvest":"no_ripe_crop";
                if(roam(m))return null;
                return sow?(planted>0?"partial_sow":"no_plot"):"no_more_grass";
            }
        }
        if(++age>65 || !d.p.isWithinBlockInteractionRange(sow?focus.below():focus,0)){
            reset(m,true);return null;
        }
        return sow?plant(m,camp):breakPlant(m);
    }
}
