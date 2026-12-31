# Changelog

## 0.1.3

- Restore redistributable candidate discovery and metadata classification with bounded reads, source-root containment and no implicit execution trust.

- Release qualified unstable, testing and stable source from their matching branches; preserve existing version tags.

## 0.1.2

- `wine`: Wine build naming and the ELF checks that decide whether a device can run a build (`WineBuildRules`), which
  Wine options apply to which build on which CPU (`WineOptionPlan`), and the prefix helpers that only touch files:
  ICU DLLs for .NET (`WineIcu`), the XAudio2 registry repair (`WineXAudioRegistry`) and copying a prefix's saves
  (`WinePrefixSaves`). Moved from droidtop's runtime-windows with their tests (mytop-project/tracker#960).

## 0.1.1

- `launch`: older Ren'Py builds whose `lib` folders carry no Python prefix start through their own Linux launcher too.

## 0.1.0

- `launch`: reading a program's architecture from its ELF header, the command that runs it through FEX or Box64
  without root, and how a Ren'Py game's own Linux launcher is started for the binaries it ships
  (mytop-project/tracker#962). Takes mytop-containers 0.1.0 (`arch`) as `vendor/mytop-containers`.

- The repository, holding Wine and Proton builds, emulators, launch templates as data.
