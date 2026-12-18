package local.mineagent;

import com.google.gson.Gson;
import java.nio.file.*;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.entity.monster.Enemy;
import java.util.concurrent.atomic.AtomicReference;
import java.nio.charset.StandardCharsets;

final class Journal {
    private static final ExecutorService queue=Executors.newSingleThreadExecutor(r -> {
        Thread t=new Thread(r,"MineAgent journal");t.setDaemon(true);return t;
    });
    private static final Gson gson=new Gson();
    private final Path dir,file,history;
    private final String name,world,run;
    private final long instance;
    record Request(String run,String world,String id,String op,int x,int z,Integer y,long at,String after){}
    Map<String,Object> decision=Map.of();
    private final Set<String> seen=new HashSet<>();
    private boolean stateDirty;
    void changed(){stateDirty=true;}
    record Site(int x,int y,int z){Route.Cell cell(){return new Route.Cell(x,y,z);}}
    record SavedDecision(Site camp,Site kiln,boolean table,boolean enclosed,int wall,Site[] planted){}
    record Previous(String world,long instance,String mode,long clock,SavedDecision decision){}
    // Read an immutable observation before the new status is published. Do not recover commands.
    SavedDecision previousSession(long clock) {
        if(instance<=0)return null;
        Path source=dir.resolve("status.json");
        try {
            if(!Files.isRegularFile(source,LinkOption.NOFOLLOW_LINKS)||Files.size(source)>65536)return null;
            var saved=gson.fromJson(Files.readString(source),Previous.class);
            if(saved==null || !world.equals(saved.world) || saved.instance!=instance ||
               !"mission".equals(saved.mode) || clock<saved.clock || clock-saved.clock>24000)return null;
            return saved.decision;
        } catch(IOException|RuntimeException e){return null;}
    }
    private final AtomicReference<Request> pending=new AtomicReference<>();
    private String previous="";
    volatile String accepted="";
    private List<Object> danger=List.of();
    double dangerX,dangerZ,range=1000;
    final long start=System.nanoTime();
    final ArrayList<Double> frames=new ArrayList<>(),gaps=new ArrayList<>(),work=new ArrayList<>();
    final Drive drive;
    final double sx,sy,sz;
    long lastTick=start,lastFrame=start;
    double x,z,meters;
    int ticks,walk,sprinting,onFloor,airborne,hit,pauses,pauseNow,pauseMax,ascents,lastY;
    Journal(Minecraft m,Drive drive,String name) {
        this.drive=drive;this.name=name;
        dir=m.gameDirectory.toPath().resolve("mineagent");
        var root=m.getSingleplayerServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        world=UUID.nameUUIDFromBytes(root.toString().getBytes(StandardCharsets.UTF_8)).toString();
        long created;
        try {created=Files.readAttributes(root,java.nio.file.attribute.BasicFileAttributes.class).creationTime().toMillis();}
        catch(IOException e){created=0;}
        instance=created;
        run=UUID.randomUUID().toString();
        file=dir.resolve("run-"+System.currentTimeMillis()+".jsonl");
        history=dir.resolve("world-"+world+".jsonl");
        var p=drive.p;
        sx=x=p.getX();sy=p.getY();sz=z=p.getZ();lastY=(int)Math.floor(sy);
    }
    long elapsed(){return (System.nanoTime()-start)/1_000_000;}
    boolean cooperative(){return name.equals("mission");}
    Request poll(){return pending.getAndSet(null);}
    private void listen() {
        if(!name.equals("explore") && !name.equals("mission"))return;
        try {
            Path f=dir.resolve("request.json");
            if(!Files.isRegularFile(f,LinkOption.NOFOLLOW_LINKS) || Files.size(f)>1024)return;
            String raw=Files.readString(f);
            if(raw.equals(previous))return;
            previous=raw;
            var r=gson.fromJson(raw,Request.class);
            if(r==null || !run.equals(r.run) || !world.equals(r.world) || r.id==null || r.op==null ||
                !r.id.matches("[0-9a-f]{16}") || seen.contains(r.id))return;
            if(name.equals("mission")) {
                long now=System.currentTimeMillis();
                if(r.at<now-5000 || r.at>now+1000 || !accepted.equals(r.after))return;
            } else if(!Set.of("go","resume","stop").contains(r.op))return;
            if(seen.size()<4096 && pending.compareAndSet(null,r))seen.add(r.id);
        } catch(IOException|RuntimeException ignored) { /* incomplete or invalid requests never acquire control */ }
    }
    void observe(Minecraft m) {
        range=1000;danger=List.of();
        var p=drive.p;
        for(var e:m.level.entitiesForRendering()){
            if(!(e instanceof Enemy) || !e.isAlive() || e.isInvisibleTo(p))continue;
            double dist=p.distanceToSqr(e);
            if(dist>15*15 || dist>=range*range || !p.hasLineOfSight(e))continue;
            range=Math.sqrt(dist);dangerX=e.getX();dangerZ=e.getZ();
            danger=List.of(BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString(),
                rnd(dangerX),rnd(e.getY()),rnd(dangerZ),rnd(range));
        }
    }
    double net(){return Math.hypot(x-sx,z-sz);}
    static double rnd(double d){return Math.round(d*100.0)/100.0;}
    static double pct(List<Double> vals,double q){
        if(vals.isEmpty())return 0;
        var sorted=new ArrayList<>(vals);Collections.sort(sorted);
        return rnd(sorted.get((int)((sorted.size()-1)*q)));
    }
    void frame(long now){
        if(lastFrame>start)frames.add((now-lastFrame)/1e6);
        lastFrame=now;
    }
    void sample() {
        long now=System.nanoTime();
        gaps.add((now-lastTick)/1e6);lastTick=now;ticks++;
        var p=drive.p;
        double step=Math.hypot(x-p.getX(),z-p.getZ());
        meters+=step;x=p.getX();z=p.getZ();
        if(drive.walk)walk++;
        if(p.isSprinting())sprinting++;
        if(p.horizontalCollision)hit++;
        if(!p.onGround())airborne++;
        else {
            int y=p.blockPosition().getY();ascents+=Math.max(y-lastY,0);lastY=y;onFloor++;
        }
        if(ticks>3 && step<.022) {
            pauseNow++;pauseMax=Math.max(pauseMax,pauseNow);
            if(pauseNow==4) pauses++;
        }else pauseNow=0;
    }
    void snapshot(Minecraft m,String action,String status,Route.Cell goal,boolean end) {
        var data=new LinkedHashMap<String,Object>();
        boolean publish=end||stateDirty||ticks%20==0;
        stateDirty=false;
        data.put("mode",name);data.put("action",action);data.put("state",status);
        data.put("run",run);data.put("world",world);data.put("ack",accepted);
        data.put("instance",instance);data.put("protocol",4);
        data.put("at",System.currentTimeMillis());
        data.put("threat",danger);
        if(!decision.isEmpty())data.put("decision",decision);
        data.put("elapsedMs",elapsed());data.put("tick",ticks);data.put("goal",goal);
        var p=drive.p;
        data.put("pos",List.of(rnd(p.getX()),rnd(p.getY()),rnd(p.getZ())));
        data.put("yaw",rnd(p.getYRot()));data.put("pitch",rnd(p.getXRot()));
        data.put("food",p.getFoodData().getFoodLevel());data.put("hp",p.getHealth());
        if(m.level!=null) data.put("clock",m.level.getOverworldClockTime());
        data.put("walk",drive.walk);data.put("jump",drive.jump);data.put("sprint",p.isSprinting());
        data.put("collision",p.horizontalCollision);
        data.put("meters",rnd(meters));data.put("net",rnd(net()));data.put("jumps",drive.jumpCount);
        data.put("ascents",ascents);data.put("pauses",pauses);
        data.put("plans",drive.plans);data.put("recoveries",drive.stuckCount);
        if(publish){
            Map<String,Integer> bag=new TreeMap<>(),durability=new TreeMap<>();
            for(int i=0;i<36;i++) {
                var s=p.getInventory().getItem(i);
                if(s.isEmpty())continue;
                String key=BuiltInRegistries.ITEM.getKey(s.getItem()).toString();
                bag.merge(key,s.getCount(),Integer::sum);
                if(s.isDamageableItem())durability.merge(key,s.getMaxDamage()-s.getDamageValue(),Math::max);
            }
            data.put("inventory",bag);data.put("durability",durability);
        }
        if(end) {
            data.put("walkTicks",walk);data.put("sprintTicks",sprinting);
            data.put("collisionTicks",hit);data.put("maxIdleTicks",pauseMax);
            data.put("airTicks",airborne);data.put("badPlans",drive.badPlan);
            data.put("tickP95",pct(gaps,.95));data.put("tickMax",pct(gaps,1));
            data.put("frameP95",pct(frames,.95));data.put("frameMax",pct(frames,1));
            data.put("cpuP95",pct(work,.95));data.put("cpuMax",pct(work,1));
        }
        queue.execute(()->{
            try {
                Files.createDirectories(dir);
                if(!end)listen();
                String json=gson.toJson(data);
                Files.writeString(file,json+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);
                if(end || ((Number)data.get("tick")).intValue()%200==0) {
                    Files.writeString(history,json+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);
                }
                if(publish) {
                    Path tmp=dir.resolve("status.tmp");
                    Files.writeString(tmp,json);
                    Files.move(tmp,dir.resolve("status.json"),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
                }
                if(end)System.out.println("[MineAgent] "+json);
            } catch (IOException ex) {System.err.println("[MineAgent] IO: "+ex.getClass().getSimpleName());}
        });
    }
}
