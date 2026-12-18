package local.mineagent;

import java.util.*;
import local.mineagent.Route.Cell;

public final class RouteTest {
    static int checks;
    static void check(boolean ok) {checks++;if(!ok)throw new AssertionError("check "+checks);}
    static class Ground implements Route.Map3 {
        HashMap<Cell,Integer> h=new HashMap<>();
        Set<Cell> stone=new HashSet<>();
        int top(Cell p){return h.getOrDefault(new Cell(p.x(),0,p.z()),0);}
        void put(int x,int z,int y) {h.put(new Cell(x,0,z),y);}
        public boolean stand(Cell p){return p.y()==top(p) && clear(p) && clear(p.offset(0,1,0));}
        public boolean clear(Cell p){return p.y()>=top(p) && !stone.contains(p);}
    }
    static Cell start=new Cell(0,0,0);
    static List<Cell> solve(Ground g,Cell goal) {
        var s=new Route.Search(g,start,goal,22,Set.of());
        int calls=0;
        while(!s.advance(17,Long.MAX_VALUE))check(++calls<130);
        var r=s.path();
        check(r.getFirst().equals(start));
        for(int i=1;i<r.size();i++)check(g.step(r.get(i-1),r.get(i)));
        return r;
    }
    public static void main(String[] args) {
        Ground g=new Ground();
        check(solve(g,new Cell(15,0,0)).size()==16);
        g.put(2,0,6);g.put(2,1,-8);
        check(solve(g,new Cell(8,0,0)).getLast().x()==8);
        g.put(1,0,1);
        check(g.step(start,new Cell(1,1,0)));
        g.stone.add(new Cell(0,3,0));
        check(!g.step(start,new Cell(1,1,0)));
        g=new Ground();
        for(int z=-30;z<=30;z++)g.put(3,z,-5);
        check(solve(g,new Cell(6,0,0)).getLast().x()==2);
        g.put(1,0,2);
        check(!g.step(start,new Cell(1,0,1)));
        g=new Ground();
        for(int z=2;z<8;z++)g.put(0,z,1);
        check(Trajectory.jump(g,.5,.75,0,0,0,.15,true,true)==Trajectory.Decision.RUN);
        check(Trajectory.jump(g,.5,1.2,0,0,0,.12,false,false)==Trajectory.Decision.RUN);
        g.stone.add(new Cell(0,3,2));
        check(Trajectory.jump(g,.5,.75,0,0,0,.15,true,true)==Trajectory.Decision.DETOUR);
        g.stone.clear();g.put(0,3,-4);
        check(Trajectory.jump(g,.5,.75,0,0,0,.15,true,true)==Trajectory.Decision.DETOUR);
        Random random=new Random(154);
        for(int i=0;i<100;i++){
            g=new Ground();
            for(int j=0;j<130;j++)g.put(random.nextInt(20)+1,random.nextInt(19)-9,random.nextInt(9)-4);
            solve(g,new Cell(20,0,0));
        }
        for(int angle=-1080;angle<=1080;angle++) {
            double err=Route.wrap(angle),a=0;
            check(err>=-180 && err<180);
            for(int i=0;i<150;i++) {
                double next=Route.rotate(a,err-a,1.0/60,235);
                check(Math.abs(next-a)<=235.0/60+.00001 && Math.abs(err-next)<=Math.abs(err-a));
                a=next;
            }
            check(Math.abs(err-a)<.01);
        }
        var w=new Route.Watch();
        for(int i=0;i<13;i++)check(!w.stuck(0,0));
        check(w.stuck(0,0));
        w.reset();
        for(int i=0;i<100;i++)check(!w.stuck(i*.14,0));
        System.out.println("RouteTest OK checks="+checks);
    }
}
