package local.mineagent;

import net.minecraft.client.Minecraft;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Items;
import net.minecraft.world.entity.item.ItemEntity;
import local.mineagent.Route.Cell;

/** Autonomous, bounded one-day run. A plan can be interrupted at any point. */
final class Day {
    private enum Task { GATHER, SUPPLIES, STICKS, SITE, WALK, TABLE, USE, TOOL, SCOUT, RETURN, WALLS, SHELTER, OPEN, EXIT, EVADE }
    private final Drive d;
    private final Journal log;
    private final Timber timber;
    private final Recipes recipes=new Recipes();
    final Camp camp;
    private final int previousSlot;
    private Task task=Task.GATHER,afterEvade;
    private long startTime;
    private int age,tries,delay,turn,scouts,missed,evades;
    private boolean first=true,dawn;
    private double heading;
    Cell goal;
    Day(Minecraft m,Drive drive,Journal journal) {
        d=drive;log=journal;
        startTime=m.level.getOverworldClockTime();heading=d.yaw;
        previousSlot=d.p.getInventory().getSelectedSlot();
        timber=new Timber(d,6);
        camp=new Camp(d);
    }
    boolean owns(Minecraft m){return recipes.owns(m) || timber.bench.owns(m);}
    boolean equipped(){return task==Task.SCOUT;}
    boolean sheltered(){return task==Task.SHELTER;}
    void buildNow(Minecraft m){
        first=false;missed=0;task(m,Task.RETURN);
    }
    void exitNow(Minecraft m){
        first=false;task(m,Task.OPEN);
    }
    void attachBench(Minecraft m,Cell pos){
        first=false;camp.site=pos;camp.floorSpot=Terrain.pos(pos);camp.table=true;
        task(m,Task.SCOUT);
    }
    String action() {
        return task==Task.GATHER?"gather_"+timber.action():task.name().toLowerCase(java.util.Locale.ROOT);
    }
    void close(Minecraft m) {
        recipes.close(m);timber.bench.close(m);
        if(m.player==d.p && m.gui.screen()==null)d.p.getInventory().setSelectedSlot(previousSlot);
    }
    private void task(Minecraft m,Task next) {
        d.idle(m);d.clearRoute();
        task=next;age=0;delay=4;goal=null;
    }
    private static boolean done(String result){return "done".equals(result);}
    private void direction(double angle,double length) {
        double rad=Math.toRadians(angle);heading=angle;
        goal=Cell.at(d.p.getX()-Math.sin(rad)*length,d.p.getY(),d.p.getZ()+Math.cos(rad)*length);
    }
    private void scoutTarget(Minecraft m) {
        for(var e:m.level.entitiesForRendering()) {
            if(e instanceof ItemEntity i && (i.getItem().is(Items.APPLE)||i.getItem().is(ItemTags.LOGS)) &&
               d.p.distanceToSqr(e)<100 && d.p.hasLineOfSight(e)){
                goal=Cell.at(e.getX(),e.getY(),e.getZ());return;
            }
        }
        double a=Math.toRadians(heading+137.5*scouts++);
        goal=camp.site.offset((int)Math.round(Math.cos(a)*14),0,(int)Math.round(Math.sin(a)*14));
    }
    private boolean night(int time){return time>=10400 && time<23600;}
    String step(Minecraft m) {
        long now=m.level.getOverworldClockTime();
        int clock=(int)Math.floorMod(now,24000L);
        if(first) {
            first=false;
            if(night(clock))return "start_in_daylight";
            if(Recipes.empty(m)<6)return "bag_full";
            if(Workshop.count(m,Items.CRAFTING_TABLE)>0) {
                if(Recipes.boards(m)>=13 && Workshop.count(m,Items.STICK)>=2)task(m,Task.SITE);
                else if(Recipes.boards(m)+4*Workshop.logs(m)>=15)task(m,Task.SUPPLIES);
            }
        }
        if(!log.cooperative() && now-startTime>=24000 && task!=Task.OPEN && task!=Task.EXIT)
            return task==Task.SHELTER?"day_sheltered":"day_complete";
        if(!log.cooperative() && (log.elapsed()>1290000 || log.ticks>25200))return "day_timeout";
        if(delay-->0)return null;
        age++;
        if(log.range<8 && task!=Task.SHELTER && task!=Task.EVADE && task!=Task.OPEN &&
           task!=Task.EXIT && !owns(m) && d.p.onGround()) {
            if(!(task==Task.SCOUT || task==Task.GATHER || task==Task.RETURN || task==Task.SITE || task==Task.WALK))
                return "danger";
            afterEvade=task;
            task(m,Task.EVADE);delay=0;
            direction(Route.yaw(d.p.getX()-log.dangerX,d.p.getZ()-log.dangerZ),13);
        }
        switch(task) {
            case EVADE -> {
                var r=d.go(m,goal,1.1,true);
                if(r!=Drive.Result.MOVING || age>67 || (age>23 && log.range>13)) {
                    if(++evades>6)return "too_dangerous";
                    if(afterEvade==Task.GATHER)timber.reset(m);
                    task(m,afterEvade);
                }
            }
            case GATHER -> {
                if(age>3500)return "gather_timeout";
                String result=timber.step(m);
                goal=timber.goal;
                if("workbench".equals(result)||"already_equipped".equals(result))task(m,Task.SUPPLIES);
                else if(result!=null)return result;
            }
            case SUPPLIES -> {
                if(age>450)return "supply_timeout";
                if(!recipes.owns(m) && Recipes.boards(m)>=15){task(m,Task.STICKS);return null;}
                String r=recipes.tick(m,Recipes.Recipe.BOARDS);
                if(done(r))delay=4;
                else if(r!=null)return r;
            }
            case STICKS -> {
                String r=recipes.tick(m,Recipes.Recipe.STICKS);
                if(done(r)) task(m,Task.SITE);
                else if(r!=null)return r;
            }
            case SITE -> {
                if(age==1 || goal==null) {
                    if(!d.p.onGround()){d.idle(m);return age>30?"fall":null;}
                    if(camp.choose(m)){task(m,Task.WALK);return null;}
                    if(++tries>14)return "no_site";
                    direction(heading+(tries%3==0?62:-17),14);
                }
                if(d.go(m,goal,1,false)!=Drive.Result.MOVING || age>155){age=0;goal=null;d.idle(m);}
            }
            case WALK -> {
                goal=camp.site;String r=camp.approach(m);
                if(done(r))task(m,Task.TABLE);
                else if(r!=null)task(m,Task.SITE);
            }
            case TABLE -> {
                goal=camp.site;
                if(age>80)return "bench_timeout";
                String r=camp.placeTable(m);
                if(done(r))task(m,Task.USE);
                else if(r!=null)return r;
            }
            case USE -> {
                if(age>85)return "bench_timeout";
                String r=camp.useTable(m,recipes);
                if(done(r))task(m,Task.TOOL);
                else if(r!=null)return r;
            }
            case TOOL -> {
                String r=recipes.tick(m,Recipes.Recipe.PICK);
                if(done(r)) {
                    int slot=Recipes.bar(m,s->s.is(Items.WOODEN_PICKAXE));
                    if(slot>=0)d.p.getInventory().setSelectedSlot(slot);
                    task(m,Task.SCOUT);
                } else if(r!=null)return r;
            }
            case SCOUT -> {
                if(!dawn && (night(clock) || clock>9100 && clock<23600 ||
                        d.p.getFoodData().getFoodLevel()<=14 || scouts>=9)) {
                    task(m,Task.RETURN);return null;
                }
                if(dawn && (d.p.getFoodData().getFoodLevel()<=12 || scouts>=6)) {
                    d.idle(m);goal=null;return null;
                }
                if(goal==null)scoutTarget(m);
                if(d.go(m,goal,.9,false)!=Drive.Result.MOVING || age>220) {
                    goal=null;age=0;
                }
            }
            case RETURN -> {
                goal=camp.site;
                if(age>550)return "return_timeout";
                if(d.p.onGround() && d.feet().equals(goal) && goal.distance(d.p.getX(),d.p.getZ())<.34) {
                    d.idle(m);
                    if(d.p.getDeltaMovement().horizontalDistance()<.02)task(m,Task.WALLS);
                    return null;
                }
                if(d.p.onGround() && d.feet().equals(goal)) {
                    d.yaw=Route.yaw(goal.x()+.5-d.p.getX(),goal.z()+.5-d.p.getZ());
                    d.keys(m,Math.abs(Route.wrap(d.yaw-d.p.getYRot()))<10,false,false,false);
                } else {
                    var r=d.go(m,goal,.46,false);
                    if(r!=Drive.Result.MOVING && ++missed>6)return "camp_blocked";
                }
            }
            case WALLS -> {
                goal=camp.site;
                if(age>560)return "build_timeout";
                String r=camp.build(m);
                if(done(r)){task(m,Task.SHELTER);d.pitch=4;}
                else if(r!=null)return r;
            }
            case SHELTER -> {
                goal=camp.site;
                if(!camp.enclosed(m))return "shelter_changed";
                if(clock>430 && clock<10200 && now/24000>startTime/24000 && log.range>12)task(m,Task.OPEN);
            }
            case OPEN -> {
                if(age>340)return "exit_timeout";
                if(log.range<6)return "danger_at_exit";
                String r=camp.open(m);
                if(done(r))task(m,Task.EXIT);
                else if(r!=null)return r;
            }
            case EXIT -> {
                if(goal==null)goal=camp.site.offset(0,0,-2);
                var r=d.go(m,goal,.72,false);
                if(r!=Drive.Result.MOVING || age>100){
                    if(log.cooperative())return r==Drive.Result.ARRIVED?"outside":"exit_blocked";
                    if(now-startTime>=24000)return "day_complete";
                    task(m,Task.SCOUT);scouts=0;dawn=true;
                }
            }
        }
        return null;
    }
}
