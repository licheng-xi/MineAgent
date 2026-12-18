package local.mineagent;

import java.util.*;
import local.mineagent.Route.Cell;

// Closed-loop regression test. This is an approximation of vanilla movement, not an FPS test.
public final class MotionTest {
    private static final class World implements Route.Map3 {
        interface Height {int at(int x,int z);}
        Height height;
        World(Height height){this.height=height;}
        public boolean stand(Cell p){return p.y()==height.at(p.x(),p.z());}
        public boolean clear(Cell p){return p.y()>=height.at(p.x(),p.z());}
        int heightAt(double x,double z) {
            int top=-100;
            for(double a:new double[]{-.2999,.2999})for(double b:new double[]{-.2999,.2999})
                top=Math.max(top,height.at((int)Math.floor(x+a),(int)Math.floor(z+b)));
            return top;
        }
    }
    private static final class Run {
        final Steering drive=new Steering();
        final World ground;
        double x=.5,z=.5,y=0,yaw=0,dx,dy,dz,travel;
        int waits,hits,jumps,maxWait,waiting,ticks;
        boolean on=true,sprint,hit;
        Run(World g){ground=g;y=ground.heightAt(x,z);}
        void physics(Steering.Output o) {
            sprint=o.walk() && (sprint||o.sprint());
            boolean hop=on&&o.jump();
            if(hop){dy=.42;jumps++;}
            double a=Math.toRadians(yaw);
            double acc=o.walk()?(on?.098:.0196)*(sprint?1.3:1):0;
            if(hop&&sprint)acc+=.2;
            dx-=Math.sin(a)*acc;dz+=Math.cos(a)*acc;
            double x0=x,z0=z;
            hit=false;
            int steps=10;
            boolean landed=false;
            for(int k=0;k<steps;k++) {
                double floor=ground.heightAt(x,z);
                double ny=y+dy/steps;
                if(ny<=floor && dy<=0){y=floor;dy=0;landed=true;}else y=ny;
                if(ground.heightAt(x+dx/steps,z)<=y+.001)x+=dx/steps;
                else {dx=0;hit=true;}
                if(ground.heightAt(x,z+dz/steps)<=y+.001)z+=dz/steps;
                else {dz=0;hit=true;}
            }
            if(hit){hits++;sprint=false;}
            double drag=on?.546:.91;dx*=drag;dz*=drag;
            on=landed && y<=ground.heightAt(x,z)+.001;
            dy=(dy-.08)*.98;
            for(int i=0;i<3;i++)yaw=Route.rotate(yaw,Route.wrap(o.yaw()-yaw),1./60,235);
            double distance=Math.hypot(x-x0,z-z0);
            travel+=distance;
            if(distance<.022 && ticks>2){waits++;maxWait=Math.max(++waiting,maxWait);}else waiting=0;
        }
        boolean run(Cell goal,boolean trace) {
            for(ticks=0;ticks<700;ticks++){
                var pose=new Steering.Pose(x,y,z,yaw,dx,dz,on,hit,sprint);
                var out=drive.advance(ground,pose,goal,.9,true);
                if(trace && (ticks%4==0 || out.jump() || hit || !out.walk())) {
                    System.out.printf(Locale.ROOT,"%3d   %.2f %.2f %.2f  %.1f ->%.1f  %s %s %s %s r%d%n",
                        ticks,x,y,z,yaw,out.yaw(),out.result(),out.walk()?"W":"-",out.jump()?"J":"-",hit?"X":"",drive.stuckCount);
                }
                if(out.result()!=Steering.Result.MOVING)return out.result()==Steering.Result.ARRIVED;
                physics(out);
                if(y<-2) throw new AssertionError("unsafe drop at "+x+" "+z);
            }
            return false;
        }
    }
    static int failures;
    static String trace="";
    static void test(String name,World.Height h,int dx,int dz,boolean expected){
        var sim=new Run(new World(h));
        boolean result=sim.run(new Cell(dx,0,dz),trace.equals(name));
        System.out.printf(Locale.ROOT,"%s reached=%s time=%.2f path=%.1f hops=%d hits=%d idle=%d longest=%d recover=%d end=(%.1f,%.1f)%n",
                  name,result,sim.ticks/20.,sim.travel,sim.jumps,sim.hits,sim.waits,sim.maxWait,sim.drive.stuckCount,sim.x,sim.z);
        if(result!=expected || (name.equals("flat") && (sim.maxWait>1 || sim.hits!=0 || sim.ticks>380))
            || (expected && (sim.hits>1 || sim.maxWait>4)))failures++;
    }
    static World random(int seed) {
        Random rng=new Random(seed);
        int[][] h=new int[120][120];
        for(int i=0;i<h.length;i++)for(int j=0;j<h.length;j++) {
            int x=i-60,z=j-36;
            int layer=(int)Math.round(Math.sin(z/6.0)+.7*Math.sin(x/4.0));
            if(z>3 && z<46) {
                int sample=rng.nextInt(100);
                if(sample<6)layer+=6;
                else if(sample<10)layer-=11;
                else if(sample<16)layer++;
            }
            h[i][j]=layer;
        }
        return new World((x,z)->Math.abs(x)>=58 || Math.abs(z-20)>=55 ? 0 : h[x+60][z+36]);
    }
    static void randomize(int n) {
        int ok=0,fall=0,hits=0,waits=0,recover=0;
        double travel=0;
        for(int i=0;i<n;i++) {
            var s=new Run(random(i));
            try {
                if(s.run(new Cell(0,0,50),false)){ok++;travel+=s.travel;}
                else if(i<5000)System.out.println("stalled seed "+i+" z="+s.z);
            } catch(AssertionError e) {fall++;System.out.println("drop seed "+i+" "+e.getMessage());}
            hits+=s.hits;waits+=s.waits;recover+=s.drive.stuckCount;
        }
        System.out.printf(Locale.ROOT,"mixed n=%d ok=%d fall=%d hit=%.1f waits=%.1f rescue=%.1f travel=%.1f%n",
            n,ok,fall,(double)hits/n,(double)waits/n,(double)recover/n,travel/ok);
        if(fall>0)throw new AssertionError("unsafe trajectory");
    }
    public static void main(String[] args) {
        trace=args.length==0?"":args[0];
        if(trace.startsWith("batch")){randomize(Integer.parseInt(trace.substring(5)));return;}
        if(trace.startsWith("seed")){
            Run s=new Run(random(Integer.parseInt(trace.substring(4))));
            for(int z=49;z>=28;z--) {
                System.out.printf("%d:",z);
                for(int x=-6;x<=6;x++){
                    int h=s.ground.height.at(x,z);
                    System.out.print(h<-3?"  ~":h>3?"  #":String.format("%3d",h));
                }
                System.out.println();
            }
            System.out.println(s.run(new Cell(0,0,50),true));return;
        }
        test("flat",(x,z)->0,0,100,true);
        test("diagonal",(x,z)->0,57,72,true);
        test("turn",(x,z)->0,48,0,true);
        test("slope",(x,z)->Math.min(5,Math.max(0,z/7)),0,56,true);
        test("stairs",(x,z)->Math.max(0,Math.min(5,z-7)),0,30,true);
        test("tree",(x,z)->x==0&&z==7?5:0,0,40,true);
        test("grove",(x,z)->z>2&&z<36&&z%6==0&&Math.floorMod(x+z/6,4)==1?6:0,0,40,true);
        test("cliff",(x,z)->z>=8?-12:0,0,22,false);
        test("ditch",(x,z)->z>=9&&z<13&&Math.abs(x)<4?-15:0,0,28,true);
        test("gate",(x,z)->z==10&&Math.abs(x)<7&&x!=3?7:0,0,28,true);
        test("hills",(x,z)->(int)Math.round(1.8*Math.sin(z/6.)),0,81,true);
        if(failures>0)throw new AssertionError("motion failures: "+failures);
    }
}
