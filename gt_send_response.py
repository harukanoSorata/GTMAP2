import json, subprocess, time, urllib.request, urllib.error
sn="MPN25LJ0P0643050P"; tok="GT_6D067E2673C4D2778E1CDE3604AAA9F7C0146825BC5C93B2"; mid="b82e7603-4760-4a5f-adc5-30d64d468892"; cid="0185a120-31e6-432d-9fb1-69461241e830"
resp=json.dumps({"result":0,"message":"success","method":"getStatus","data":{"ok":True}})
pub=subprocess.run(["mosquitto_pub","-h","127.0.0.1","-p","1883","-u",tok,"-i",sn,"-t","devices/command/response/"+mid,"-m",resp,"-q","1"],capture_output=True,text=True,timeout=15)
print("pub",pub.returncode,pub.stderr)
time.sleep(2)
req=urllib.request.Request("http://127.0.0.1:8080/api/gt/app/auth/login",data=json.dumps({"username":"kayjoe_e2e","password":"Kayjoe123!"}).encode(),headers={"Content-Type":"application/json"},method="POST")
login=json.loads(urllib.request.urlopen(req).read().decode()); token=login["data"]["token"]
req=urllib.request.Request("http://127.0.0.1:8080/api/gt/app/commands/"+cid,headers={"Authorization":"Bearer "+token})
print(urllib.request.urlopen(req).read().decode())
