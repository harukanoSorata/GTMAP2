import subprocess
def q(sql):
    cmd = ["sudo","docker","exec","gt-platform-postgres-1","psql","-U","postgres","-d","gtmap","-c",sql]
    print("SQL:", sql)
    print(subprocess.check_output(cmd, text=True, stderr=subprocess.STDOUT))
q("select id,module_sn,online_status,last_valid_lat,last_valid_lon,last_message_at from device_assets order by created_at desc limit 3;")
q("select device_asset_id,payload from device_telemetry_latest;")
