import json, time, threading, urllib.request, urllib.error
import paho.mqtt.client as mqtt

BASE="http://127.0.0.1:8080"
SN="MPN25LJ0P0643050P"
DEVICE_TOKEN="GT_6D067E2673C4D2778E1CDE3604AAA9F7C0146825BC5C93B2"
event=threading.Event()
received={}

def on_connect(client, userdata, flags, rc, properties=None):
    print("device connected rc", rc)
    client.subscribe("devices/command/%s/+" % SN, qos=1)

def on_message(client, userdata, msg):
    print("device received", msg.topic, msg.payload)
    parts=msg.topic.rsplit("/",1)
    received["mid"]=parts[1]
    resp=json.dumps({"result":0,"message":"success","method":"getStatus","data":{"ok":True}})
    client.publish("devices/command/response/"+parts[1], resp, qos=1)
    event.set()

def call(method,path,body=None,token=None):
    data=None if body is None else json.dumps(body).encode(); h={"Content-Type":"application/json"}
    if token: h["Authorization"]="Bearer "+token
    req=urllib.request.Request(BASE+path,data=data,headers=h,method=method)
    try: r=urllib.request.urlopen(req,timeout=10); return r.status,json.loads(r.read().decode())
    except urllib.error.HTTPError as e: return e.code,json.loads(e.read().decode())

status, login=call("POST","/api/gt/app/auth/login",{"username":"kayjoe_e2e","password":"Kayjoe123!"})
token=login["data"]["token"]

client=mqtt.Client(client_id=SN, protocol=mqtt.MQTTv311)
client.username_pw_set(DEVICE_TOKEN, None)
client.on_connect=on_connect
client.on_message=on_message
client.connect("127.0.0.1",1883,60)
client.loop_start()
time.sleep(2)

status, cmd=call("POST","/api/gt/app/devices/454ca20b-5f29-4e35-8ba5-422cc2a065ad/commands",{"method":"getStatus","params":{},"clientRequestId":"e2e-cmd-3"},token)
print("command",status,cmd)
cid=cmd.get("data",{}).get("commandId") if status<400 else None
event.wait(timeout=10)
print("received", received)
time.sleep(2)
if cid:
    print("final status", call("GET","/api/gt/app/commands/"+cid,None,token))
client.loop_stop(); client.disconnect()
