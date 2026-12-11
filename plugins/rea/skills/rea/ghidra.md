# Pseudo-C decompiling with Ghidra

Ghidra (the NSA's free reverse-engineering suite) is the engine behind REA's `decompiler` group: with it installed,
`open_binary` and `procedure_pseudo_code` return real pseudo-C for any binary. IDA, Hopper and Kuna work with that
group too, but **IDA Free is GUI-only and ships as a proprietary installer**, so it can not run headless on this
phone — Ghidra's `analyzeHeadless` fills its place (same job, fully scriptable).

## Installed?

```sh
command -v analyzeHeadless || ls /root/tools/ghidra/support/analyzeHeadless 2>/dev/null || \
  ls /opt/aishub/tools/ghidra/support/analyzeHeadless 2>/dev/null
```

Missing → tell the user: Settings → REA · Reverse Engineering → install **Ghidra decompiler** (or run
`bash <setup>/rea-setup.sh ghidra`). It needs the `java` step (OpenJDK 21) and about 700 MB of disk; the download is
the latest official release from github.com/NationalSecurityAgency/ghidra.

## Headless session (works on .so, ELF, dex, jar, firmware images…)

Import and analyze once (a timeout keeps a huge binary from running for hours):

```sh
mkdir -p ~/re/<name>/proj && cd ~/re/<name>
analyzeHeadless proj myproj -import ./libnative.so -analysisTimeoutPerFile 600
```

Dump the pseudo-C of every function to a file with a small script (write it once, reuse it):

```sh
cat > ~/re/decomp.py <<'EOF'
from ghidra.app.decompiler import DecompInterface
from ghidra.util.task import ConsoleTaskMonitor
out = open("/tmp/ghidra-c.txt", "w")
d = DecompInterface(); d.openProgram(currentProgram)
n = 0
for f in currentProgram.getFunctionManager().getFunctions(True):
    r = d.decompileFunction(f, 60, ConsoleTaskMonitor())
    if r and r.decompileCompleted():
        out.write("=== %s @ %s ===\n%s\n" % (f.getName(), f.getEntryPoint(), r.getDecompiledFunction().getC()))
        n += 1
        if n >= 300: break          # big binaries: first 300 functions; drop the cap to go further
out.close()
EOF
analyzeHeadless proj myproj -process libnative.so -noanalysis -postScript ~/re/decomp.py
grep -A40 '=== Java_com_example_check' /tmp/ghidra-c.txt     # then read the C
```

- `-process` reuses the analyzed project — do not re-import for follow-up scripts.
- The script is Jython (Ghidra's built-in Python): keep it plain Python 2/3-compatible statements.
- One function at a time is cheaper on big libraries: filter by name inside the loop (`if "check" not in f.getName(): continue`).
- Output lands in `/tmp/ghidra-c.txt`; grep it instead of printing everything into the chat.

## With REA's MCP tools

When the `decompiler` group is enabled (Settings → REA → Tool groups), the engine is this Ghidra install:

1. `open_binary {path}` — imports and analyzes the binary, returns a session.
2. `procedure_pseudo_code {…}` — pseudo-C of a function of that session (page results with `inspect_analysis_view`).

If the tools answer that no engine is found, re-run the `ghidra` step and restart the REA server.

## Limits

- Analysis costs RAM and time: a 20 MB library can take many minutes on a phone; prefer objdump/rizin for quick
  facts (`native.md`) and reach for Ghidra when pseudo-C is actually needed.
- Scripts run in the container/chroot, not on Android: files must be reachable there (the paths above already are).
