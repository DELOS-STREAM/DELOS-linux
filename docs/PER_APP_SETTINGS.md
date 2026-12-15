# Per-app stream settings

## Purpose

Every app of a PC's library can override the stream, display, audio and controls settings of the user's profile. This
document specifies the App settings screen, which settings can be overridden, how values are inherited and
stored, and how a launch reads them.

## Scope

| Covered here | Specified elsewhere |
|---|---|
| The App settings screen, reset and Undo | Pixel positions of the screen: `GameSettingsLayout` and [gui/MENUS_AND_SETTINGS.md](gui/MENUS_AND_SETTINGS.md#12-per-app-settings) |
| The per-app keys, inheritance, codec bitrate slots | The global settings and profiles: [SETTINGS.md](SETTINGS.md) |
| Automatic saving from the stream menu | The upscaler and gyro smoothing themselves: [STREAM_QUALITY.md](STREAM_QUALITY.md) |
| How a launch reads the values | |

The classes keep the older `GameSettings*` names; the user-visible word is "app".

## Behavior

### The screen

The screen opens from an app's context menu on the home screen, **App settings**. It is built from the shell's
own components (`GameSettingsScreen.kt`). The numbers below repeat the constants of `GameSettingsLayout`.

- **Banner** (`GameSettingsLayout.BANNER_HEIGHT`, the top 290 stage px): the app's artwork blurred like the
  home background (the Appearance hero blur, the cached lens bitmap of the home screen) and fading into the
  page; the hero, else the cover or the PC's art as on the home screen, else the generated placeholder art. A
  scrim keeps the text legible on bright art. On it: the eyebrow "APP SETTINGS · <PC>", the app's name, a chip
  that says how many settings are custom for this app ("3 custom settings") or "Follows your profile",
  and the **Reset all** pill.
- **Tabs**: Stream / Display / Audio / Controls, at the same height as the global settings' tabs (`SettingsLayout.TABS_Y`; L1/R1
  and a tap; never focusable), each with the number of its custom settings.
- **List** (from y=296, 1080 wide at a 1920 stage): the shared rows with the gliding plate. **Panel** on the
  right: the global settings panel (520 wide) with the focused option's icon, name, a source box (**Custom for
  this app** with the profile's value, or **From profile** with the current value), its help and the note
  "Saved automatically · applies next stream"; under the icon it all scrolls as one area when it is longer than
  the panel. Nothing focused: how many settings are custom.
- L1/R1 change tabs, left/right adjust choices and sliders, A changes a value, B returns to the home screen.
  Touch uses the same controls.

A setting this app overrides is marked on its row: a violet (accent3) tint, a **CUSTOM** badge and
"Profile: <value>" instead of "From profile". An override equal to the profile value is still an override.

Resetting never asks for confirmation; each action shows a toast with **Undo** (Y on the controller or a
tap, while the toast is visible; it writes back only what the reset removed, including the codec bitrate
slots, and keeps anything changed since):

