package local.mineagent;

import java.util.*;

// All distances are in blocks. A cell names the air at the player's feet.
final class Route {
    record Cell(int x,int y,int z) {
        Cell offset(int dx,int dy,int dz) {return new Cell(x+dx,y+dy,z+dz);}
        double distance(double px,double pz) {return Math.hypot(x+.5-px,z+.5-pz);}
        double distance(Cell c) {return Math.hypot(x-c.x,z-c.z);}
        static Cell at(double x,double y,double z) {
            return new Cell((int)Math.floor(x),(int)Math.floor(y+.001),(int)Math.floor(z));
        }
    }

    interface Map3 {
        boolean stand(Cell p);
        boolean clear(Cell p);
        // Returns a valid stance within one vertical block of the last support.
        default Cell support(Cell p) {
            if(stand(p)) return p;
            if(stand(p.offset(0,1,0))) return p.offset(0,1,0);
            if(stand(p.offset(0,-1,0))) return p.offset(0,-1,0);
            return null;
        }
        default boolean step(Cell a,Cell b) {
            int dx=b.x-a.x, dz=b.z-a.z,dy=b.y-a.y;
            if(Math.max(Math.abs(dx),Math.abs(dz))!=1 || Math.abs(dy)>1 || !stand(b)) return false;
            if(dy>0 && !(clear(a.offset(0,2,0)) && clear(a.offset(0,3,0)) && clear(b.offset(0,2,0)))) return false;
            if(dy<0 && !clear(b.offset(0,2,0))) return false;
            if(dx==0 || dz==0) return true;
            // No clipping across corners or cutting diagonally over a gap.
            for(Cell corner:new Cell[]{a.offset(dx,0,0),a.offset(0,0,dz)}) {
                if(stand(corner)) {
                    if(dy>0 && !(clear(corner.offset(0,2,0)) && clear(corner.offset(0,3,0)))) return false;
                } else if (dy==0 || !stand(corner.offset(0,dy,0)) || !clear(corner.offset(0,dy+2,0))) return false;
            }
            return true;
        }
    }

    private record Node(Cell cell,Node prev,double g,double h,double f,long seq) {}
    static final class Search {
        final Map3 map;
        final Cell start,goal;
        final int range;
        final Set<Cell> avoid;
        private final PriorityQueue<Node> pending=new PriorityQueue<>(
            Comparator.comparingDouble(Node::f).thenComparingDouble(Node::h).thenComparingLong(Node::seq));
        private final Map<Cell,Double> costs=new HashMap<>();
        private Node best;
        int visits;
        long seq;
        boolean finished;
        Search(Map3 map,Cell start,Cell goal,int range,Set<Cell> avoid) {
            this.map=map;this.start=start;this.goal=goal;this.range=range;this.avoid=Set.copyOf(avoid);
            double h=start.distance(goal);
            best=new Node(start,null,0,h,h,seq++);
            costs.put(start,0.0);pending.add(best);
        }
        // Incremental, so even a blocked destination cannot monopolize a frame.
        boolean advance(int limit,long until) {
            while(!finished && !pending.isEmpty() && visits<1250) {
                if(limit--<=0 || (limit%4==0 && System.nanoTime()>=until)) return false;
                Node cur=pending.remove();
                Cell a=cur.cell;
                if(costs.get(a)<cur.g) continue;
                visits++;
                if(cur.h<best.h-1e-5 || (cur.h==best.h && cur.g<best.g)) best=cur;
                if(cur.h==0 || (a.distance(start)>=range && cur.h<start.distance(goal)-range*.50)) {
                    best=cur;finished=true; break;
                }
                if(a.distance(start)>=range+4) continue;
                for(int dx=-1;dx<=1;dx++) for(int dz=-1;dz<=1;dz++) {
                    if(dx==0 && dz==0) continue;
                    for(int dy:new int[]{0,1,-1}) {
                        Cell b=a.offset(dx,dy,dz);
                        if(avoid.contains(b) || !map.step(a,b)) continue;
                        double g=cur.g+(dx!=0 && dz!=0?1.41421356:1)+(dy>0?1.35:dy<0?.42:0);
                        if(cur.prev!=null && (a.x-cur.prev.cell.x!=dx || a.z-cur.prev.cell.z!=dz)) g+=.32;
                        if(g+1e-5<costs.getOrDefault(b,Double.POSITIVE_INFINITY)) {
                            double h=b.distance(goal);
                            costs.put(b,g);
                            pending.add(new Node(b,cur,g,h,g+1.17*h,seq++));
                        }
                        break;
                    }
                }
            }
            finished=true; return true;
        }
        List<Cell> path() {
            ArrayList<Cell> result=new ArrayList<>();
            for(Node n=best;n!=null;n=n.prev) result.add(n.cell);
            Collections.reverse(result);
            return result;
        }
    }

    static double wrap(double a) { return a-Math.floor((a+180)/360)*360; }
    static double yaw(double dx,double dz) { return Math.toDegrees(Math.atan2(-dx,dz)); }
    static double rotate(double angle,double error,double dt,double cap) {
        double step=Math.min(cap*dt,Math.abs(error)*(1-Math.exp(-dt*14)));
        if(Math.abs(error)<.035) step=Math.abs(error);
        return angle+Math.copySign(step,error);
    }
    static final class Watch {
        private double sx,sz;
        private int n,still;
        void reset(){n=still=0;}
        boolean stuck(double x,double z) {
            if(n++==0){sx=x;sz=z;}
            if(n<7) return false;
            n=0;still=(Math.hypot(x-sx,z-sz)<.11)?still+1:0;
            return still>=2;
        }
    }
}
