# mytop-runners

Shared code for droidtop, Pythia, Enginehost and droidtop-agent: Wine and Proton builds, emulators, launch templates as data (mytop-project/tracker#807), prefixes and copy-on-write (#584), per-game runner settings.

One of the shared libraries of mytop-project/tracker#867, in the split the owner approved on 2026-11-21
(mytop-project/tracker#960, step 1.0). Where its code comes from: new.

**Shared code with versions, not releases** (owner, 2026-11-21: "these libraries aren't standalone… They're shared
code", then "we still make pinned versions, we just don't make releases. We can build them for testing and stuff, we
wanna be able to use versioning"). Programs pin a version tag (vX.Y.Z). CI here builds and tests the library and
builds the programs that pin it against each change; it publishes no releases or release builds.

- **Platform-neutral:** no Android-only code; an Android adapter, where one is needed, is a separate, marked module.
  The programs also target mobile Linux.
- **Replace in place:** code moves here in the change that deletes the copy it replaces in a program.
- Licence: GPL-3.0 (see `LICENSE`).

## Modules

- `:launch` (`dev.droidtop.shared.runners`): a program's architecture, the translated command, Ren'Py's Linux launcher choice.
- `:wine` (`dev.droidtop.shared.runners.wine`): what makes a Wine or Proton build usable (its installed name, the ELF
  facts that decide whether a device can run it) and which Wine options apply to which build on which CPU
  (`WineBuildRules`, `WineOptionPlan`), plus the prefix helpers that touch only files: ICU DLLs (`WineIcu`), the
  XAudio2 registry repair (`WineXAudioRegistry`) and prefix save copying (`WinePrefixSaves`), and the redistributable rules in `wine.redist` (`PeInfo` reads an installer's
  version block and unverified certificate subject, `RedistTable` classifies metadata, `RedistFinder` finds bounded installer
  candidates in a game folder without following symlinks. None of these methods verify Authenticode or authorize execution). Pure JVM. Moved from droidtop's `:runtime-windows`, where the same cases are
  still run against it (droidtop compiles this module's sources and its tests).