- **X** on a focused custom row resets it to the profile value ("Back to the profile value"); a pill
  "Reset to profile value" with the X glyph fades in on that row and the hint bar shows X. The right
  menu button still opens the row's context menu with the same **Reset to profile value** (custom rows
  only). With a finger or a mouse as the input, a round reset button is shown on every custom row (the
  input kind decides, the last input: [CONTROLS_AND_TEXT.md](gui/CONTROLS_AND_TEXT.md#input-kind)).
- **Reset all** is the pill on the banner. It clears all of this app's overrides ("All settings follow
  the profile again"), is dimmed and skipped by the D-pad while the app has no custom settings, and
  after it acts the focus returns to the row last focused.

Focus order: the list is entered on its first row. **Up** from the first row (a fresh press) goes to
the Reset all pill (the only focusable thing above the list; tabs are touch only as in the global
settings); **Down** from the pill returns to the row last focused. Rows are left and entered with
Up/Down as before; Left/Right adjust the focused row.

### Inheritance and codec bitrates

The per-app keys are listed under "Settings" below. A key that is not in that list is a profile setting.

- The rows are those of the global settings' Stream, Display, Audio and Controls tabs, with the same sections, order, row
  kinds, hardware rules and dependencies (`GameSettingsStore.rowKeys`, from `SettingsLayout`), less the app-wide rows listed
  under "Settings" below. Text rows (custom resolution, custom refresh rate, manual bitrate) open the same dialog as in
  Settings and write this app's value. Rumble feel is one row over the stored rumble preset keys
  (`GameSettingsStore.RUMBLE_FEEL_KEYS`): picking a feel writes them all, and resetting the row removes them all. The
  on-screen controls' opacity and the statistics corner are the global screen's own rows, with the same title and range.
  The gyroscope rows are on Controls → Motion; Gyro smoothing is disabled while neither source is on in this app's
  effective values. The upscaler (on/off `checkbox_sgsr`, mode `list_sgsr_quality`, neural model `list_pearl_net`, sharpness `seekbar_sgsr_sharpness`,
  supersampling quality `list_sgsr_supersampling_level`, 1 = 1x, 2 = 2x) is on Display → Enhancement.
- Each row says **From profile** or **Custom for this app**. Unchanged values follow later edits to
  the user profile. Changes are saved immediately and apply when the next stream starts or resumes.
- Each selected codec keeps its own bitrate for this user, PC and app. Switching away saves the
  current bitrate only when the app owns a bitrate override; inherited profile values are never
  captured. Switching to a codec with a saved value restores it as an app override.
- With no saved value, first use of PyroWave always writes its recommended bitrate, creating an
  override when necessary. First use of an ordinary codec from another ordinary codec keeps the
  current bitrate and inheritance. Leaving PyroWave for an ordinary codec with no saved app value
  removes the bitrate override, so the app follows the profile's current bitrate again.
- Hand edits change the current bitrate but update its codec slot only when switching away.
  Returning to PyroWave restores its saved value, including a hand-edited value. Resolution/FPS/HDR
  changes while PyroWave is selected still recalculate its recommendation; other codecs keep their
  bitrate on quality edits. Recalculation becomes the saved PyroWave value when leaving that codec.
- With effective codec PyroWave, the bitrate row and live help also show the recommendation from the
  effective (inherited or overridden) resolution/FPS/HDR, separately from the chosen bitrate. The
  row keeps its inheritance label; other codecs show no additional recommendation.
- Resetting the bitrate row removes that app's current override and all its codec bitrate slots.
  Reset all also removes all slots, without changing other apps or the profile.
- The upscaler rows are unavailable for H.264, HEVC and AV1 on devices below OpenGL ES 3.1.
  An unknown stored supersampling level is read as 1x; a saved 2x that does not fit falls back to 1x
  like the live choice.
- Custom resolution and refresh rate definitions are per-app rows too; the resolution and FPS rows offer the app's own.
- Appearance, Covers, Devices and About, and the app-wide rows below, continue to come from the user profile.

DELOS Tide (`list_frame_generation`) is a Display override set in App settings and read by the launch snapshot. A change
in the stream menu applies live and is kept by the save rule below (a PlayStation stream keeps it in `PsPrefs` through
`frameGenSaveValues`). See [FRAME_GENERATION.md](FRAME_GENERATION.md) and [PS_REMOTE_PLAY.md](PS_REMOTE_PLAY.md).

### The stream menu saves to the running app

There is no save button. Every stream-menu change of a setting applies live and is written by `MenuSaveRule` as this
app's own value (owner, 2026-11-29: the stream menu tunes the game that is running, so the change shows as custom in this
app's settings and the profile, main Settings, stays as it was). A key that is not per-app is written to the profile.
It covers the touchscreen mode (`MouseModeController.setStreamMouseMode`), on-screen controls show/hide and opacity, touch
sensitivity, the local mouse cursor, the statistics overlay (`toggleHUD`: `checkbox_enable_perf_overlay` and
`_lite`), the upscaler (on/off, mode, sharpness, supersampling), frame generation, gyro smoothing, rumble feel (the whole
preset, `MenuSaveRule.target`) and rumble intensity. The upscaler, frame generation and gyro smoothing are debounced
(`MenuAutoSave`): a slider drag or held D-pad writes once, 500 ms after the last change; closing the menu or ending the
stream writes at once, so the last value set wins. Opening the menu writes nothing. No toast is shown. A stream started
without its launch identity (no snapshot, PC or app ID in the intent) has no per-app store and writes the profile.

A PlayStation stream keeps writing its PlayStation settings (`PsPrefs`): upscaler, frame generation, gyro smoothing,
rumble feel and video scale mode as before; on-screen controls, touch sensitivity and the local cursor are not saved there.
The bitrate's Apply stays live only (it asks the host for a runtime bitrate, which may be capped; saved defaults are
unchanged). Screen brightness, zoom, microphone mute and screenshots are actions, not settings.

The saved values apply to future launches only; the running stream keeps its own (the launch snapshot is fixed). Both
codecs (MediaCodec and PyroWave, both through the DELOS output stage) read the same live values. The supersampling level saved is the one in effect, so a
2x that the output stage already fell back from is saved as 1x. The mode is saved by its stored value, so Sharpen only (`sharpen`)
is saved and restored like DELOS Pearl; the level is still written, but Sharpen only ignores it.

`GameSettingsStore` stores sparse, typed values under `ui_game_<PC hash>_<app ID>_<setting key>` in
the user's `ui_profile_<UUID>` preferences. PC UUID plus host app ID distinguishes libraries; titles
and artwork do not affect identity. Creating a user copies these values with the other profile
settings, including private codec bitrate slots. Later edits are independent; deleting a user deletes
their overrides/slots too (after the 10 s undo period of the profile toast, see `ProfileStore.delete`;
`ProfileDeleteUndoTest` covers it), and removing a PC in Devices deletes both for every user, also in
profiles that are only waiting to be purged. Slot keys use the
same per-app prefix and never inherit the profile's codec slots or appear in effective-value maps,
the settings catalog or the stream's launch snapshot.

### Launch integration

`GameLauncher.startIntent` is the one place that builds an app's start intent: it reads the effective
virtual-display setting and attaches a snapshot of the per-app options to the `DelosStreamActivity` intent. The
Delos UI (`GameLauncher.prepare`) and launcher/PC shortcuts (`ShortcutTrampoline`) both use it, so every way to
start an app streams with that app's overrides. External-display launches carry the snapshot on the nested
stream intent. `ProfilesManager.getOverlayingSharedPreferences` applies this snapshot only when called with
that stream Activity (or a context wrapping it). No active profile is changed and no temporary global values
are written. Unrelated options retain the existing profile behavior. The snapshot survives Activity
recreation through its intent, and another app receives its own values at launch.

## Settings

The per-app rows are `GameSettingsStore.STREAM_KEYS`, `DISPLAY_KEYS`, `AUDIO_KEYS` and `CONTROLS_KEYS` (`ROW_KEYS`, in
the order of `SettingsLayout`); the stored keys are `GameSettingsStore.KEYS` (the rows, with Rumble feel replaced by its
stored preset keys). Defaults, ranges and choices are those of the profile setting with the same key
([SETTINGS.md](SETTINGS.md)). Every key is read at launch through the snapshot (`GameSettingsStore.overlay`, also for the
control screen of an external display): `PreferenceConfiguration.readPreferences`, the touchscreen mode, the rumble
intensity and the statistics corner.

App-wide, never per app (`GameSettingsStore.APP_WIDE`): `ui_sounds`, `ui_haptics`, `ui_stream_menu_buttons`,
`ui_stream_menu_swipe`, `checkbox_back_game_bar` (how the menu opens; its help depends on the menu buttons), the second
screen rows (`display_second_role`, `display_main_screen`, `display_companion_dim`, `display_companion_dim_minutes`), the
device's screens and USB (`checkbox_enable_fullexdisplay`, `checkbox_usb_bind_all`: the launch picks the screen and the USB
driver service claims devices where no game is known), the actions and links (`link_test`, `link_use_recommended`,
`import_special_button_file`, `option_help_custom_keys`, `option_reset_osc_preference`) and the hidden key-layout keys
(`PhoneOnlySettings.KEYS`, except `seekbar_osc_opacity`).

