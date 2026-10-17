import os
base = "/opt/egtbox/gt"
text_ext = (".sql", ".conf", ".yml", ".yaml", ".go", ".kt", ".ts", ".vue", ".json", ".md", ".env", ".example", ".dockerignore", "Dockerfile")
for root, dirs, files in os.walk(base):
    for f in files:
        if f.endswith(text_ext) or f == "Dockerfile":
            p = os.path.join(root, f)
            try:
                b = open(p, "rb").read()
            except Exception:
                continue
            if b.startswith(b"\xef\xbb\xbf"):
                open(p, "wb").write(b[3:])
                print("stripped BOM", p)

emqx = os.path.join(base, "deploy/emqx/emqx.conf")
s = open(emqx, encoding="utf-8").read()
if "data_dir" not in s:
    s = 'node {\n  data_dir = "/opt/emqx/data"\n}\n\n' + s
    open(emqx, "w", encoding="utf-8").write(s)
    print("patched emqx node.data_dir")
print("---- emqx.conf ----")
print(open(emqx, encoding="utf-8").read())
