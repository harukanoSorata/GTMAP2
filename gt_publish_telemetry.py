import json, subprocess
payload = json.dumps({"moduleSn":"MPN25LJ0P0643050P","lat":22.5431,"lon":114.0579,"online":True,"speed":0})
cmd = ["mosquitto_pub","-h","127.0.0.1","-p","1883","-u","GT_6D067E2673C4D2778E1CDE3604AAA9F7C0146825BC5C93B2","-i","MPN25LJ0P0643050P","-t","devices/telemetry","-m",payload,"-q","1","-d"]
print("run", " ".join(cmd[:-3]))
r = subprocess.run(cmd, capture_output=True, text=True, timeout=15)
print("rc", r.returncode)
print(r.stdout)
print(r.stderr)