| Tab | Section | Keys |
|---|---|---|
| Stream | Video | `list_resolution`, `list_fps`, `seekbar_bitrate_kbps`, `video_format`, `list_pyrowave_chroma`, `checkbox_enable_hdr`, `edit_diy_w_h`, `custom_refresh_rate`, `edit_diy_bitrate`, `seekbar_metered_bitrate_kbps`, `checkbox_unlock_fps` |
| Stream | Timing | `frame_pacing`, `pref_low_latency_frame_balance`, `checkbox_ultra_low_latency`, `checkbox_async_decode` |
| Stream | Network | `checkbox_prevent_packet_loss` |
| Display | Picture | `list_video_scale_mode`, `list_display_cutout`, `seekbar_resolution_scale_factor`, `checkbox_auto_orientation`, `checkbox_auto_invert_video_resolution`, `checkbox_enable_view_top_center`, `checkbox_full_range` |
| Display | Enhancement | `checkbox_sgsr`, `list_sgsr_quality`, `list_pearl_net`, `seekbar_sgsr_sharpness`, `list_sgsr_supersampling_level`, `list_frame_generation` |
| Display | Refresh | `list_vrr`, `checkbox_reduce_refresh_rate`, `checkbox_enforce_display_mode` |
| Display | Displays | `checkbox_use_virtual_display`, `checkbox_enable_pip` |
| Display | Statistics | `checkbox_enable_perf_overlay`, `checkbox_enable_perf_overlay_lite`, `ui_stats_position` |
| Audio | Stream audio | `list_audio_config`, `checkbox_enable_audiofx`, `checkbox_sound_on_device`, `checkbox_host_audio` |
| Controls | Controllers | `checkbox_multi_controller`, `seekbar_deadzone`, `checkbox_flip_face_buttons`, `checkbox_usb_driver`, `checkbox_dualsense_usb`, `checkbox_enable_joyconfix`, `checkbox_gamepad_enable_battery_report` |
| Controls | Rumble | `checkbox_enable_rumble`, `list_rumble_feel` (stored as `RUMBLE_FEEL_KEYS`), `controller_rumble_intensity`, `checkbox_vibrate_fallback`, `checkbox_enable_device_rumble`, `seekbar_vibrate_fallback_strength` |
| Controls | Motion | `checkbox_gamepad_motion_sensors`, `checkbox_gamepad_motion_fallback`, `checkbox_force_device_motion`, `seekbar_gyro_smoothing` |
| Controls | Mouse and touch | `checkbox_mouse_emulation`, `analog_scrolling`, `mouse_mode_list`, `checkbox_absolute_mouse_mode`, `seekbar_trackpad_sensitivity_x`, `seekbar_trackpad_sensitivity_y`, `checkbox_trackpad_swap_axis`, `checkbox_trackpad_drag_drop_vibration`, `seekbar_trackpad_drag_drop_threshold`, `checkbox_enable_touch_sensitivity`, `checkbox_enable_global_touch_sensitivity`, `checkbox_enable_touch_sensitivity_rotation_auto`, `seekbar_touch_sensitivity_opacity_x`, `seekbar_touch_sensitivity_opacity_y`, `seekbar_touchpad_sensitivity_opacity`, `seekbar_touchpad_sensitivity_y_opacity`, `checkbox_remember_zoom_pan`, `checkbox_gamepad_touchpad_as_mouse`, `checkbox_mouse_local_cursor`, `checkbox_mouse_nav_buttons`, `checkbox_multi_touch_gestures` |
| Controls | On-screen controls (touchscreen only) | `checkbox_show_onscreen_controls`, `seekbar_osc_opacity`, `checkbox_hide_osc_when_has_gamepad`, `checkbox_vibrate_osc`, `checkbox_only_show_L3R3`, `checkbox_show_guide_button`, `checkbox_enable_analog_stick_new`, `seekbar_osc_free_analog_stick_opacity` |
| Controls | Physical keyboard | `checkbox_force_qwerty`, `checkbox_right_alt_as_meta`, `checkbox_ignore_synth_events`, `checkbox_enable_commit_text` |
| Controls | On-screen keyboard | `onscreen_keyboard_autofit`, `seekbar_onscreen_keyboard_height`, `seekbar_onscreen_keyboard_width`, `list_onscreen_keyboard_align_mode`, `seekbar_keyboard_axi_opacity`, `checkbox_vibrate_keyboard`, `checkbox_enable_sticky_modifier_key_virtual_keyboard` |
| Controls | Send keys | `checkbox_enable_clear_default_special_button` |
| Controls | Clipboard | `checkbox_smart_clipboard_sync`, `checkbox_smart_clipboard_sync_toast`, `checkbox_hide_clipboard_content` |

