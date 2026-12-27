# Carnet for Android

Carnet for Android is the phone side of [Carnet](https://github.com/CommanderSouza/carnet), a
notes app laid out like Obsidian and working on the same vaults: a plain folder of Markdown
files. Both apps open the same vault, which [Navette](https://github.com/CommanderSouza/navette-android)
keeps in sync with the computer. Carnet does no syncing of its own. Under its icon
it is called Notes (Notas in Portuguese).

<img src="docs/screenshot.png" alt="Carnet for Android" width="720">

## Obsidian compatibility

The vault stays exactly as Obsidian keeps it, so Obsidian, desktop Carnet and this app can share it:

- Notes are `.md` files saved as typed, frontmatter included. Nothing is converted.
- `[[Wikilinks]]`, `[[Note|alias]]`, `[[Note#Heading]]` and `![[embeds]]` resolve like Obsidian's
  (exact path first, then by note name). Following a link to a missing note creates it.
- Pictures are attachments, as in Obsidian: a picked or shared picture is saved in the vault's
  attachment folder and embedded in the note. By default that folder is `Images` at the top of the
  vault (made the first time a picture is added), not the vault's top level. When the vault's
  `.obsidian/app.json` sets `attachmentFolderPath` (Default location for new attachments: `/` the
  vault's top level, `name` a vault folder, `./` the note's folder, `./name` a folder beside the
  note), that is used instead, and Use `[[Wikilinks]]` and New link format are followed too, the
  same way desktop Carnet does. `![[photo.png]]` is found by name, wherever the picture is.
  To make Obsidian use the same folder, set its Default location for new attachments to "In the
  folder specified below" and `Images`. `![[photo.png]]`, `![](photo%20one.png)` and
  Obsidian's sizes (`|300`, `|300x200`) all show in the reading view. Pictures on the web are not
  fetched; their address shows as a link.
- Bookmarks are read from and written to `.obsidian/bookmarks.json`, groups and unknown fields kept.
- Deleted notes go to the vault's `.trash` folder.
- Carnet's own state (tabs, cards, graph, settings) lives in the app, never inside the vault.

## Features

The desktop's features, laid out for a phone:

- **Notes**: an editor that colours the Markdown, with a formatting bar above the keyboard
  (links to notes, tasks, lists, headings, bold, italic, strikethrough, highlight, code, quote;
  Insert: picture, external link, footnote, table, callout, rule, code and math blocks, comment)
  and undo. A **Reading** view renders headings, lists, tappable tasks, callouts, quotes, tables,
  code, properties, pictures, embedded notes and links; long press a block to copy it, its
  Markdown or the whole note, or to add a picture below it. Tap a picture to open it.
  Notes save by themselves shortly after typing stops.
- **The reading view is editable**, like Obsidian's Live Preview a block at a time: tap a
  paragraph, heading, list item or table and it turns into its Markdown, where you type while the
  rest of the note stays rendered; the check button (or Back) shows it rendered again, and the
  picture button adds pictures at the cursor. Tap below the last block to start a new paragraph.
- **Tables**: `.tsv` and `.csv` files open in Carnet too. Reading view shows them as a table
  whose header row stays at the top; a wide table scrolls sideways, and a long press copies a
  row. The edit view shows the plain text, and the status line counts rows and columns. Tables
  are dots in the graph view, linked to the notes that mention them (`[[games.tsv]]`).
- **Find in note** (⋮ menu or the command palette): marks every match in the editor, the reading view and
  tables, with a count and arrows to go through them.
- **Tabs** with back and forward history; a note opens in one tab only.
- **Side panel** (the folder icon at the top left): Files (long press for new note or folder
  here, rename, move, delete, bookmark), Search across all notes, Bookmarks, and the vault switcher.
- **Right panel**: backlinks and unlinked mentions, outgoing links, tags, properties and the
  outline (tap a heading to jump to it); the whole vault's tags and properties from the views.
- **Graph view**: notes and their links with the desktop's forces. Pinch to zoom, drag to pan,
  tap to open; long press a note to light it and its neighbours, and drag to move it. Display:
  group by folder, folder clouds, shade by links, show tags, spacing, group spacing.
- **Cards View**: every note as a card, bookmarks on top. Long press and drag a card onto another
  to reorder; long press for its colour, size (width in columns, free height) and more.
- **Quick switcher**, **command palette**, and in the ⋮ menu **missing links** (like
  `carnet check-links`), the vaults and **Settings** (fonts and sizes for editing and reading,
  readable line length).
- Looks like Escale: its colours, its roundness for every corner, its search field and grouped rows.
- **Quick Notes**: share text to Carnet, or use the "Quick note" shortcut on its icon, to add
  `- [YYYY-MM-DD HH:MM] TEXT` to `Quick Notes.md`, like the desktop's `carnet capture`. Shared
  pictures go there too, one line each, saved in the vault's attachment folder.
- Changes from Navette or other apps show up within two seconds. If a note changed elsewhere
  while you typed, your version is saved and the other one is kept beside it.

## Setting it up

0. Install it with [Obtainium](https://obtainium.imranr.dev) from
   `https://github.com/CommanderSouza/carnet-android`, or download the APK from the releases.
1. Sync the vault to the phone with Navette (by default Carnet opens `Cloud/Notes`).
2. Open Carnet and allow **All files access**, so it can read and write the notes.

With [Escale](https://github.com/CommanderSouza/escale) as the launcher, notes also show up in its search and
recent-notes widget. Only Escale can ask for them: Carnet checks its signing certificate.

## Build

```
mise exec -- gradle testDebugUnitTest assembleDebug
```

The core (`local.carnet.core`) is a port of the desktop's vault and Markdown code, with its
tests. The design is in [docs/PLAN.md](docs/PLAN.md). `fish tools/release.fish` publishes the
version in `app/build.gradle.kts` (signed with the key in `~/.secrets/`).

## License

GPL-3.0-or-later. See [LICENSE](LICENSE).

## Credits

Thanks to these open source projects:

- [Obsidian](https://obsidian.md)'s vault format, which Carnet follows so the notes work in both.
- [Jetpack Compose and Material 3](https://developer.android.com/jetpack/androidx) (Apache-2.0): the interface.
- [Material Symbols](https://github.com/google/material-design-icons) (Apache-2.0): the icons.
- [Kotlin coroutines](https://github.com/Kotlin/kotlinx.coroutines) (Apache-2.0): background work.
