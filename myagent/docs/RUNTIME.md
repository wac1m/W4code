# Runtime design (the hard part)
Problem: Android 10+ blocks running programs from app-writable storage, so you can't just download node/python and exec them.
Plan, in tiers (each works without the next):
0. In-process tools (files, grep, GitHub REST) -- no executables. Already the base of the agent.
1. `run_shell` via PRoot + Alpine (this folder). PRoot ships as `libproot.so` in the APK's native-lib dir (executable by design);
   it loads Alpine binaries itself. Gives bash, git, node, npm, python, pip, ripgrep. Ping `scripts/fetch-proot.sh` fetches the binaries in CI.
2. (Later, only if tier 1 fails on your phone) embedded interpreters in-process: Chaquopy (Python), nodejs-mobile (Node).
Known risks to test on the POCO F3 first:
- Xiaomi/HyperOS may kill child processes in the background: keep runs inside the foreground AgentService and exempt the app from battery limits.
- Git inside Documents (FUSE storage): no symlinks/exec bits. Set `git config core.fileMode false` and `core.symlinks false`.
- First install downloads ~150 MB (rootfs + packages): show progress, allow resume.
- Binaries from Termux are GPL/LGPL: keep a Licences screen and offer source links.
Test order: (a) app opens (b) `echo hi` in proot (c) `git --version`, `node -v`, `python3 -V` (d) clone a repo into /work.
