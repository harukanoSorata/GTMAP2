p = "/opt/egtbox/gt/server/internal/mqtt/client.go"
s = open(p, encoding="utf-8").read()
old = "if !token.WaitTimeout(15*time.Second) {"
new = "if !token.WaitTimeout(90*time.Second) {"
assert old in s, "old string not found"
s = s.replace(old, new)
open(p, "w", encoding="utf-8").write(s)
print("patched client connect timeout")
