package local.mineagent;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.*;
import local.mineagent.Route.Cell;

/** Opening goal: acquire enough logs for a bench plus a reserve. */
final class Timber {
    private enum Stage { SCAN, SEARCH, APPROACH, DIG, PICKUP, CRAFT, CHECK }
    private Stage stage=Stage.SCAN;
    private final Set<BlockPos> tried=new HashSet<>();
    private final List<Cell> visited=new ArrayList<>();
    private Cell landmark;
    private double bestLeaf;
    final Workshop bench=new Workshop();
    final Drive d;
    private final double originalHeading;
    private int age,sites,sweeps,settle,mine,wait,loose,level;
    private final int needed;
    private final Cell origin;
    private final boolean rawOnly;
    private double pan;
    private BlockPos root,focus;
    private Block wood;
    Cell goal;
    String action(){return stage.name().toLowerCase(Locale.ROOT);}
    Timber(Drive drive) {this(drive,4);}
    Timber(Drive drive,int needed) {
        this(drive,needed,false);
    }
    Timber(Drive drive,int needed,boolean rawOnly) {
        this.rawOnly=rawOnly;
        d=drive;origin=d.feet();this.needed=needed;originalHeading=pan=d.p.getYRot();
    }
    void change(Stage next) {
        stage=next;age=settle=mine=wait=0;focus=null;
        d.clearRoute();
    }
    static boolean hit(HitResult h,BlockPos q) {
        return h instanceof BlockHitResult b && b.getType()==HitResult.Type.BLOCK && b.getBlockPos().equals(q);
    }
    static BlockHitResult see(Minecraft m,Vec3 eye,Vec3 end) {
        return m.level.clip(new ClipContext(eye,end,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,m.player));
    }
    private BlockPos tree(Minecraft m,BlockPos seen) {
        var w=m.level;
        var block=w.getBlockState(seen);
        if(!block.is(BlockTags.OVERWORLD_NATURAL_LOGS))return null;
        Block type=block.getBlock();
        BlockPos base=seen;
        for(int i=0;i<5 && w.getBlockState(base.below()).is(type);i++) base=base.below();
        if(tried.contains(base) || !Terrain.soil(w.getBlockState(base.below())) ||
           !w.getBlockState(base.above()).is(type) || !w.getBlockState(base.above(2)).is(type))return null;
        boolean leaves=false;
        for(int i=0;i<9;i++) {
            BlockPos b=base.above(i);
            for(BlockPos n:new BlockPos[]{b,b.east(),b.west(),b.north(),b.south()}) {
                var v=w.getBlockState(n);
                if(v.is(Blocks.BEE_NEST) || v.is(Blocks.BEEHIVE))return null;
                if(v.is(BlockTags.LEAVES)) leaves=true;
            }
            if(!w.getBlockState(b).is(type))break;
        }
        return leaves?base:null;
    }
    private Cell stance(Minecraft m,BlockPos b) {
        Terrain t=new Terrain(m.level);
        double best=Double.POSITIVE_INFINITY;Cell dest=null;
        for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++) {
            if(x==0&&z==0 || Math.hypot(x,z)>2.3)continue;
            Cell c=new Cell(b.getX()+x,b.getY(),b.getZ()+z);
            if(!t.stand(c))continue;
            Vec3 eye=new Vec3(c.x()+.5,c.y()+1.62,c.z()+.5);
            if(!hit(see(m,eye,Vec3.atCenterOf(b.above())),b.above()))continue;
            double score=c.distance(d.p.getX(),d.p.getZ())+Math.abs(Math.hypot(x,z)-1.4)*1.55;
            if(!hit(see(m,eye,Vec3.atCenterOf(b)),b))score+=3;
            if(score<best){best=score;dest=c;}
        }
        return dest;
    }
    private boolean scan(Minecraft m) {
        // Ray fan in the viewing direction. Only a directly visible log can become a candidate.
        var eye=d.p.getEyePosition();
        double closest=Double.POSITIVE_INFINITY;
        BlockPos chosen=null;
        Set<BlockPos> sampled=new HashSet<>();
        for(int offset=-30;offset<31;offset+=3)for(int ang:new int[]{-16,-8,0,7,15,25}) {
            var end=eye.add(Vec3.directionFromRotation(ang,d.p.getYRot()+offset).scale(ang<=7?42:16));
            var h=see(m,eye,end);
            if(h.getType()!=HitResult.Type.BLOCK || !sampled.add(h.getBlockPos()))continue;
            var leaf=h.getBlockPos();
            if(stage==Stage.SCAN && m.level.getBlockState(leaf).is(BlockTags.LEAVES)){
                Cell c=new Cell(leaf.getX(),leaf.getY(),leaf.getZ());
                double dist=c.distance(d.p.getX(),d.p.getZ());
                if(dist>=7 && dist<bestLeaf && visited.stream().noneMatch(q->q.distance(c)<10)
                    && tried.stream().noneMatch(q->q.distSqr(leaf)<49)) {
                    landmark=c;bestLeaf=dist;
                }
            }
            if(eye.distanceToSqr(h.getLocation())>24*24)continue;
            var b=tree(m,h.getBlockPos());
            if(b==null) continue;
            double distance=eye.distanceToSqr(Vec3.atCenterOf(b));
            if(distance<closest){closest=distance;chosen=b;}
        }
        if(chosen==null)return false;
        tried.add(chosen);
        goal=stance(m,chosen);
        if(goal==null)return false;
        root=chosen;wood=m.level.getBlockState(root).getBlock();
        level=loose=0;
        change(Stage.APPROACH);return true;
    }
    private void again(Minecraft m) {
        d.idle(m);pan=d.p.getYRot();sweeps=0;
        change(Stage.SCAN);
    }
    void reset(Minecraft m){again(m);}
    private void finishTree(Minecraft m) {
        d.idle(m);goal=null;
        if(Workshop.logs(m)>=needed)change(Stage.CRAFT);else again(m);
    }
    private void mine(Minecraft m) {
        if(wait-->0)return;
        if(focus==null) {
            // Clear the two lowest blocks first, step under the canopy, then work upwards.
            int offset=level==0?1:level==1?0:level;
            BlockPos b=root.above(offset);
            if(level>=6 || !m.level.getBlockState(b).is(wood) ||
               !d.p.isWithinBlockInteractionRange(b,0) ||
               !hit(see(m,d.p.getEyePosition(),Vec3.atCenterOf(b)),b)) {
                finishTree(m);return;
            }
            focus=b;mine=settle=loose=0;
        }
        if(!m.level.getBlockState(focus).is(wood)) {
            d.idle(m);
            if(!m.level.getBlockState(focus).isAir() || mine<1) {again(m);return;}
            level++;focus=null;wait=5;
            if(level==2) {
                goal=new Cell(root.getX(),root.getY(),root.getZ());change(Stage.PICKUP);
            }
            return;
        }
        d.aim(focus.getX()+.5,focus.getY()+.5,focus.getZ()+.5);
        boolean target=hit(m.hitResult,focus) && hit(d.p.pick(d.p.blockInteractionRange(),1,false),focus)
              && Math.abs(Route.wrap(d.p.getYRot()-d.yaw))<2.4 && Math.abs(d.p.getXRot()-d.pitch)<2.4;
        if(target){settle++;loose=0;}else{settle=0;loose++;}
        if(loose>30 || mine>145 || !d.p.onGround()){again(m);return;}
        if(settle>=2)mine++;
        d.keys(m,false,false,false,settle>=2);
    }
    String step(Minecraft m) {
        age++;
        if(rawOnly && (stage==Stage.SEARCH || stage==Stage.SCAN) && origin.distance(d.feet())>31)
            return "wood_search_limit";
        switch(stage) {
            case SCAN -> {
                d.idle(m);
                if(age==1){visited.add(d.feet());landmark=null;bestLeaf=1000;goal=null;}
                if(Workshop.logs(m)>=needed){change(Stage.CRAFT);return null;}
                d.pitch=5;
                if(age%3==1 && scan(m))return null;
                if(age%5==0) {pan+=43;sweeps++;}
                d.yaw=pan;
                if(sweeps>=9) {
                    if(++sites>(rawOnly?3:12))return "no_visible_tree";
                    if(landmark!=null)goal=landmark;
                    else {
                        double score=-1;
                        for(int i=0;i<8;i++) {
                            double rad=Math.toRadians(originalHeading+sites*67+i*45);
                            var c=Cell.at(d.p.getX()-Math.sin(rad)*22,d.p.getY(),d.p.getZ()+Math.cos(rad)*22);
                            double nearest=visited.stream().mapToDouble(q->q.distance(c)).min().orElse(0);
                            double rank=nearest+c.distance(visited.getFirst())*.08-i*.03;
                            if(rank>score){score=rank;goal=c;}
                        }
                    }
                    change(Stage.SEARCH);
                }
            }
            case SEARCH -> {
                var r=d.go(m,goal,1.1,false);
                if(r!=Drive.Result.MOVING || age>180)again(m);
                else if(age%10==0 && d.p.onGround() && scan(m)) d.idle(m);
            }
            case APPROACH -> {
                var r=d.go(m,goal,.72,false);
                if(r==Drive.Result.ARRIVED){change(Stage.DIG);wait=5;}
                else if(r!=Drive.Result.MOVING || age>260)again(m);
            }
            case DIG -> {
                if(age>580)finishTree(m);
                else mine(m);
            }
            case PICKUP -> {
                var r=d.go(m,goal,.81,false);
                if(r==Drive.Result.ARRIVED) {change(Stage.DIG);wait=8;}
                else if(r!=Drive.Result.MOVING || age>100)finishTree(m);
            }
            case CRAFT -> {
                d.idle(m);
                if(rawOnly)return "wood_collected";
                if(!d.p.onGround())return "bad_stance";
                if(age<8)return null;
                if(age==8 && Workshop.count(m,net.minecraft.world.item.Items.CRAFTING_TABLE)>0) return "already_equipped";
                var result=bench.update(m);
                if("workbench".equals(result))change(Stage.CHECK);
                else if(result!=null)return result;
            }
            case CHECK -> {
                if(age>=10) return Workshop.count(m,net.minecraft.world.item.Items.CRAFTING_TABLE)>0
                          ?"workbench":"inventory_mismatch";
            }
        }
        return null;
    }
}
