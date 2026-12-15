# Carnet for Android: plan

The phone side of [Carnet](https://git.disroot.org/souzaricardo/carnet). Both apps work on the
same Obsidian-compatible vault, a plain folder of Markdown files, and Navette (desktop and
Android) keeps that folder in sync through Disroot's WebDAV. Carnet itself does no syncing.
The goal is to drop Obsidian from the phone.

## Decisions

- **Stack**: native Kotlin, Jetpack Compose, Material 3 Expressive with the device's dynamic
  colours, Material Symbols Rounded as `res/drawable/sym_*.xml`. AndroidX only, with no Google
  services. Same toolchain as Navette and Tirelire for Android: `mise.toml` (Temurin 21, Gradle
  9.9.3), AGP 9.5.3, compileSdk 37.1, minSdk 34.
- **Ids**: `local.carnet.android`; debug builds `local.carnet.android.debug` ("Carnet debug"),
  so they install beside the release.
- **The core is a port, not shared code**: `local.carnet.core` translates the desktop's
  `vault.cpp`, `markdown.cpp`, tag collection, card excerpts and the graph's forces into pure
  Kotlin with no Android imports, so its unit tests (ported from the desktop's `tests/`) run on
  the JVM. A rule change (link resolution, Markdown parsing, bookmarks) is made in both repos.
- **Files**: the vault is a real folder (default `/sdcard/Cloud/Notes`, where Navette's pair puts
  it), read and written with plain file I/O. That needs **All files access**, as Navette and
  Tirelire have. Every save goes to a hidden temporary file that is renamed over the note, so a
  sync never picks up half a note (Navette skips hidden files).
- **Obsidian compatibility**, exactly as the desktop: notes saved as typed, wikilinks resolved by
  path then by name, `.obsidian/bookmarks.json` edited in place (unknown fields kept), deleted
  notes go to `.trash`, Carnet's own state never inside the vault (app preferences).
- **Changes from elsewhere**: the vault is checked every two seconds while the app is open (a
  fingerprint of names, sizes and times, as on the desktop). A note with no unsaved typing
  reloads by itself.
- **Language**: English, like the desktop.
- **Releases**: signed APK on Disroot and Codeberg releases, installed and updated by Obtainium
  from Codeberg. One release key for life, `~/.secrets/carnet-android.jks` with a random
  password in `carnet-android.pass`, never in the repo or the cloud.

## Screens (the desktop's features, laid out for a phone)

- **Note** (the main screen): the top bar has the drawer, the note's name (tap to rename), the
  Edit/Reading toggle, the right-panel button and a menu (bookmark, move, delete, copy, tabs).
  Edit shows the Markdown with colours and a formatting bar above the keyboard (bold, italic,
  strikethrough, highlight, code, link, task, list, heading, quote, and Insert: footnote, table,
  callout, rule, code and math blocks). Reading renders headings, lists, tappable tasks,
  callouts, quotes, tables, code, properties, embeds (images and notes) and links; a long press
  copies a block. A status line shows backlinks, words and characters. Notes save by themselves
  shortly after typing stops.
- **Tabs and history**: each opened note is a tab; a note opens in one tab only. Back and forward
  history per tab; the system back gesture goes back.
- **Drawer** (the desktop's left sidebar): Files, Search and Bookmarks; new note, new folder,
  collapse all; the vault switcher at the bottom (vaults list, open another folder, manage).
  Long press a file or folder for rename, move, delete, bookmark.
- **Right panel** (bottom sheet): backlinks and unlinked mentions, outgoing links, tags,
  properties and the outline (tap a heading to jump); the whole vault's tags and properties
  when no note is open.
- **Graph view**: every note and its links, the same forces as the desktop. Pinch to zoom, drag
  to pan, tap opens a note; a long press holds and lights a note and its neighbours, and dragging
  then moves it. Display panel: group by folder, folder clouds, shade by links, show tags,
  spacing, group spacing. A folder filter. Options, zoom and position are remembered.
- **Cards View**: every note as a card, bookmarked ones on top, then by last change until
  reordered by dragging (long press). Card colours (none, primary, secondary, tertiary), card
  width in columns and free height by dragging a corner, Reset card size. Folder filter and text
  filter. Saved per vault in the app's preferences.
- **Quick switcher** and **command palette** (the search button and the overflow menu).
- **Settings**: font and size for editing and for reading, readable line length.
- **Capture** (the desktop's `carnet capture`): sharing text to Carnet, or the "Quick note"
  launcher shortcut, appends `- [YYYY-MM-DD HH:MM] TEXT` to `Quick Notes.md`.
