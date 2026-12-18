// Headless sanity check for the self-contained report. No browser, network or external packages.
const fs=require("node:fs"),vm=require("node:vm"),assert=require("node:assert/strict")
const str=fs.readFileSync(process.argv[2],"utf8").split("<script>")[1].split("</script>")[0]
const elements=new Map()
const create=()=>({children:[],value:0,
    replaceChildren(){this.children=[]}, append(c){this.children.push(c)},setAttribute(){},
    getContext(){return new Proxy({},{get:(o,k)=>o[k]||(()=>{})})}})
const document={createElement:create,getElementById(id){
    if(!elements.has(id))elements.set(id,create());return elements.get(id)
}}
const run=vm.createContext({document})
vm.runInContext(str,run,{timeout:1000})
const count=elements.get("runs").children.length
assert.ok(count>0)
for(let k=0;k<count;k++){
    elements.get("runs").onchange({target:{value:k}})
    const buttons=elements.get("list").children
    assert.ok(buttons.length>=1)
    for(let j=0;j<buttons.length;j++){
        buttons[j].onclick()
        assert.equal(elements.get("slider").value,j)
        assert.ok(!elements.get("pos").textContent.includes("undefined"))
        assert.ok(elements.get("bag").children.length)
    }
}
console.log("Replay OK, sessions",count)
