package local.mineagent;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import local.mineagent.Route.Cell;

public final class MineAgent implements ClientModInitializer {
    private static MineAgent instance;
    private boolean was9,was10,was12,wasHome,wasEnd;
    private Mission mission;
    private Timber timber;
    private Day day;
    private Drive d;
    private Journal track;
    private String mode,action;
    private Cell goal;
    private double heading;
    private float health;
    private int turns;
    private int flee;
    private Cell custom;
    private boolean lab;
    private LocalPlayer seenPlayer;
    private long previousGoal;
    private Cell samplePoint;
    private int sampleTick,sampleStuck;

    @Override public void onInitializeClient(){
        instance=this;
        ClientTickEvents.START_CLIENT_TICK.register(m->{
            try {tick(m);} catch(RuntimeException ex) {
                if(d!=null) stop(m,"exception");
                ex.printStackTrace();
            }
        });
        System.out.println("[MineAgent] ready");
    }
    static boolean pressed(int key){return InputConstants.isKeyDown(key);}
    boolean ready(Minecraft m) {
        var s=m.getSingleplayerServer();
        LocalPlayer p=m.player;
        return s!=null && !s.isPublished() && !m.isMultiplayerServer() &&
            p!=null && m.level!=null && m.level.dimension().equals(Level.OVERWORLD) &&
            m.gameMode!=null && m.gameMode.getPlayerMode()==GameType.SURVIVAL &&
            m.isWindowActive() && !m.isPaused() && m.gui.overlay()==null &&
            ((m.gui.screen()==null && m.mouseHandler.isMouseGrabbed()) ||
             (timber!=null && timber.bench.owns(m)) || (day!=null && day.owns(m)) ||
             (mission!=null && mission.owns(m))) && p.isAlive() && !p.isPassenger() &&
            !p.isOnFire() && !p.isInWater() && !p.isInLava() && (!p.isUsingItem() || (d!=null && d.using));
    }
    static void say(Minecraft m,String text) {
        if(m.player!=null)m.player.sendOverlayMessage(Component.literal("MineAgent  "+text));
    }
    public static void render(Minecraft m) {
        MineAgent a=instance;
        if(a==null || a.d==null)return;
        if(pressed(InputConstants.KEY_F8) || pressed(InputConstants.KEY_F7) ||
           m.player!=a.d.p || !a.ready(m) || a.d.takeover(m) || m.player.getHealth()<a.health) {
            a.stop(m,"interrupted");return;
        }
        long now=System.nanoTime();
        a.track.frame(now);
        if(now-a.track.lastTick>850_000_000L){a.stop(m,"lag");return;}
        if(m.gui.screen()==null) a.d.render(now);
    }
    void begin(Minecraft m,String name) {
        if(!ready(m)|| !m.player.onGround()) {say(m,"请在离线单人生存主世界站稳");return;}
        var drive=new Drive(m.player);
        if(drive.takeover(m)) {say(m,"先松开移动和交互键");return;}
        if(!new Terrain(m.level).stand(drive.feet())) {say(m,"请站在安全的完整方块上");return;}
        mode=name;action="navigate";
        track=new Journal(m,drive,name);d=drive;
        health=d.p.getHealth();turns=flee=0;custom=null;
        heading=d.p.getYRot();previousGoal=0;
        samplePoint=d.feet();sampleTick=sampleStuck=0;
        choose(heading,name.equals("hundred")?104:28);
        if(name.equals("opening")){timber=new Timber(d);action=timber.action();goal=null;}
        if(name.equals("day")){day=new Day(m,d,track);action=day.action();goal=null;}
        if(name.equals("mission")){mission=new Mission(m,d,track);action=mission.action();goal=null;}
        say(m,(mission!=null?"模型协同已就绪":day!=null?"生存一天":timber!=null?"采木与制作工作台":mode.equals("hundred")?"百格移动":"自主探索")+" · F8 停止");
        track.snapshot(m,action,"running",goal,false);
    }
    void choose(double dir,double radius) {
        double rad=Math.toRadians(dir);
        heading=dir;previousGoal=track.ticks;
        goal=Cell.at(d.p.getX()-Math.sin(rad)*radius,d.p.getY(),d.p.getZ()+Math.cos(rad)*radius);
    }
    void reroute(Minecraft m) {
        var t=new Terrain(m.level);
        double best=-100,angle=heading+90;
        for(int k=0;k<16;k++){
            double offset=Route.wrap(k*22.5);
            if(Math.abs(offset)<38)continue;
            double a=Math.toRadians(heading+offset);
            double score=-Math.abs(offset)/62;
            Cell prev=d.feet();
            for(int i=1;i<=12;i++) {
                Cell next=t.support(Cell.at(d.p.getX()-Math.sin(a)*i,prev.y(),d.p.getZ()+Math.cos(a)*i));
                if(next==null || (!prev.equals(next)&&!t.step(prev,next)))break;
                score+=1-.15*Math.abs(prev.y()-next.y());prev=next;
            }
            if(score>best){angle=heading+offset;best=score;}
        }
        choose(angle,28);
    }
    void stop(Minecraft m,String reason) {
        if(d==null)return;
        Drive current=d;d=null;
        current.idle(m);
        if(timber!=null){
            timber.bench.close(m);timber=null;
        }
        if(day!=null){day.close(m);day=null;}
        if(mission!=null){mission.close(m);mission=null;}
        track.snapshot(m,action,reason,goal,true);
        if(m.player==current.p)say(m,"已停止 · "+reason+" · "+Journal.rnd(track.meters)+" 格");
    }
    void tick(Minecraft m) {
        if(m.player!=seenPlayer){
            seenPlayer=m.player;lab=false;
            if(seenPlayer!=null && m.getSingleplayerServer()!=null) {
                var s=m.getSingleplayerServer();
                var root=s.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).toAbsolutePath().normalize();
                lab=root.getFileName().toString().equals("MineAgent-Lab") && s.getWorldData().getLevelName().equals("MineAgentLab");
                System.out.println("[MineAgent] isolatedLab="+lab);
            }else System.out.println("[MineAgent] isolatedLab=false");
        }
        boolean f9=pressed(InputConstants.KEY_F9),f10=pressed(InputConstants.KEY_F10);
        boolean f12=pressed(InputConstants.KEY_F12);
        boolean end=pressed(InputConstants.KEY_END),collaborate=end&&!wasEnd;
        wasEnd=end;
        boolean home=pressed(InputConstants.KEY_HOME),survive=home && !wasHome;
        wasHome=home;
        boolean run=f9 && !was9,roam=f10 && !was10,open=f12 && !was12;
        was12=f12;
        was9=f9;was10=f10;
        if(pressed(InputConstants.KEY_F8)||pressed(InputConstants.KEY_F7)){stop(m,"cancelled");return;}
        if(d==null) {
            if(run||roam||open||survive||collaborate)begin(m,run?"hundred":roam?"explore":open?"opening":survive?"day":"mission");
            return;
        }
        if(!ready(m)||m.player!=d.p || d.takeover(m) || d.p.getHealth()<health){stop(m,"interrupted");return;}
        if(mission==null && d.p.getFoodData().getFoodLevel()<8){stop(m,"hunger");return;}
        long now=System.nanoTime();
        if(now-track.lastTick>850_000_000L){stop(m,"lag");return;}
        health=d.p.getHealth();track.sample();
        if(track.ticks%5==1)track.observe(m);
        Journal.Request r=track.poll();
        if(mission!=null){
            String result=mission.tick(m,r);
            boolean change=!action.equals(mission.action());
            action=mission.action();goal=mission.goal;
            if(result!=null){stop(m,result);return;}
            if(change)track.changed();
            if(r!=null || change || track.ticks%4==0)track.snapshot(m,action,"running",goal,false);
            track.work.add((System.nanoTime()-now)/1e6);return;
        }
        if(mode.equals("explore") && r!=null) {
            if("stop".equals(r.op())){track.accepted=r.id();stop(m,"requested");return;}
            if("resume".equals(r.op())){
                track.accepted=r.id();custom=null;action="navigate";choose(d.p.getYRot(),28);
            }
            if("go".equals(r.op())) {
                Cell requested=new Cell(r.x(),d.feet().y(),r.z());
                if(requested.distance(d.p.getX(),d.p.getZ())<=140) {
                    track.accepted=r.id();custom=requested;
                }
            }
        }
        if(day!=null) {
            String result=day.step(m);
            boolean changed=!action.equals(day.action());action=day.action();goal=day.goal;
            if(result!=null){stop(m,result);return;}
            if(changed || track.ticks%(action.equals("shelter")?20:4)==0)
                track.snapshot(m,action,"running",goal,false);
            track.work.add((System.nanoTime()-now)/1e6);return;
        }
        if(timber==null && track.range<9 && (flee==0 || track.ticks%14==1)) {
            choose(Route.yaw(d.p.getX()-track.dangerX,d.p.getZ()-track.dangerZ),18);
            flee=45;action="evade";
        }
        if(flee>0) {
            if(--flee==0)action="navigate";
        } else if(custom!=null) {
            action="waypoint";goal=custom;
        }
        if(timber!=null) {
            if(track.elapsed()>165000 || track.ticks>3400){stop(m,"timeout");return;}
            if(track.range<8){stop(m,"danger");return;}
            var result=timber.step(m);
            boolean changed=!action.equals(timber.action());action=timber.action();goal=timber.goal;
            if(result!=null){stop(m,result);return;}
            if(changed || track.ticks%4==0)track.snapshot(m,action,"running",goal,false);
            track.work.add((System.nanoTime()-now)/1e6);return;
        }
        if(track.elapsed()>72_000 || track.ticks>1480){stop(m,"timeout");return;}
        if(mode.equals("explore") && track.elapsed()>=60000){stop(m,"explored");return;}
        if(mode.equals("hundred") && track.net()>=100){stop(m,"hundred");return;}
        if(custom==null && flee==0 && d.p.onGround() && track.ticks-sampleTick>=40) {
            if(track.ticks-previousGoal>24 &&
               (samplePoint.distance(d.feet())<3 || d.stuckCount-sampleStuck>=2))reroute(m);
            samplePoint=d.feet();sampleTick=track.ticks;sampleStuck=d.stuckCount;
        }
        var result=d.go(m,goal,1.05,true);
        if(custom!=null && flee==0 && result!=Drive.Result.MOVING){
            stop(m,result==Drive.Result.ARRIVED?"waypoint_reached":"waypoint_blocked");return;
        }
        if(result!=Drive.Result.MOVING) {
            if(result==Drive.Result.ARRIVED || track.ticks-previousGoal>=60)turns=0;
            if(++turns>7){stop(m,"no_route");return;}
            double delta=switch(turns){case 1->54;case 2->-115;case 3->165;case 4->-205;default->68;};
            choose(result==Drive.Result.ARRIVED?heading:heading+delta,28);
        } else if(mode.equals("explore") && custom==null && goal.distance(d.p.getX(),d.p.getZ())<5) {
            turns=0;choose(heading,30);
        }
        if(track.ticks%4==0 || d.jump || result!=Drive.Result.MOVING)
            track.snapshot(m,action,"running",goal,false);
        track.work.add((System.nanoTime()-now)/1e6);
    }
}
