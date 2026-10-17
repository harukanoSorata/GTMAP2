import subprocess
sql = "update device_assets set mqtt_username = 'GT_DpI3afWDgoL8wfKdq3m80btNkmwq_npm', updated_at = now() where module_sn = 'MPN25LJ0P0643050P';"
cmd = ["sudo","docker","exec","gt-platform-postgres-1","psql","-U","postgres","-d","gtmap","-c",sql]
print(subprocess.check_output(cmd, text=True, stderr=subprocess.STDOUT))
cmd2 = ["sudo","docker","exec","gt-platform-postgres-1","psql","-U","postgres","-d","gtmap","-c","select module_sn,mqtt_username,online_status from device_assets where module_sn='MPN25LJ0P0643050P';"]
print(subprocess.check_output(cmd2, text=True, stderr=subprocess.STDOUT))