| Stored as | Where |
|---|---|
| `ui_game_<PC hash>_<app ID>_<setting key>` | The user's `ui_profile_<UUID>` preferences |

## Code map

| Path (under `app/src/main/java/com/limelight/`) | Role |
|---|---|
| `shell/screens/GameSettingsScreen.kt` | The screen and `GameSettingsLayout` |
| `shell/settings/GameSettingsStore.kt` | The keys, sparse storage, inheritance, reset, `backup` / `restoreMissing` |
| `shell/settings/MenuAutoSave.kt` | The debounced automatic save from the stream menu |
| `shell/data/GameLauncher.kt` | `startIntent`: the launch snapshot |
| `profiles/ProfilesManager.java` | `getOverlayingSharedPreferences`: applies the snapshot for the stream activity |
| `ShortcutTrampoline.java` | Launcher and PC shortcuts, through `GameLauncher.startIntent` |

## Verification

`GameSettingsTest` covers live inheritance, PC/app/user isolation, copying and deleting users, forgetting a
PC, persistence across store recreation, resetting one/all overrides, PyroWave bitrate guidance, the actual
`PreferenceConfiguration` stream reader, wrapped contexts and external-display intent forwarding. It also
covers the per-app key set (the four tabs, the app-wide rows left out, Rumble feel stored as its preset keys), an audio and
controls override read by a launch (audio configuration, face buttons, on-screen controls opacity, rumble intensity, statistics
corner) while another app keeps the profile's, Rumble feel as one custom row, and the stream menu's save rule
(`MenuSaveRule`: touch mode, on-screen controls opacity, the upscaler and the overlay go to the app where it has its own
value, else to the profile). The upscaler save values (`upscalerSaveValues`) are covered too: a later launch of the app
(and not of another app) reads them, including supersampling level 2, resets remove them,
an unknown stored level reads as 1x, the clamping of the saved values, and which launches can save. The
Undo of a reset (`backup` / `restoreMissing`) is covered too: it restores the removed values and codec
bitrate slots, keeps a value changed since, never writes a foreign key and touches no other app.
`MenuAutoSaveTest` covers the debounce with an injected clock (one write after the last change, flush, nothing on open, per-setting merge). `GameSettingsLabelTest` covers the pure screen rules (chip text, per-tab custom counts, the panel
summary, the "Profile: …" value labels). Debug preview of the look with fixed data:
`--es preview_screen game_settings [--ez preview_touch true] [--ez preview_auto true]`.

