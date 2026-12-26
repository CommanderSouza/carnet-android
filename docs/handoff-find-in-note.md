# Handoff: find in note, and a square Display button

Branch `duet/find-in-note`, from `main` at 0.5.0. Written by a Duet session for Claude Code on Ricardo's machine.
The desktop apps have branches of the same name: `carnet` and `lucarne`.

## Finished

- **Find in note**, from the ⋮ menu and the command palette. The bar sits over the note, with the count, previous, next and
  close inside Escale's search field. The keyboard's search key goes to the next match, and back closes the bar.
  - Edit view: matches are marked in the Markdown, and the view scrolls to the current one.
  - Reading view: matches are marked in the text as it reads, so also across bold and links, and in properties, tasks,
    quotes, callouts, tables and code.
  - `.csv` and `.tsv`: it goes from row to row, and the current row is lit.
  - It ignores case. It opens empty each time, starts at the match nearest to what is on the screen, and stays open when
    you switch between the edit and reading views.
- **Graph view**: the Display button follows the corner setting (`MaterialTheme.shapes.small`). It was a circle even with
  roundness 0. The desktop's button already followed it.

Where it is: `core/Find.kt` finds the matches, without Android; `FindBar.kt` has the bar, its state (`Finder`) and the marks;
`Reading.kt`, `NoteView.kt` and `TableFile.kt` show them.

## Half done

Nothing.

## Not done on purpose

- No "match case" button, which the desktop has: the bar is narrow on a phone. No replace either.
- The texts are only in English. The app has no string resources, and `PLAN.md` says "English, like the desktop"; look.md's
  English and pt-BR rule would mean moving every text of the app first.
- The version is not raised, and there is no release.

## Checked

- `gradle :app:testDebugUnitTest :app:recordRoborazziDebug` passes, 63 tests. `FindTest` covers the matching; `ScreensTest`
  types in the bar, presses the arrows and closes it, in the edit view, the reading view and a table.
- The pictures `find_*`, `find_edit_*`, `find_table_*` and `graph_*` were looked at in light and dark, roundness 0 and 24.
  The demo vault has one more note, `Garden/Ferns.md`, so the older pictures changed too.

## Never tested

- On a real phone: the real keyboard, scrolling with a finger, and very long notes.
- As a minified release build.

## Found on the way, not changed

- `GraphView` asks for a new frame without end, also after the graph has come to rest. That may cost battery while the graph
  is open. It is also why the graph's screenshot test moves the clock by hand.

## To test

1. Open a long note, ⋮, Find in note, type a word that comes up far down: the view must go to it, clear of the keyboard.
2. Go through the matches with the arrows and the keyboard's search key. After the last comes the first.
3. Switch between editing and reading with the bar open: the matches stay marked.
4. In the reading view, tap a paragraph to edit it while the bar is open, change a match, and leave it: the count follows.
5. Back closes the bar first, and only then leaves the note.
6. Search in a wide `.csv` table and in a long code block.
7. Graph view with roundness 0 and with 24: the Display button.

## Next step

Test the list above on the phone, merge into `main`, raise the version and release as usual.
