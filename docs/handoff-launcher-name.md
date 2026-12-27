# Handoff: the name in the launcher

For Claude Code on Ricardo's machine. Branch `duet/launcher-name`, from `main` at `f8e777e` (0.6.0). Written 2026-12-27 by a Duet session.

## What was asked

Carnet shows as "Notes" in the launcher. Courrier gets the same on its own `duet/launcher-name` ("Mail").

## What changed

- The launcher activity has its own label, `app_launcher_name`: Notes, and Notas in pt-BR, as Contacts, Phone and Messages do it. Debug builds
  show "Notes debug".
- `app_name` stays Carnet: Android's app settings, uninstalling, and everything inside the app.
- One sentence in the README.

## Worth knowing

- Escale's search finds an app by the label under its icon, so typing "Carnet" no longer finds it; "Notes" does.
- Recent apps shows the activity's label too, so it says Notes there.

## Checked here

A debug build and the release resources: the labels were read from the built files in both languages. The 31 core tests
(`local.carnet.core`) pass. The 4 screen tests could not run: Maven Central refused the Android jar that Robolectric needs. Run them with
`mise exec -- gradle testDebugUnitTest`. Nothing ran on a phone.

## To test on the phone

1. After the update the icon in Escale says Notes (Notas in Portuguese), and one pinned or put in a folder before still opens.
2. A name given to it by hand in Escale stays as it was.
3. The notes widget and notes in Escale's search still open Carnet.

## Next step

Build the signed release, merge, and delete this file.