Device acceptance: open the settings of an app, check both tabs, change its resolution to 720p and
start or resume its stream. Verify 1280x720 in statistics, then check that the profile and
another app retain their resolution. Use X on a custom row (and the round button with touch), the row's
Reset to profile value in the right-menu, and the Reset all pill, then Undo (Y); check this app follows the
profile again. Check the banner (hero blur against the home screen, an app without artwork, bright art under
the title), Up from the first row to Reset all and Down back to the same row, Reset all dimmed without
custom settings, tab switches after scrolling, one feedback event per switch, touch
adjustment, help scrolling and focus returning to the home screen.

Device acceptance for the menu's automatic save: in a stream, open Stream menu → Upscaler, switch the upscaler
on and change mode, sharpness and supersampling quality; close the menu (no save button, no toast). End the stream and
open App settings → Display: the four rows say Custom for this app (the profile's Display settings unchanged). Start
the app again and check the upscaler comes up as set last (status line, statistics); another app keeps the profile
values. Opening the menu alone must not make any row custom. Reset all returns it.

### Not verified

- The redesigned screen (hero banner) has no recorded device run in this document.
- Variable refresh rate, PyroWave chroma and Asynchronous decoding as per-app settings have no recorded device run.

## Related

- [SETTINGS.md](SETTINGS.md), [GUI.md](GUI.md), [STREAM_QUALITY.md](STREAM_QUALITY.md).
- The idea of per-app settings is credited to MoreOrLessSoftware's Moonlight X; this is an original implementation.
  See [CREDITS.md](CREDITS.md).

## Evidence (2026-10-25)

AYN Odin 2 Portal, first version of the screen: the unit tests of that day passed (51, seven of them for these
settings), the debug build and Android lint passed, and the ARM64 build was installed on the device. The owner
confirmed that the appearance, the controller navigation, a per-app resolution and the isolation from the
profile and from another app worked. The redesigned screen (hero banner), Variable refresh rate, PyroWave chroma
and Asynchronous decoding as per-app settings were added later and have no recorded device run here.
