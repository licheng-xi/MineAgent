import pathlib,sys,time,unittest
from unittest.mock import patch

sys.path.insert(0,str(pathlib.Path(__file__).resolve().parents[1]))
import plan

class PlanTests(unittest.TestCase):
    def setUp(self):
        self.s=dict(world="a",run="b",state="running",mode="mission",pos=[80.5,65,90.5],
                    at=time.time()*1000,clock=2100,ack="",hp=18,food=10,protocol=3,inventory={},
                    decision=dict(order=1,skill="idle",busy=False))
    def after(self,op):
        return self.s|dict(decision=dict(last=op,order=2,result=plan.OUTCOMES[op],busy=False),ack="uuid")
    def test_parse(self):
        self.assertEqual(plan.parse("go 40 -13 / stair east 3 / eat"),
            [plan.Goal("go",40,-13),plan.Goal("stair",3,1),plan.Goal("eat")])
        for bad in ("","go 1 0 /","eat / night","stair 1 2","sow 25","eat 1","eval x","go 1 1 ; ls","/".join(["eat"]*9)):
            with self.assertRaises(ValueError):plan.parse(bad)
    def test_craft(self):
        done=self.after("bread")
        g=plan.Goal("bread")
        self.assertEqual(plan.check(g,self.s,done,"uuid"),"missing_product")
        done["inventory"]={"minecraft:bread":1}
        self.assertIsNone(plan.check(g,self.s,done,"uuid"))
        self.assertEqual(plan.check(g,self.s,done|{"hp":16},"uuid"),"health_dropped")
        self.assertEqual(plan.check(g,self.s,done|{"run":"c"},"uuid"),"session_changed")
        self.assertEqual(plan.check(g,self.s,done,"other"),"session_changed")
    def test_height(self):
        g=plan.parse("go3 80 65 90")[0]
        self.assertEqual((g.x,g.y,g.z),(80,65,90))
        self.assertIsNone(plan.check(g,self.s,self.after("go3"),"uuid"))
        other=self.after("go3")|dict(pos=[80.5,70,90.5])
        self.assertEqual(plan.check(g,self.s,other,"uuid"),"wrong_height")
        with self.assertRaises(ValueError):plan.parse("go3 80 90")
    def test_position(self):
        g=plan.Goal("go",80,90)
        self.assertIsNone(plan.check(g,self.s,self.after("go"),"uuid"))
        done=self.after("go")|dict(pos=[94.5,65,90.5])
        self.assertEqual(plan.check(g,self.s,done,"uuid"),"off_target")
        done["decision"]["last"]="evade"
        self.assertEqual(plan.check(g,self.s,done,"uuid"),"unexpected_transition")
    def test_no_send_on_risk(self):
        self.s["threat"]=["mob",0,0,0,10]
        with patch.object(plan.agent,"read_state",return_value=self.s),patch.object(plan.agent,"propose") as send:
            self.assertEqual(plan.execute(None,plan.parse("survey / go 80 90"))["reason"],"risk")
            send.assert_not_called()
    def test_stop_after_mismatch(self):
        with patch.object(plan.agent,"read_state",return_value=self.s),patch.object(plan.agent,"propose",return_value="uuid") as send, \
            patch.object(plan.agent,"observe",return_value=self.s),patch.object(plan.agent,"settle",return_value=self.after("bread")):
            result=plan.execute(None,plan.parse("bread / eat"))
            self.assertEqual(result["reason"],"missing_product")
            self.assertEqual(len(result["remaining"]),2)
            send.assert_called_once()
    def test_external_control(self):
        with patch.object(plan.agent,"read_state",side_effect=[self.s,self.s|dict(ack="new"),self.s]), \
             patch.object(plan.agent,"propose") as send:
            self.assertEqual(plan.execute(None,plan.parse("survey"))["reason"],"state_changed")
            send.assert_not_called()
    def test_full_chain(self):
        f=self.after("bread")|dict(inventory={"minecraft:bread":1})
        g=self.after("eat")|dict(food=15,ack="ate")
        g["decision"]["order"]=3
        with patch.object(plan.agent,"read_state",side_effect=[self.s,self.s,f,g]),patch.object(plan.agent,"propose",side_effect=["uuid","ate"]), \
            patch.object(plan.agent,"observe",side_effect=[f,g]),patch.object(plan.agent,"settle",side_effect=[f,g]):
            result=plan.execute(None,plan.parse("bread / eat"))
            self.assertEqual(result["completed"],["bread","eat"])
            self.assertIsNone(result["reason"])

if __name__=="__main__":unittest.main()
