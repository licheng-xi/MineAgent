package local.mineagent;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import local.mineagent.Route.Cell;

/**
 * A running client accepts bounded, semantic objectives from the active chat.
 * This class adapts the same local skills as the hotkeys. It never executes text or scripts.
 */
final class Mission {
    private final Drive d;
    private final Journal log;
    private final Sight sight=new Sight();
    private final Recipes recipes=new Recipes();
    private final long startClock;
    private final int initialSlot;
    private Day day;
    private final Kiln kiln;
    private Quarry quarry;
    private Timber timber;
    private Excavation excavation;
    private Provisions supplies;
    private Farm farm;
    private final Farm.Field field=new Farm.Field();
    private Map<String,Object> stairs;
    private String skill="idle",sub="ready",outcome="ready",previous="";
    private int age,phase,limit,order,evades,safeTicks;
    private double bearing;
    private Cell center;
    private int retries,alignTime;
    private boolean sealed,open;
    private long until;
    Cell goal;
    Mission(Minecraft m,Drive drive,Journal journal){
        d=drive;log=journal;kiln=new Kiln(d);
        startClock=m.level.getOverworldClockTime();
        initialSlot=d.p.getInventory().getSelectedSlot();
        day=new Day(m,d,log);
        var memory=log.previousSession(startClock);
        if(memory!=null){
            if(memory.enclosed() && memory.wall()==10 && memory.table() && memory.camp()!=null &&
                day.camp.resumeShelter(m,memory.camp().cell())){
                sealed=true;
                day.attachBench(m,memory.camp().cell());
            }
            if(!sealed && memory.kiln()!=null && memory.kiln().cell().distance(d.feet())<4 &&
               memory.kiln().y()==d.feet().y())kiln.link(m,memory.kiln().cell());
            if(memory.planted()!=null)for(var p:memory.planted()){
                if(p==null || p.cell().distance(d.feet())>24 || Math.abs(p.y()-d.feet().y())>6)continue;
                var b=Terrain.pos(p.cell());
                if(m.level.getBlockState(b).is(Blocks.WHEAT))field.remember(b);
            }
        }
        if(!sealed)field.observe(m,d);
        sight.scan(m,d,0,true);publish(m);
    }
    String action(){return skill.equals("idle")?"decide":skill+"_"+sub;}
    boolean owns(Minecraft m){return kiln.owns(m) || day.owns(m) || recipes.owns(m) || timber!=null && timber.bench.owns(m);}
    void close(Minecraft m) {
        kiln.close(m);recipes.close(m);day.close(m);
        if(timber!=null)timber.bench.close(m);
        if(m.player==d.p && m.gui.screen()==null)d.p.getInventory().setSelectedSlot(initialSlot);
        if(m.level!=null && m.player==d.p){
            if(!skill.equals("idle")){outcome="cancelled";previous=skill;skill="idle";}
            publish(m);
        }
    }
    private void publish(Minecraft m){
        Map<String,Object> details=new LinkedHashMap<>();
        details.put("skill",skill);details.put("step",sub);details.put("result",outcome);
        details.put("last",previous);details.put("order",order);details.put("busy",!skill.equals("idle"));
        details.put("age",age);details.put("remaining",Math.max(0,limit-age));
        details.put("evades",evades);
        if(!field.known.isEmpty()){details.put("crops",field.summary(m));details.put("planted",field.positions());}
        if(farm!=null)details.put("farm",farm.progress());
        details.put("clockDelta",m.level.getOverworldClockTime()-startClock);
        details.put("camp",day.camp.site);details.put("table",day.camp.table);
        details.put("wall",day.camp.wall);details.put("enclosed",sealed);details.put("opened",open);
        details.put("facing",Journal.rnd(Route.wrap(d.p.getYRot())));
        details.put("clear_S_SW_W_NW_N_NE_E_SE",sight.open);
        if(excavation!=null)stairs=excavation.progress();
        if(kiln.location()!=null)details.put("kiln",kiln.location());
        if(stairs!=null)details.put("stairs",stairs);
        details.put("observed",sight.closest(d,14));
        log.decision=details;
    }
    private void finish(Minecraft m,String reason) {
        d.idle(m);d.clearRoute();
        if(timber!=null)timber.bench.close(m);
        kiln.close(m);recipes.close(m);
        if(day.owns(m))day.close(m);
        previous=skill;skill="idle";outcome=reason;sub="ready";
        if(excavation!=null){stairs=excavation.progress();excavation=null;}
        goal=null;farm=null;age=phase=0;limit=1800;timber=null;quarry=null;log.changed();
        d.yaw=d.p.getYRot();d.pitch=d.p.getXRot();
        sight.scan(m,d,log.ticks,true);
        MineAgent.say(m,previous+" · "+reason+" · F8 停止");
    }
    private String begin(Minecraft m,Journal.Request request) {
        String op=request.op();
        if(!skill.equals("idle") && !(skill.equals("go") && op.equals("go")))return "busy";
        if(!d.p.onGround())return "airborne";
        if(!skill.equals("idle") && op.equals("go") && skill.equals("go"))d.retry();
        if(d.p.getFoodData().getFoodLevel()<=4 && !Set.of("eat","harvest","bread","base","survey","return","seal","go","exit","night","rest").contains(op))
            return "need_food";
        if(sealed && !Set.of("night","exit","rest").contains(op))return "inside_camp";
        long clock=m.level.getOverworldClockTime();
        int time=(int)Math.floorMod(clock,24000L);
        int n=request.x();center=null;retries=alignTime=0;
        switch(op) {
            case "survey" -> {bearing=d.p.getYRot();limit=100;}
            case "align" -> {center=d.feet();limit=45;}
            case "go","go3" -> {
                if(op.equals("go3") && (request.y()==null || Math.abs((long)request.y()-d.feet().y())>64))return "bad_height";
                Cell target=new Cell(request.x(),op.equals("go3")?request.y():d.feet().y(),request.z());
                if(target.distance(d.p.getX(),d.p.getZ())>140)return "out_of_range";
                goal=target;limit=1340;
            }
            case "base" -> {
                Cell candidate=new Cell(request.x(),d.feet().y(),request.z());
                if(candidate.distance(d.p.getX(),d.p.getZ())>4)return "out_of_range";
                var bench=Terrain.pos(candidate).east().south();
                if(!m.level.getBlockState(bench).is(Blocks.CRAFTING_TABLE) ||
                    !Timber.hit(Timber.see(m,d.p.getEyePosition(),net.minecraft.world.phys.Vec3.atCenterOf(bench)),bench))
                    return "unseen_table";
                day.attachBench(m,candidate);open=day.camp.reusable(m);limit=10;
            }
            case "wood" -> {
                if(n<1 || n>12)return "bad_count";
                timber=new Timber(d,Workshop.logs(m)+n,true);limit=3300;
            }
            case "prepare" -> {
                if(day.camp.table)return "already_placed";
                if(time>=10400 && time<23600)return "late_start";
                day=new Day(m,d,log);limit=4900;
            }
            case "seal" -> {
                if(!day.camp.reusable(m))return "need_open_shelter";
                if(Recipes.boards(m)<2)return "need_planks";
                day.camp.reseal();day.buildNow(m);limit=900;
            }
            case "build" -> {
                if(day.camp.site==null || !day.camp.table || open)return "need_site";
                if(Recipes.boards(m)<10-day.camp.wall)return "need_planks";
                day.buildNow(m);limit=1250;
            }
            case "night" -> {
                if(!sealed)return "no_shelter";
                until=clock-time+24000+620;limit=25400;
            }
            case "exit" -> {
                if(!sealed || (!day.camp.enclosed(m) && !d.feet().equals(day.camp.site)))return "no_shelter";
                if(time>=12000 || time<350 || log.range<11)return "unsafe_exit";
                day.exitNow(m);limit=530;
            }
            case "rest" -> {
                if(n<1 || n>120 || (!sealed && n>30))return "bad_duration";
                until=clock+20L*n;limit=20*n+80;
            }
            case "return" -> {
                if(day.camp.site==null)return "need_site";
                goal=day.camp.site;limit=1250;
            }
            case "stair","tunnel" -> {
                if(n<1 || n>6 || request.z()<0 || request.z()>3)return "bad_excavation";
                if(day.camp.site!=null && day.camp.site.distance(d.feet())<4)return "near_camp";
                excavation=new Excavation(d,n,request.z(),op.equals("stair"));limit=2600;
            }
            case "mine","ore","coal" -> {
                if(n<1||n>16)return "bad_count";
                quarry=new Quarry(m,d,n,op);limit=2500;
            }
            case "stove" -> {
                Cell target=new Cell(request.x(),d.feet().y(),request.z());
                if(target.distance(d.p.getX(),d.p.getZ())>4 || !kiln.link(m,target))return "unseen_kiln";
                limit=10;
            }
            case "seeds","sow","harvest" -> {
                if(n<1 || n>24)return "bad_count";
                farm=new Farm(m,d,field,op,n,day.camp.site);limit=4000;
            }
            case "light","eat" -> {supplies=new Provisions(d);limit=130;}
            case "charcoal","iron" -> limit=400;
            case "hoe","bread","pick","stonepick","ironpick","furnace","kiln" -> {
                if(!day.camp.table || day.camp.site==null)return "need_site";
                if(day.camp.site.distance(d.p.getX(),d.p.getZ())>2.6)return "come_closer";
                limit=225;
            }
            case "boards","sticks","bench","torches" -> limit=130;
            default -> {return "unknown_command";}
        }
        d.clearRoute();skill=op;age=phase=0;sub="starting";outcome="running";order++;
        return null;
    }
    // Quick local retreat. Do not wait for a remote decision beside a hostile mob.
    // Every candidate is a walkable chain; reject a path back towards the threat.
    private Cell retreat(Minecraft m) {
        var map=new Terrain(m.level);
        Cell here=d.feet(),best=null;
        double bestScore=-100;
        double away=Route.yaw(d.p.getX()-log.dangerX,d.p.getZ()-log.dangerZ);
        for(int offset:new int[]{0,18,-18,36,-36,54,-54,72,-72}) {
            double rad=Math.toRadians(away+offset);
            Cell prev=here;
            double initial=here.distance(log.dangerX,log.dangerZ);
            for(int i=1;i<=17;i++) {
                Cell c=map.support(Cell.at(d.p.getX()-Math.sin(rad)*i,prev.y(),d.p.getZ()+Math.cos(rad)*i));
                if(c==null || !prev.equals(c) && !map.step(prev,c))break;
                double dist=c.distance(log.dangerX,log.dangerZ);
                if(dist<initial-.1)break;
                prev=c;
                if(i<3 || dist<initial+1.6)continue;
                double score=dist+.15*i-.02*Math.abs(offset)-.006*Math.abs(Route.wrap(away+offset-d.p.getYRot()));
                if(score>bestScore){best=c;bestScore=score;}
            }
        }
        return best;
    }
    private boolean evade(Minecraft m) {
        if(owns(m) || !d.p.onGround() || evades>=6)return false;
        Cell dest=retreat(m);
        if(dest==null)return false;
        if(!skill.equals("idle"))finish(m,"unsafe");
        d.idle(m);d.clearRoute();goal=dest;evades++;safeTicks=0;
        skill="evade";age=phase=0;limit=145;sub="move";outcome="running";order++;
        log.changed();return true;
    }
    private String align(Minecraft m){
        if(!d.p.onGround() || !center.equals(d.feet()) || !new Terrain(m.level).stand(center) || ++alignTime>42)
            return "cannot_align";
        double dist=center.distance(d.p.getX(),d.p.getZ());
        if(dist<.19){
            d.idle(m);
            if(d.p.getDeltaMovement().horizontalDistance()<.021){
                d.retry();center=null;return "aligned";
            }
            return null;
        }
        d.yaw=Route.yaw(center.x()+.5-d.p.getX(),center.z()+.5-d.p.getZ());d.pitch=18;
        d.keys(m,Math.abs(Route.wrap(d.yaw-d.p.getYRot()))<9,false,false,false);
        return null;
    }
    private String act(Minecraft m) {
        if(++age>limit)return "skill_timeout";
        var clock=m.level.getOverworldClockTime();
        switch(skill) {
            case "evade" -> {
                if(log.range>13.5)safeTicks++;else safeTicks=0;
                if(safeTicks>=22 && d.p.onGround())return "clear";
                if(age%18==0 && log.range<9 && d.p.onGround()){
                    var other=retreat(m);
                    if(other!=null)goal=other;
                }
                var result=d.go(m,goal,.85,true);
                if(result!=Drive.Result.MOVING)return log.range>12?"clear":"escape_short";
            }
            case "survey" -> {
                sub="look";d.pitch=7;
                d.yaw=bearing+Math.min(360,age*8.5);
                if(age>=51){field.observe(m,d);return "surveyed";}
            }
            case "base" -> {return "linked";}
            case "align" -> {sub="center";return align(m);}
            case "go","go3","return" -> {
                if(center!=null){sub="center";String r=align(m);return "aligned".equals(r)?null:r;}
                sub="move";
                var result=d.go(m,goal,skill.equals("return")?.76:1.0,skill.equals("go") && d.p.getFoodData().getFoodLevel()>15);
                if(result==Drive.Result.ARRIVED) {
                    if(!skill.equals("go") && d.feet().y()!=goal.y())return "wrong_height";
                    return "arrived";
                }
                if(result!=Drive.Result.MOVING){
                    var feet=d.feet();
                    if(retries<2 && d.p.onGround() && feet.distance(d.p.getX(),d.p.getZ())>.19 &&
                       new Terrain(m.level).stand(feet)){
                        d.idle(m);center=feet;alignTime=0;retries++;return null;
                    }
                    return "blocked";
                }
            }
            case "prepare","build","seal","exit" -> {
                String r=day.step(m);
                sub=day.action();goal=day.goal;
                if(r!=null) {
                    if("exit".equals(skill) && day.camp.opened()){sealed=false;open=true;}
                    return r;
                }
                if(skill.equals("prepare")&&day.equipped())return "tool_ready";
                if((skill.equals("build")||skill.equals("seal"))&&day.sheltered()) {
                    if(!day.camp.enclosed(m))return "shelter_invalid";
                    sealed=true;open=false;return "sheltered";
                }
            }
            case "wood" -> {
                String r=timber.step(m);goal=timber.goal;sub=timber.action();return r;
            }
            case "stair","tunnel" -> {
                String r=excavation.step(m);sub=excavation.task;goal=excavation.goal;return r;
            }
            case "mine","ore","coal" -> {
                String r=quarry.step(m);goal=quarry.goal;sub=goal==null?"quarry":"pickup";return r;
            }
            case "night","rest" -> {
                sub=sealed?"shelter":"wait";
                if(sealed && !day.camp.enclosed(m))return "shelter_changed";
                if(clock>=until && (!skill.equals("night") || log.range>12))
                    return skill.equals("night")?"morning":"rested";
            }
            case "stove" -> {return "linked";}
            case "seeds","sow","harvest" -> {
                String r=farm.step(m,day.camp);goal=farm.goal;sub=farm.task;return r;
            }
            case "light" -> {sub="place";return supplies.light(m,day.camp);}
            case "eat" -> {sub="consume";return supplies.eat(m);}
            case "kiln","charcoal","iron" -> {
                String r=skill.equals("kiln")?kiln.place(m,day.camp):kiln.cook(m,day.camp,skill);
                sub=kiln.task;return r;
            }
            case "boards","sticks","bench","pick","stonepick","furnace","ironpick","torches","hoe","bread" -> {
                var item=switch(skill) {
                    case "boards"->Recipes.Recipe.BOARDS;
                    case "sticks"->Recipes.Recipe.STICKS;
                    case "bench"->Recipes.Recipe.BENCH;
                    case "stonepick"->Recipes.Recipe.STONE_PICK;
                    case "hoe"->Recipes.Recipe.HOE;
                    case "bread"->Recipes.Recipe.BREAD;
                    case "ironpick"->Recipes.Recipe.IRON_PICK;
                    case "torches"->Recipes.Recipe.TORCH;
                    case "furnace"->Recipes.Recipe.FURNACE;
                    default->Recipes.Recipe.PICK;
                };
                if(item.workbench() && phase==0) {
                    sub="interact";String r=day.camp.useTable(m,recipes);
                    if("done".equals(r)){phase=1;return null;}
                    return r;
                }
                sub="recipe";return recipes.tick(m,item);
            }
        }
        return null;
    }
    String tick(Minecraft m,Journal.Request request) {
        if(log.elapsed()>2700000 || log.ticks>55000)return "session_timeout";
        if(request!=null) {
            log.accepted=request.id();log.changed();
            if(request.op().equals("stop"))return "requested";
            if(request.op().equals("hold")) {
                if(owns(m) || skill.equals("build") || skill.equals("seal") || skill.equals("exit"))outcome="busy";
                else finish(m,"held");
            } else {
                String rejected=begin(m,request);
                if(rejected!=null)outcome=rejected;
            }
        }
        if(d.p.getFoodData().getFoodLevel()<2 && !"eat".equals(skill) && !"idle".equals(skill))return "hunger";
        if(log.range<10 && !sealed && !skill.equals("evade") && !skill.equals("exit") && !skill.equals("prepare") &&
           !skill.equals("build") && !skill.equals("seal") && d.p.onGround()) {
            if(!evade(m))return "danger";
        }
        if(skill.equals("idle")){
            if(++age>1800)return "decision_timeout";
        }else{
            String reason=act(m);
            if(reason!=null) {
                if(skill.equals("evade") && !"clear".equals(reason) && log.range<10 && evades>=6)return "danger";
                finish(m,reason);
            }
        }
        if(m.gui.screen()==null && !sealed && (log.ticks%12==0 || skill.equals("survey") && age%3==0))
            sight.scan(m,d,log.ticks,skill.equals("survey"));
        if(request!=null || log.ticks%4==0 || age==0 || age==1)publish(m);
        return null;
    }
}
