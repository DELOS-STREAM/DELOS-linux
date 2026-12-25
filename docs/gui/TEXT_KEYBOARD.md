# Keyboard for text fields

## Purpose

How text is typed into the interface's own fields with a controller: the DELOS keyboard, its layouts, its buttons and the way the edited
field moves into it. The keyboard over a stream, which sends keys to the PC, is specified in [FULL_KEYBOARD.md](FULL_KEYBOARD.md).

## Which keyboard opens

| Input when the field is activated | Keyboard |
|---|---|
| Controller or TV remote | The DELOS keyboard |
| Finger, mouse or hardware keyboard | The system's |
| Any, with **Always use the system keyboard** on (`checkbox_system_text_keyboard`, Settings → Controls → On-screen keyboard) | The system's |
| Any, in Japanese, Korean or Chinese | The system's: they need an input method |

1. The two keyboards are never up together. A field that hands itself to the DELOS keyboard never starts the input method
   (`ui/Controls.kt`, `TextFieldPill` → `TextEntry.open`), and one that is up is hidden first.
2. The keyboard that opened stays until the field is finished, also when the player changes to touch: its keys take fingers too.
3. A hardware keyboard types into the field while the DELOS keyboard is open. Enter finishes, Escape closes.
4. The PlayStation sign-in is a web page and keeps the system keyboard.

## Buttons

| Button | Does |
|---|---|
| A | Types the focused key. Held for 400 ms on a letter with accents it opens their strip |
| B | Deletes and repeats; on an empty field it closes the keyboard |
| X | Space |
| Y | Shift for one character; twice quickly locks it; once more turns an automatic capital off |
| L1 / R1 | Move the cursor |
| L2, held | The small character on each key |
| Start | Done: the field's action (the next field, or the dialog's confirm) |
| Back (a remote) | Closes the strip, then the keyboard |

The stream's keyboard has the same mapping, except that Start only closes it.

## Layouts

`TextLayouts.kt` has English, Spanish, French and Portuguese (QWERTY), Czech and German (QWERTZ) and Ukrainian (ЙЦУКЕН with the ABC / АБВ
key to Latin). The layout follows the app's language. A language with accents shows the most frequent one small on its key (L2); every
accent is in the strip of the held key. `?123` opens the symbols. A PIN gets a number pad.

- A secret field (a key, a passphrase, a PIN) shows dots; its eye shows the characters until the keyboard closes. In Ukrainian it opens on
  Latin letters.
- Names and searches start each word with a capital by themselves.
- Pasted text loses its line breaks and is cut at the field's length.

## Look and motion

1. The keys are the Full keyboard's (`FullKeyboard.kt`: `KeyFace`, `KeyLegend`, `KeyBubble`). Letter keys are 122 wide, their height is the
   Full keyboard's; on a compact stage the keyboard takes at most .78 of the height (`TextKeyboardMetrics`). It is a part of the app, not of the
   video, so it follows the theme: a light bar with light keys in the light one (`keyboardPalette`), where the stream's keyboard stays dark.
2. The edited field becomes the keyboard's top bar: [Field morph](../DESIGN_SYSTEM.md#field-morph). Its label is the dialog's title, its
   count the length. A dialog steps aside meanwhile and stays composed, with its values and focus.
3. The hint bar shows the keyboard's buttons; the typing language stands at its start on stages at least 1900 wide.

## Code map

| File | Role |
|---|---|
| `keyboard/TextEntry.kt` | The hand-over between a field and the keyboard, which keyboard opens, `FieldTarget` |
| `keyboard/TextInputState.kt` | Everything the keyboard does; no timers of its own |
| `keyboard/TextLayouts.kt` | Layouts, symbols, PIN pad, accents |
| `keyboard/TextKeyboardLayer.kt` | Drawing, the field's flight, the accent strip |
| `ShellActivity.android.kt` | `typeInField`, `moveInField`: a pad's keys and axes |

DELOS for Linux has no system keyboard on the screen (`TextEntry.onlyKeyboard`): the DELOS keyboard opens there for a finger too and in every
language, on the English layout where a language has none, and the setting is not shown. A mouse or a hardware keyboard opens none.

## Verification

- `TextLayoutsTest`, `TextInputStateTest`, `TextEntryTest`.
- Emulator, 2026-12-22: a profile name in English and Czech, a PIN and a passphrase, a masked key, the settings search; stages 1920 × 1080,
  2400 × 1080, 1440 × 1080 and 1240 × 1080.

- Emulator as a TV (`--ez preview_tv true`), 2026-12-25, with a virtual remote (`uinput`) that reports what the TCL RC833 does: the name
  field opens the DELOS keyboard, OK types, held it opens the accents, Back closes the strip and the keyboard, and the same after a mouse
  was used. Before, a remote pressed after a mouse or keyboard counted as that one where no gamepad was connected, and the system's
  keyboard opened.

### Not verified

- A real controller on a device: L2 as an axis, the stick, holding A.
- A real Android TV with its remote.
