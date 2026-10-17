import json, time, re, subprocess, urllib.request, urllib.error
BASE="http://127.0.0.1:8080"; SN="MPN25LJ0P0643050P"; TOK="GT_6D067E2673C4D2778E1CDE3604AAA9F7C0146825BC5C93B2"
def call(method,path,body=None,token=None):
    data=None if body is None else json.dumps(body).encode(); h={"Content-Type":"application/json"}
    if token: h["Authorization"]="Bearer "+token
    req=urllib.request.Request(BASE+path,data=data,headers=h,method=method)
    try: r=urllib.request.urlopen(req,timeout=10); return r.status,json.loads(r.read().decode())
    except urllib.error.HTTPError as e: return e.code,json.loads(e.read().decode())
status, login=call("POST","/api/gt/app/auth/login",{"username":"kayjoe_e2e","password":"Kayjoe123!"})
token=login["data"]["token"]
sub=subprocess.Popen(["mosquitto_sub","-h","127.0.0.1","-p","1883","-u",TOK,"-i",SN,"-t","devices/command/%s/+"%SN,"-C","1","-W","40","-v","-d"],stdout=subprocess.PIPE,stderr=subprocess.PIPE,text=True)
time.sleep(4)
status, cmd=call("POST","/api/gt/app/devices/454ca20b-5f29-4e35-8ba5-422cc2a065ad/commands",{"method":"getStatus","params":{},"clientRequestId":"e2e-cmd-2"},token)
print("cmd",status,cmd)
out,err=sub.communicate(timeout=45)
print("rc",sub.returncode); print("out",out); print("err",err)
m=re.search(r"/devices/command/[^/]+/([^ ]+) (.*)",out)
print("match", m.groups() if m else None)
if m:
    mid=m.group(1); resp=json.dumps({"result":0,"message":"success","method":"getStatus","data":{"ok":True}})
    pub=subprocess.run(["mosquitto_pub","-h","127.0.0.1","-p","1883","-u",TOK,"-i",SN,"-t","devices/command/response/"+mid,"-m",resp,"-q","1"],capture_output=True,text=True,timeout=15)
    print("pub",pub.returncode,pub.stderr)
    time.sleep(2)
    cid=cmd["data"].get("commandId"); print("status", call("GET","/api/gt/app/commands/"+cid,None,token))
