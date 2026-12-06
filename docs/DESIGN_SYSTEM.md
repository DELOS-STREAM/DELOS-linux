# Delos design system

## Purpose

The approved catalog (owner, 2026-11-29) provides one entry point for the Delos design system: existing tokens, reusable components, behavior and effects, with an Android-to-Apple code map. This living specification does not approve a redesign or claim visual parity. Android remains the visual and behavioral reference; a platform substitution needs an explicit gap, not a silent change.

## Scope

This catalog indexes code rather than replacing the screen specifications. Layout, navigation and individual screen behavior remain in [GUI.md](GUI.md) and the specifications below.

| Specification | Owns |
|---|---|
| [Start and home](gui/START_AND_HOME.md) | Welcome, profiles, devices and library |
| [Menus and settings](gui/MENUS_AND_SETTINGS.md) | Settings, tabs, rows, help and contextual actions |
| [Stream menu](gui/STREAM_MENU.md) | Dock, popovers, stream controls and exit behavior |
| [Motion and colors](gui/MOTION_AND_COLORS.md) | Motion usage, toast lifecycle, color roles and problem cards |
| [Controls and text](gui/CONTROLS_AND_TEXT.md) | Input-kind hints, controller, pointer, text fitting and feedback |
| [Screen shapes](gui/SCREEN_SHAPES.md) | Stage geometry and compact layouts |
| [Game information](gui/GAME_INFO.md) | Overview, metadata and media viewer |
| [Artwork](gui/ARTWORK.md) | Artwork selection and loading |
| [Full keyboard](gui/FULL_KEYBOARD.md) | On-screen keyboard |
| [Shell architecture](gui/SHELL_ARCHITECTURE.md) | Layer ownership, routing and actions without confirmation |

Source notation in every table is `file:line · symbol`. Android paths beginning `ui/`, `screens/` or `settings/` are relative to `app/src/main/java/com/limelight/shell/`; other Android filenames in the tables are relative to that same directory. Apple filenames are relative to `Packages/DelosKit/Sources/DelosUI/` in DELOS for Apple. A counterpart means related implementation, not verified pixel or behavior identity. “Not verified” is an explicit gap where source inspection does not establish equivalence.

## Tokens

### Palettes and color roles

The palette tuple is `(base hue, base saturation, main hue, secondary hue, third hue, soft)`. Both dark and light formulas exist for each palette in Android `ui/Colors.kt:95 · delosColors` and Apple `Colors.swift:135 · DelosColors.init`. Swatches must be generated from those formulas, not a manually maintained hex list.

| Palette | Tuple | Android source | Apple counterpart | Gaps |
|---|---|---|---|---|
| Delos | `(222, 38, 40, 190, 335, false)` | `settings/AppearanceStore.kt:45 · Palette.DELOS` | `Colors.swift:57 · Palette.delos` | Visual parity not verified |
| Ember | `(195, 28, 12, 40, 330, false)` | `settings/AppearanceStore.kt:46 · Palette.EMBER` | `Colors.swift:57 · Palette.ember` | Visual parity not verified |
| Rose | `(285, 30, 345, 15, 205, false)` | `settings/AppearanceStore.kt:47 · Palette.ROSE` | `Colors.swift:57 · Palette.rose` | Visual parity not verified |
| Orchid | `(258, 36, 305, 270, 48, false)` | `settings/AppearanceStore.kt:48 · Palette.ORCHID` | `Colors.swift:57 · Palette.orchid` | Visual parity not verified |
| Dusk | `(232, 12, 268, 205, 330, true)` | `settings/AppearanceStore.kt:49 · Palette.DUSK` | `Colors.swift:57 · Palette.dusk` | Visual parity not verified |
| Iris | `(25, 22, 232, 190, 40, false)` | `settings/AppearanceStore.kt:50 · Palette.IRIS` | `Colors.swift:57 · Palette.iris` | Visual parity not verified |
| Graphite | `(220, 7, 205, 175, 45, true)` | `settings/AppearanceStore.kt:51 · Palette.GRAPHITE` | `Colors.swift:57 · Palette.graphite` | Visual parity not verified |
| Mint | `(190, 22, 150, 190, 330, true)` | `settings/AppearanceStore.kt:52 · Palette.MINT` | `Colors.swift:57 · Palette.mint` | Visual parity not verified |
| System-derived | Main hue from system; secondary main + 52° | `ui/Colors.kt:83 · SystemHues`, `:95 · delosColors` | `Colors.swift:135 · DelosColors.init`, `SystemAccent.swift` | Android reads wallpaper main and tertiary hues; Apple derives third hue at main + 150° (`Colors.swift:132–143`). Do not present a fixed swatch as the system palette |
| PlayStation | Separate fixed dark console palette | `ps/PsShell.kt:48 · playStationColors` | `Colors.swift:115 · DelosColors.playStation` | Not one of the eight profile palettes; no light counterpart in this constructor |

| Role | Use | Android source | Apple counterpart | Gaps |
|---|---|---|---|---|
| `bg`, `bg2` | Page and background gradient | `ui/Colors.kt:20,27–28,116,130 · DelosColors` | `Colors.swift:90,98–99,157–158,174–175 · DelosColors` | Compositing not verified |
| `surface`, `surface2`, `surface3` | Increasing surface opacity, not independent blur radii | `ui/Colors.kt:20,29–31,117,131 · DelosColors` | `Colors.swift:100–102,159–161,176–178` | Apple material adds its own body; see glass table |
| `line` | Quiet surface border | `ui/Colors.kt:32,118,132` | `Colors.swift:103,162,179` | Visual parity not verified |
| `text`, `text2`, `text3` | Main, secondary and muted text | `ui/Colors.kt:33–35,118,132` | `Colors.swift:104–106,163–165,180–182` | Contrast over actual artwork not verified |
| `accent`, `accent2`, `accent3` | Main interaction, secondary detail, small highlights | `ui/Colors.kt:36–49,119–121,133–135` | `Colors.swift:107–109,166–168,183–185` | Usage follows [Color roles](gui/MOTION_AND_COLORS.md#4-color-roles); do not turn the descriptive weights into a layout formula |
| `onAccent`, `onAccent3` | Text on filled accents | `ui/Colors.kt:40,53,122,136` | `Colors.swift:110,169,186,200` | Visual parity not verified |
| `glow`, `scrim` | Focus bloom and modal backdrop | `ui/Colors.kt:41–42,123–124,137–138` | `Colors.swift:111–112,170–171,187–188` | Glass and blur differ by platform |
| `accent3Line`, `accent3OnDark` | Faint third-color border; readable third color on dark art | `ui/Colors.kt:20,56,59 · DelosColors` | `Colors.swift:200 · onAccent3` is related, not equivalent | No corresponding named `accent3Line` / `accent3OnDark` token in `Colors.swift`; consolidation proposed |
| Status: `ok #9FEBBD`, `warn #FFD08A`, `bad #FFCDD4` | Semantic state, never palette substitution | `ui/Colors.kt:66–69 · StatusColors` | `NetworkWarningPill.swift:8–9 · warning/bad` | Apple has matching warning/problem literals here, not one shared `StatusColors` trio; full consumer migration not verified |
| Online green `#3DDC84` | Online device / PIN accepted | `ui/Controls.kt:571 · OnlineGreen` | `Colors.swift:23 · RGBA.onlineGreen` | Separate from semantic `ok`; do not merge them accidentally |
| Cover-derived colors | Game-matched accents | `ui/CoverColors.kt:12 · CoverColorCache`, `:45 · gameHeaderTint`, `ui/Backdrop.kt` | `GameColors.swift`, `Backdrop.swift:60` | Extraction and transition parity not verified; keep the previous result while the next is unavailable |

### Typography, dimensions and focus spacing

There is no complete named text-style scale in Android `ui/Fonts.android.kt` and `ui/Type.kt`: they own the families and `Symbol`, while sizes live at call sites (`ui/Controls.kt:165,172,223`). A shared style catalog is proposed; the table records existing use, not invented tokens.

| Token or pattern | Existing value / use | Android source | Apple counterpart | Gaps |
|---|---|---|---|---|
| Display family | Unbounded; headings and wordmark | `ui/Fonts.android.kt:25 · Unbounded` | `Typography.swift:25 · DelosFonts.unbounded` | Glyph rasterization and fallback parity not verified |
| Body family | Figtree; labels, values, descriptions | `ui/Fonts.android.kt:28 · Figtree` | `Typography.swift:29 · DelosFonts.figtree` | Android bundles weights through 800; resolved fallback metrics not verified |
| Icon family | Phosphor Regular → Fill on focus | `ui/Type.kt:24 · Symbol`, `ui/Symbols.kt` | `Typography.swift:41 · SymbolView`, `Symbols.swift` | Fill cross-fade uses `350 ms` (`Type.kt:30`, `Motion.swift:57`); no second icon pack |
| Heading | 64; compact 48, semibold, tracking −0.01 em | `ui/Controls.kt:159 · Heading` | `Components.swift:66 · Heading` | Compact subtitle top gap: Android 10 (`Controls.kt:173`), Apple 14 (`Components.swift:73`); not visually verified |
| Subtitle | 26, regular; Android line height 1.4 | `ui/Controls.kt:159 · Heading` | `Components.swift:66 · Heading` | SwiftUI line spacing is not proof of identical line-box metrics |
| Button / circle label | 26 semibold; compact pill 24 | `ui/Controls.kt:201 · PillButton` | `Controls.swift:7 · PillButton`, `Components.swift:95 · CircleItem` | Apple `PillButton` has no compact parameter (`Controls.swift:7–15`) |
| Circle metadata | 20 | `ui/Controls.kt:283 · CircleItem` | `Components.swift:95 · CircleItem` | Browser base uses optical 24; do not call that the app token |
| Settings label / value | Existing row-specific sizes, not one global body token | `ui/Rows.kt:162 · SettingRow` | `SettingsScreen.swift:712 · SettingRowView` | Apple labels 26 / values 23; complete cross-platform type audit not verified |
| Stage units | Convert design pixels through stage, not raw device dp/pt | `ui/Stage.kt:46 · StageMetrics`, `:69 · px`, `:77 · tpx` | `Stage.swift:24 · Stage` | Shape adaptations live in [Screen shapes](gui/SCREEN_SHAPES.md), not browser zoom |
| Pill / field height | Pill 76, compact 64; field 84 | `ui/Controls.kt:192–193 · PILL_HEIGHT/PILL_HEIGHT_COMPACT`, `:574 · FIELD_HEIGHT` | `Controls.swift:7 · PillButton`, `:89 · TextPill` | Compact pill API missing as above; field visual parity not verified |
| Device circles | 176 / big 220; gap 64; focus scale 1.16 | `ui/CircleRowFit.kt:10–25 · CircleRowLayout` | `Components.swift:95–118 · CircleItem` | Android defaults `big=false` (`Controls.kt:290`); Apple defaults `big=true` (`Components.swift:101`); callers must specify intent |
| Tile / pill focus look | Tile scale 1.055, ring 5+5; pill scale 1.08, ring 4+4 | `ui/FocusSpacing.kt:22–25 · TILE/PILL` | `Controls.swift:178 · focusLook`, `FocusSpacing.swift:30 · pillScale/pillRing` | Apple tile look is supplied by consumers, not a named `TILE` preset here |
| Clear focus gap | `gap ≥ 2 × reach + 8`; `reach = (scale−1) × size/2 + ring contribution` | `ui/FocusSpacing.kt:19,38–46 · CLEAR/FocusLook` | `FocusSpacing.swift:7,14–25 · clearance/reach/gap` | Apple additionally handles one-sided growth; use the actual ring scaling mode |
| Variable-width siblings | Measure widest item and enforce minimum gap | `ui/FocusSpacing.kt:61 · FocusRow` | `FocusSpacing.swift:30–31 · pillMaxWidth/pillGap/pillLineGap` | Android measurement-based row vs Apple named bounds; long-label parity not verified |
| Settings row spacing | 18 gap, ring geometry coupled to row look | `ui/Rows.kt:450–456 · SETTING_ROW_LOOK/SETTING_ROWS` | `SettingsList.swift:44 · SettingsListScroll`, `SettingsMotion.swift` | Do not copy 18 to arbitrary controls; row rings and scroll ownership need their existing hosts |

Focus-ring room is part of layout, not decoration. Use the existing spacing functions and preserve overflow room; the normative calculation and examples remain in [Focus spacing](GUI.md#focus-spacing) and engineering rule K8 in [Engineering rules](ENGINEERING_RULES.md).

### Glass and blur

| Surface / level | Android source and value | Apple counterpart | Gaps |
|---|---|---|---|
| Ordinary control glass | `ui/Layers.kt:137 · Modifier.glass`: backdrop blur 8 with supplied tint | `Glass.swift:8 · GlassRole.control`, `:34 · GlassShape` | Liquid Glass on OS 26+; plain tint before OS 26. Control glass tint share 0.45 (`:77`), interactive on iOS (`:82`). Not a numeric blur match |
| Navigation chrome | `ui/Bars.kt:499 · TopNav`, `ui/Layers.kt:137 · glass` | `Glass.swift:11 · GlassRole.chrome`, `Glass.swift · ChromeGlass` (top navigation and volume dial), `TopNav.swift:18` | Regular Liquid Glass, tint share 0.1 (`Glass.swift:70–74`), not a separate Android blur token |
| Reading panel | `ui/Layers.kt:196 · SideMenuLayer`: blur 28, `surface3` | `Glass.swift:14 · GlassRole.panel`, `TopNav.swift:251 · SideMenu` | Panel tint share 0.6; Android blur radius is not translated to an Apple radius |
| Full overlay scrim | `ui/Layers.kt:146–160 · Scrim`: blur 6 and `scrim` | `Layers.swift:228 · LayerScrim`, `:249 · LayerBackdropBlur` | Apple separately blurs content by 6 stage px; composition parity not verified |
| Light context scrim | `ui/Layers.kt:146–166 · Scrim`: 26% dim, no blur | `Layers.swift:228–245 · LayerScrim` | Related implementation; preserve the light mode rather than applying full modal blur |
| Glass over media | `ui/ContextMenuLayer.kt:102 · menuGlass`, `StreamMenuDraw.kt` | `Glass.swift:19 · glassOverMedia`, `:63–86 · GlassShape.glass` | Apple clear Liquid Glass + scrim tint share 0.85; screen-specific Android blur sources differ |
| Flat fallback / grouped glass | `ui/Layers.kt:127 · fallbackColorEffect`, `:138 · null backdrop source` | `Glass.swift:27 · glassFlat`, `:54–57 · fallback`, `:96 · GlassGroup` | Android fallback adjusts opacity; Apple pre-26 uses plain tint, `glassFlat` bypasses glass. Grouping is platform-specific |
| Caret cards | `ui/CardCaret.kt:14 · CardCaret`, `ui/ContextMenuLayer.kt:194 · menuCardPath` | `Glass.swift:113 · CaretCardGlass`, `CardCaret.swift` | Apple separates body glass and caret material; preserve this implementation rather than applying glass to an arbitrary outline |
| TV look — Android TV / Google TV (`TvLook.on`, `ui/InputKind.kt · isTvDevice`) | No live blur: glass is a dark plate in its shape (`ui/Layers.kt · tvPlate`); context menu and stream popover cards 94 % (`ContextMenuLayer.kt`, `StreamMenuPopover.kt · TV_CARD_ALPHA`), stream dock tiles 78 % (`StreamMenuLayout.kt · TILE_BACKING_ALPHA_TV`); no soft shadows, glows or sweep; stream menu text shadows sharp (`StreamMenuDraw.kt · menuTextShadow`); still backgrounds; plates drawn without clips. Measured reasons in [Performance](gui/PERFORMANCE.md#rules) | No tvOS look in DELOS for Apple yet | Apple TV port must follow these rules 1:1 when it starts; not implemented or verified on Apple |

Primary buttons, rings, progress bars and cover art are not glass (`Glass.swift:33`; Android primary fill `ui/Controls.kt:216`). The surface alpha levels come from `Colors.kt:117,131`, not a new “glass strength” preference.

### Motion

Durations below are milliseconds, distances are stage pixels. Reuse runtime helpers rather than copying a timing curve into each component.

| Token family | Android source and values | Apple counterpart | Gaps |
|---|---|---|---|
| Entrance / exit curves | `ui/Motion.kt:7 · EaseOut (.16,1,.3,1)`, `:29 · Motion.In (.5,0,.75,0)` | `Motion.swift:38,42 · easeOut/easeIn`, `:105 · out` | Render parity not verified |
| Focus spring curve | `ui/Motion.kt:10 · EaseSpring (.34,1.56,.64,1)` | `Motion.swift:40,101 · easeSpring/spring` | Cubic timing curve with overshoot, not a physical spring |
| Glide curve | `ui/Motion.kt:26 · Motion.Glide (.3,1.22,.42,1)` | `GlideRing.swift:74 · GlideRingHost`, `SettingsMotion.swift` | No named `Motion.glide` in `Motion.swift`; consumer equivalence not verified |
| Opacity / CSS curves | `ui/Motion.kt:32–41 · Ease/EaseIn/EaseOutCss/EaseInOut` | `Motion.swift:44 · ease` | Remaining CSS curves are not centralized in Apple `Motion` |
| Focus / press | `ui/Motion.kt:51–61 · FOCUS 420, PRESS 120, PRESS_HOLD 130, PRESS_GLOW 1.6`, `:127 · PRESS_SCALE .96` | `Motion.swift:50,68–70,90 · focus/press/pressHold/pressGlow/pressScale` | Use `ui/MotionKit.kt:158 · PressPulse` vs `Interaction.swift:12 · pressLook`; do not dispatch an action twice |
| Ring / row / fade | `ui/Motion.kt:64–78 · FADE 280, RING 560, ROW_FOCUS 520, RING_FOLLOW_MS 900` | `Motion.swift:53–55,75–76 · ring/ringIn 140/ringOut 110/fade/rowFocus` | Follow-window behavior is not represented by a matching named Apple token |
| Entrance / pop | `ui/Motion.kt:45,48,81–85 · ENTER 620, EXIT 240, POP_IN 560, POP_OUT EXIT, CARD_FADE_IN 336` | `Motion.swift:46,77–78 · exit/popIn/cardFadeIn`, `Entrance.swift:38 · EntranceLook` | No named Apple `enter=620` in `Motion.swift` |
| Stagger | `ui/Motion.kt:88–93,143–146 · ROW_DELAY 120, STAGGER_ROW 46, ROW_IN 420, MENU_DELAY 60, STAGGER_CAP 8, STAGGER_WINDOW 700` | `Motion.swift:80–86`, `Entrance.swift:6 · staggerWindow` | Preserve scope lifetime: returning to an existing screen must not invent a new entrance |
| Caption / backdrop / breathing | `ui/Motion.kt:96–106 · CAPTION 420, GRADIENT 460, SCRIM 420, BREATHE 2600, PILL_POP 460` | `Motion.swift:48,85 · scrim/pillPop`, `PortalOverlay.swift:7 · ripplePeriod` | Ripple period is not a replacement for BREATHE; caption, gradient and breathing lack centralized matching Apple tokens |
| Choice / slider / screen | `ui/Motion.kt:109–116 · CHOICE_BUMP 320, CHOICE_SLIDE 300, SLIDER_FILL 160, SCREEN_IN 560` | `Motion.swift:59–60 · valueSlide/chevronBump`, `SettingsMotion.swift`, `ShellRouter.swift` | Slider and screen timings are not all named in Apple `Motion` |
| Geometry | `ui/Motion.kt:120–140 · RISE 18, VALUE_SLIDE 22, CHEVRON_BUMP 7, POP_FROM_SCALE .86, POP_FROM_PILL .6, DIALOG_FROM_SCALE .96, SCREEN_FROM_SCALE 1.035, KNOB_FOCUS_SCALE 1.18` | `Motion.swift:61–62,89–93 · valueSlideDistance/chevronBumpDistance/rise/popFromScale/popFromPill/dialogFromScale` | No centralized Apple screen-from or knob-focus token here |
| Physical geometry spring | `ui/Motion.kt:149–150 · GEO_STIFFNESS 190, GEO_DAMPING .8` | `GlideRing.swift`, `SettingsMotion.swift` | Apple runtime spring equivalence not verified; CSS spring curve is not an exact substitute |
| Roll-up / unroll, overlay show / hide | `ui/Motion.kt:152–163 · ROLL_STEP 260, ROLL_BOUNCE 8, SPRING_PEAK` (Full's box on `POP_IN` + `EaseSpring`, readings `ROW_IN` `STAGGER_ROW` apart; `StreamStats.kt · StatsRoll`). The statistics overlay appearing and going (`StreamStats.kt · StatsPresence`): the Compact notch slides down out of the top edge on `POP_IN` + `EaseSpring` (held at its place), its readings slide in `RISE` and fade `ROLL_STEP` later; going, the readings first, the notch `ROLL_STEP` later; Full fades on the same clock; its blurred window slides with the notch | `Motion.swift:99–104 · rollStep 260, rollBounce 8, springPeak`; `StatsMotion.swift:58 · StatsMotion` (`roll` :86 is `StatsRoll`, `present` :101 is `StatsPresence`, one clock) | Stream statistics only. Apple draws the overlay over the menu in the same view tree, so there is no window hand-over and no separate blurred window to fade; on-device motion parity not verified |
| Focus scrolling | `ui/Motion.kt:256–304 · ListScrollMotion` (near 600, far 950), `:310 · ListScrollDriver` | `ScrollGlide.swift`, `SettingsList.swift:44 · SettingsListScroll` | Retarget velocity and long-list behavior need runtime checks, not matching endpoints alone |

## Component catalog

Use the existing component for the listed job. An unavailable state is not permission to invent a different visual language. Disabled is a real state only where the component's API supports it; static informational surfaces do not gain press or focus states merely for this catalog.

| Component / when to use | Variants and states to preserve | Android source | Apple counterpart | Gaps |
|---|---|---|---|---|
| PillButton — explicit labeled action | Primary solid / secondary glass; normal / compact; rest, focus, press; conditional input glyph | `ui/Controls.kt:201 · PillButton`, `ui/MotionKit.kt:158 · PressPulse` | `Controls.swift:7 · PillButton`, `Interaction.swift:96 · PressButtonStyle` | Apple lacks compact parameter; glyph before icon on Apple (`Controls.swift:20`) vs after label on Android (`Controls.kt:227`). No generic disabled parameter on either pill API |
| SteamGridDB phone entry | Read-only QR card with a quiet zone and numbered instructions; shared heading, spinner, status colors and focused pill. The phone form reuses the animated Contour, frosted card and Play sweep; respects reduced motion. | `screens/PhoneKeyScreen.kt`, `data/PhoneKeyPage.kt`, `data/PhoneKeyScript.kt` | — | Device layout check pending |
| CircleItem — device or profile selection | Normal / big / custom diameter, selected check, online pulse, avatar; focus / press | `ui/Controls.kt:283 · CircleItem`, `ui/CircleRowFit.kt` | `Components.swift:95 · CircleItem` | Default size differs; metadata / ring placement parity not verified |
| GameTile — library game cover | Rest art filter, focused lift/ring/sweep, pressed; loading and context menu | `screens/HomeScreen.kt:1217 · GameTile`, `ui/Focus.kt:120 · focusEffects` | `HomeScreen.swift`, `GameArt.swift`, `Controls.swift:178 · focusLook` | No general exported Apple `GameTile` API established; reusable focus behavior exists, image parity not verified |
| Artwork tile — selecting cover/background/logo | Choice / none, in use, loading / progress, focus / press | `screens/ArtworkScreen.kt:1160,1177,1238 · NoneTile/ChoiceTile/Tile` | `ArtworkScreen.swift:898 · ArtworkTileView`, `:1075 · TileDownloadBar` | Screen-owned, not interchangeable with a library tile |
| Focus ring and glow — every focusable family | Own ring vs one gliding ring; outline follows actual shape; press glow. The gliding ring glides on every move while visible and aims at the element's bounds in each frame (also while it rises or the screen moves) | `ui/Focus.kt:100–120 · FocusRing/FocusGlow/focusEffects`, `ui/MotionKit.kt:487 · GlideRingHost`, `ui/RowGlide.kt` | `Controls.swift:178 · focusLook`, `GlideRing.swift:11 · GlideRing`, `SettingsMotion.swift` | Shared-ring ownership differs; avoid nested rings and clipped glow. Apple glide toward live bounds not ported |
| Selection pill — current tab, not keyboard focus | Persistent selected vs transient focus plate | `ui/SelectionPill.kt:96,305 · SelectionPillHost/TransientPillHost` | `TopNav.swift:182 · NavPill`, `SettingsTabRow.swift:16 · TabRow` | No one-to-one standalone Apple `SelectionPillHost` API; behavior is consumer-owned |
| SettingRow — setting label and value | Toggle, choice, slider, action, info (with an optional progress bar for work still running), attached (a second way to do the row above, indented with a rounded connector: `SettingsItem.attached`, `screens/SettingsScreen.kt · AttachedRow`); enabled / disabled, focused, pressed, override/reset | `ui/Rows.kt:162 · SettingRow`, `:603 · Switch`, `ui/RowPicker.kt:151 · RowPickerLayer`, `RowValue.Info.progress` + `ui/ArtworkProgressBar.kt · ProgressTrack` | `SettingsScreen.swift:712 · SettingRowView`, `RowPopover.swift:115 · RowPopover` | Layout and touch routes are platform implementations; disabled state must remain non-actionable; info-row progress bar and attached row not ported yet |
| Slider / choice picker — change a bounded value | Inline controller steps; touch popover; zones, value motion, reset where offered | `ui/Rows.kt:106 · SliderZone`, `ui/MotionKit.kt:279 · ChoiceMotion`, `ui/RowPicker.kt:587 · KNOB` | `Components.swift:232 · ChoiceValue`, `RowPopover.swift:69 · SliderPopupModel` | Native browser range styling is not an app component; acceleration parity not verified |
| TextFieldPill — editable text | Empty / filled, focused / editing, placeholder, keyboard avoidance | `ui/Controls.kt:588 · TextFieldPill`, `ui/ImeAvoidance.kt` | `Controls.swift:89 · TextPill`, `FullKeyboardInput.swift` | Native keyboard and editing behavior differ; do not add confirmation just to finish editing |
| Help panel / help dock — explain the focused setting | Wide panel, compact dock; scrolling long text, source/impact extras | `screens/SettingsScreen.kt:505,607 · DescriptionPanel/HelpDock`, `ui/AutoScrollingHelp.kt:36` | `SettingsScreen.swift:1138 · CompactHelpDock`, `:1274 · HelpExtras`, `SettingsReading.swift:137 · AutoScrollingHelp` | Panel is read-only, not a button; marquee / scroll timing parity not verified |
| Tabs — change sections while preserving focus | Current tab, focused tab, overflow and compact behavior | `screens/SettingsScreen.kt:409,444 · TabRow/TabPill`, `ui/Bars.kt:499 · TopNav` | `SettingsTabRow.swift:16 · TabRow`, `TopNav.swift:18 · TopNav` | Selection is not focus; shoulder hints depend on input kind |
| Settings section grouping — related preferences in one ordered list | Eight unchanged tabs; localized, non-focusable headings; native/XML rows share section order; hidden and disabled rules unchanged | `settings/SettingsLayout.kt · sections`, `ps/PsSettingsLayout.kt · sections`, `screens/SettingsScreen.kt · SectionHeading`; exact order in [Settings](SETTINGS.md#tabs) | Subsequent Apple port must copy Android tab/section/row order 1:1 | Grouping only, no new component or value migration; Apple regrouping not implemented or verified here |
| Context menu / caret card — meaningful contextual actions | Header, rows, destructive action, anchor and caret, light scrim; Back/outside dismissal | `ui/ContextMenuLayer.kt:208 · ContextMenuLayer`, `ui/ContextMenuPlacement.kt`, `ui/CardCaret.kt` | `ContextMenuLayer.swift:16 · ContextMenuLayer`, `ContextMenuPlacement.swift`, `CardCaret.swift` | Apple caret glass intentionally split; no empty context menus |
| Side menu / input dialog — navigation or data entry | Anchored menu; dialog fields and submit, optional alternative way under the buttons (`DialogSpec.alternative`, a compact pill); focus trap and return | `ui/Layers.kt:196 · SideMenuLayer`, `ui/DialogLayer.kt` | `TopNav.swift:251 · SideMenu`, `DialogLayer.swift` | Input dialogs are allowed; confirmation dialogs are not. Focus restoration needs runtime verification |
| Choice card — pick one of a few big options before a screen | The input dialog's card, motion and focus trap (grows out of the middle over the scrim; B / outside closes it) with a row of glass tiles (glyph, name, one line of what it means); choosing one closes the card first, then the next screen opens with the usual transition. Today: "Which console?" before the PlayStation settings, PS4 left, PS5 right, focus on the left one (#180) | `ps/PsModelCard.kt · PsModelLayer` | Not ported yet | Owner's prototype B, 2026-12-06 |
| Toast — nonblocking result / undo | Information, warning, success, progress, action/undo; queue, timer and dismissal | `ui/ToastHost.kt:125 · ToastHost`, `ui/ToastLogic.kt` | `ToastHost.swift:193 · ToastCard`, `ToastLogic.swift` | Reuse lifecycle logic; browser demo is not proof of queue or undo behavior |
| Volume dial — level of the hardware volume keys | Display only (no focus, touch or controller target); speaker, headphones, headphones with a Bluetooth badge, muted; default or PlayStation palette (600 ms cross-fade); 280 ms fade and 620 ms 16 px rise in, 240 ms fade and 16 px sink out, ease-in, from the drawn frame; at once with reduced motion; ring fills from the previous level with the focus spring | `ui/VolumeDial.kt · VolumeDial`, `VolumeHud.android.kt · show/hide`; [Stream menu](gui/STREAM_MENU.md#17-volume-dial) | `VolumeDial.swift · VolumeDial`, `VolumeDialHost`, `VolumeDialMotion` | Apple body is one Liquid Glass circle (`ChromeGlass`: the top navigation's chrome role and 1 px line rim, tinted with the gradient's darker end) instead of the 8 px compositor blur, 72 % gradient and outline. iOS reports the volume, not the key: nothing at either end of the range or within 0.5 s of an audio session change. iPhone and iPad only |
| Stream statistics — Full / Compact | Display only. Full uses a translucent, unblurred panel and a frame trace; Compact keeps four readings pinned (drawn FPS, RTT, Complete → present, frame loss) in a notch hanging from the top edge and cross-fades the remaining pages. Both use fixed JetBrains Mono reading slots and standard status colors. | `StatsOverlay.kt · StatsOverlay`; [Stream menu](gui/STREAM_MENU.md) | `StreamStatsOverlay.swift:15 · StreamStatsOverlay` (Full `:150`, Compact `:317`), `StatsMetric.swift · StatsMetric/statsPages/statsValues`, `StatsLayout.swift · statsMenuBox/compactStatsClearOfMenu`, `Typography.swift · DelosFonts.mono` | Full is panel Liquid Glass tinted with the 62 % plate instead of Android's unblurred plate; the Compact notch is frosted glass (`ultraThinMaterial` under the 72 % plate) instead of Android's 10 px window blur; DELOS for Apple has no PyroWave reading (always "—"); render parity not verified. DELOS for Linux draws the video in its own window, so the Compact blur is a backdrop filter over the notch that scales and fades with it (`shell-desktop` `StatsCompactWindow.kt`) instead of a blurred window, and the overlay stays over the menu without a second copy; in the HDR stream window the capsule is not blurred and the frame-time trace is not measured yet. |
| Problem / update offer card — recoverable action | Problem details / send / dismiss; update progress and actions | `ui/ProblemOfferCard.kt`, `ui/UpdateOfferCard.kt` | `ProblemOfferCard.swift:13 · ProblemOfferCard` | No dedicated `UpdateOfferCard.swift` in DelosUI inventory; full update-card counterpart not verified |
| Stream dock / tile — in-stream commands | Rest / focused / pressed / on; caption, overflow, anchored popover | `StreamMenuBar.kt:174,479 · StreamMenuDock/TileCell`, `StreamMenuLayout.kt:327 · DockGeometry` | `StreamDock.swift:80,535 · StreamMenu/DockTile`, `StreamPopover.swift` | Keep platform action availability explicit; do not substitute Android-only commands |
| Stream More category — screen-private navigation row | Existing `MenuRow` action with chevron, focus and press; opens the category's popover page; empty categories hidden; Back restores the category row | `StreamMenuRoot.kt · PageRows`, `StreamMenuLayout.kt · MoreSection` | `StreamPopover.swift · moreList` | Same PC/PlayStation category order and page hierarchy; native parity not verified; full contract in [Stream menu](gui/STREAM_MENU.md#27-popover) |
| Ambient preview — the help of the Ambient mode rows | The game art (or its placeholder) as a 16:9 picture on this screen's shape; off, Blur or Glow at the current opacity and blur; label "Ambient mode · style"; with reduced motion the Glow holds its settled state | `screens/AmbientPreview.kt · AmbientPreview`, used by `SettingsScreen.kt · DescriptionPanel` and `ps/PsSettingsScreen.kt · PsSettingsPanel` | `AmbientPreview.swift · AmbientPreview` | Not shown on the companion screen; Blur and Glow need Android 12 for `Modifier.blur` |
| Viewer dock — overview media controls | Video / still image, seek, pause, volume, fullscreen, seek flash | `screens/OverviewDock.kt:201 · ViewerDock`, `:772 · SeekFlash` | `GameOverviewDock.swift:552 · SeekFlashView` | Different dock from the stream menu; do not merge their action sets |
| Hint / glyph — explain an available input action | Controller family / keyboard / TV remote (white disc: OK = ring with arrow tips, Back = left arrow, colour key = smaller colour disc, Channel = "CH" with its up / down arrow, Menu / Play-Pause symbols; hints for keys the remote lacks are dropped); touch omits irrelevant keycaps | `ui/Bars.kt:671,682,824 · Hint/HintBar/GlyphButton`, `ui/ControllerGlyphs.kt`, `ui/RemoteGlyphs.kt · RemoteKeys/RemoteCap` | `HintBar.swift:8 · HintBar`, `Glyph.swift`, `ShellHints.swift`, `RemoteCap.swift`, `DelosInput/RemoteGlyphs.swift · RemoteKeys/TvGlyphChoice` | Glyph identity and placement differ by device; never show an inert hint. The Siri Remote has only OK, Back and Play/Pause: X, Y, the left menu button and L1 / R1 hints are dropped on Apple TV; real Apple TV not verified |
| Status / profile chrome — persistent shell information | Connection, battery, clock, profile, current world | `ui/Bars.kt:118,342 · StatusBar/SignalPill`, `screens/DeviceScreens.kt` | `StatusBar.swift`, `Components.swift:16 · LogoMark`, `ProfileChipPosition.swift` | Runtime platform capabilities differ; no fake battery/network state in app code |
| Metadata chips / progress / spinner — compact information | Noninteractive tags and impact; determinate download / indeterminate busy | `ui/GameTags.kt`, `ui/ImpactChips.kt`, `ui/ArtworkProgressBar.kt · ArtworkProgressBar/ProgressTrack`, `ui/Controls.kt:181 · Spinner` | `MetadataChips.swift`, `SettingsImpact.swift`, `ArtworkScreen.swift:1075 · TileDownloadBar`, `Controls.swift:304 · RingSpinner` | Do not add focus/press to informational chips; token and rendering parity not verified |
| Success check — a finished task (tutorial end, saved SteamGridDB key) | Green ring drawing itself, tick, dot burst; reduced motion shows it at once | `screens/TutorialParts.kt · SuccessCheck`, used by `TutorialScreen.kt · EndPage` and `PhoneKeyScreen.kt` | Not ported | The phone key screen returns to Settings 2.6 s after it |

## Behavior

These are the catalog acceptance rules. Detailed interaction contracts remain in [Controls and text](gui/CONTROLS_AND_TEXT.md) and [Shell architecture](gui/SHELL_ARCHITECTURE.md).

| Contract | Android source | Apple counterpart | Gaps / review requirement |
|---|---|---|---|
| Controller first, touch and pointer remain usable; one activation, one action | `ui/Focus.kt:120 · focusEffects`, `ui/MotionKit.kt:158 · PressPulse`, `ui/Rows.kt:145 · rowTouch` | `FocusEngine.swift`, `Interaction.swift:96 · PressButtonStyle`, `TouchPress.swift`, `ItemTouch.swift` | Input handoff and repeat parity not verified |
| Focus belongs to the active layer and returns to the originating control | `ui/Layers.kt:173 · focusTrap`, `ui/InitialFocus.kt`, `ui/FocusTransfer.kt` | `FocusEngine.swift`, `Layers.swift:80 · Layers`, `Navigation.swift` | Return from Settings / modal / stream requires runtime verification; no claim of correct hero behavior |
| Input kind controls hints; show only actions that work | `ui/InputKind.kt`, `ui/InputKindVisibility.kt`, `ui/HintKinds.kt` | `InputKindProbe.swift`, `InputKindVisibility.swift`, `ShellHints.swift` | Controller, touch, pointer and remote transitions not verified |
| Sounds / haptics use semantic cues and respect preferences | `ui/Feedback.kt:28 · Cue`, `:38 · Feedback`, `settings/AppearanceStore.kt:85–86 · sounds/haptics` | `Feedback.swift:9 · Cue`, `:26 · CueHaptic` | Use MOVE, SELECT, BACK, OPEN, ERROR, TOGGLE, STEP, TAB, COMPLETE, UNDO, SCREENSHOT and the existing toast/pad/stream/menu cues; audio/haptic output and hardware availability not verified |
| No confirmation dialogs; use existing action / undo / recovery routes | `ui/ToastLogic.kt`, `ui/DialogLayer.kt`; [Actions without confirmation](gui/SHELL_ARCHITECTURE.md) | `ToastLogic.swift`, `DialogLayer.swift`, `ShellActions.swift` | This is a product rule, not evidence that every existing action conforms. Data-entry dialogs are distinct |
| Reduced motion changes spatial movement, not task availability | `ui/Motion.kt:187–197 · rise/scaleIn/slide/chevronBump`, `ui/MotionKit.kt` | `Glass.swift:23 · reducedMotion`, `Entrance.swift`, `Interaction.swift` | Audit each specialized shader and background separately; runtime coverage not verified |

## Effects

| Effect / allowed reuse | Android source | Apple counterpart | Gaps |
|---|---|---|---|
| Intro shockwave — logo closure bends backdrop; not generic navigation | `ui/Shockwave.kt:22 · Shockwave`, `:23 · DURATION_MS 3600`, `:40 · front`, `screens/WelcomeIntro.kt:95–102` | `WelcomeIntro.swift:27–38`, `WelcomeIntro.metal:32 · introFront` | Android RuntimeShader requires Android 13+ (`Shockwave.kt:43`); Apple uses Metal. Lens / dust parity not verified |
| Screenshot flash / lens — screenshot acknowledgement only | `ScreenshotEffect.kt:85,138 · front/f`, shader `:177` | `ScreenshotEffect.swift:62–67`, `Screenshot.metal` | White flash is intentional here, not acceptable as an artwork-loading flash; reduced-motion and visual parity not verified |
| Portal and burst flash — connection / pairing state | `ui/PortalOverlay.kt:55–66 · RIPPLE_PERIOD 2.2/RIPPLE_GAP .35/PortalOverlay` | `PortalOverlay.swift:5 · PortalLook`, `:25–28 · flashRadius/flashFrom/flashGrowth/flashDuration` | Apple burst flash 0.9 seconds; do not create a second connection overlay |
| Cover / hero cross-fades — artwork replacement without empty flash | `screens/HomeScreen.kt:1333 · cover Crossfade`, `ui/Backdrop.kt:170 · HeroCrossfade`, `ui/Colors.kt:150 · animateDelosColors` | `Backdrop.swift:263 · HeroLayer`, `GameArt.swift`, `Colors.swift:90 · DelosColors` | Android cover 400, hero comment 900, theme 600 (`Colors.kt:152`); exact Apple timings and interruption parity not verified. Not interchangeable with screen transitions |
| Anchored pop / screen fade / stagger — ordinary UI movement | `ui/MotionKit.kt:583–618 · popEnter/popExit/dialogEnter/dialogExit/sideEnter/sideExit/screenTransition`, `:91 · EntranceScope` | `Entrance.swift:123,132 · entranceScope/staggerEntrance`, `Layers.swift:330 · SlideByHeight`, `ShellRouter.swift` | Use the existing family, not a new per-screen animation; retained-screen lifecycle needs verification |
| Sweep light — focused primary action / cover | `ui/Focus.kt:120 · focusEffects(sweep)`, `ui/Controls.kt:201 · PillButton` | `Controls.swift:44 · SweepLight` | Apple shared sweep is documented at `Controls.swift:41–43`; shader/compositor parity not verified |
| Seek arc flash — media skip acknowledgement | `screens/OverviewDock.kt:772 · SeekFlash` | `GameOverviewDock.swift:552 · SeekFlashView` | Not a full-screen flash; preserve cumulative seek semantics rather than reusing screenshot feedback |
| Ambient fill — the bars around a fitted stream picture only | `binding/video/AmbientRenderer.kt` (GLES 3 Blur and Glow), `ui/AmbientLayer.kt`, `binding/video/AmbientGlow.kt` | `MetalAmbient.swift`, `AmbientShaders.metal`, `AmbientGlow.swift` | Android copies the picture with `PixelCopy` about 30 times a second (Apple: every frame in its renderer); never drawn over the picture; spec in [Stream quality](STREAM_QUALITY.md#ambient-mode-174) |

## Rules for changes

These rules govern catalog changes alongside [Engineering rules](ENGINEERING_RULES.md).

1. Build a new UI element only from this catalog's tokens, components and behavior. Reuse a related component before adding another implementation.
2. A genuinely new element, variant, state, token or effect enters the reusable code catalog and this document in the same commit. Record its purpose, owner file/symbol, Android implementation, Apple counterpart, states, input behavior and gaps. A screen-private implementation must be identified as such; the document does not make it reusable by itself.
3. Match Android on Apple unless a concrete technical limit prevents it. Record the limit and chosen platform substitution in Gaps. Liquid Glass is the existing glass substitution, not permission to change geometry, labels or interaction.
4. New spacing satisfies `FocusLook.minGap` / `FocusSpacing.gap`; new motion uses `Motion` and the existing helper family. New glass uses the existing role and backdrop source. New icons use the bundled Phosphor catalog.
5. New controls cover rest, focus, press and supported disabled/selected/on/loading states. Distinguish selection from focus. State which are not applicable; do not invent focus for read-only content or a disabled style without disabled behavior.
6. Define controller, keyboard, pointer and touch behavior together. Hide unavailable hints; route feedback through `Cue`; preserve focus and reduced motion. Do not add confirmation dialogs.
7. A visual proposal reuses the shared prototype base and bundled fonts. The browser catalog is presentation evidence, not a replacement for native validation. Add no private machine paths or prototype build-output links to tracked specifications.
8. Review updates the affected linked specification instead of duplicating its behavioral contract here. A visible app change also follows documentation rule D1. No app behavior changes are part of this catalog.

## Code map

| Area | Android entry point | Apple entry point |
|---|---|---|
| Tokens | [Colors.kt](../app/src/main/java/com/limelight/shell/ui/Colors.kt), [Type.kt](../app/src/main/java/com/limelight/shell/ui/Type.kt), [Motion.kt](../app/src/main/java/com/limelight/shell/ui/Motion.kt), [FocusSpacing.kt](../app/src/main/java/com/limelight/shell/ui/FocusSpacing.kt) | `Colors.swift`, `Typography.swift`, `Motion.swift`, `FocusSpacing.swift` |
| Primitives | [Controls.kt](../app/src/main/java/com/limelight/shell/ui/Controls.kt), [Rows.kt](../app/src/main/java/com/limelight/shell/ui/Rows.kt), [Layers.kt](../app/src/main/java/com/limelight/shell/ui/Layers.kt) | `Controls.swift`, `Components.swift`, `Glass.swift`, `Layers.swift`, `SettingsScreen.swift` |
| Hosts | [MotionKit.kt](../app/src/main/java/com/limelight/shell/ui/MotionKit.kt), [ToastHost.kt](../app/src/main/java/com/limelight/shell/ui/ToastHost.kt), [ContextMenuLayer.kt](../app/src/main/java/com/limelight/shell/ui/ContextMenuLayer.kt) | `Entrance.swift`, `GlideRing.swift`, `ToastHost.swift`, `ContextMenuLayer.swift` |

## Verification

The source inventory records declarations and selected call sites, not rendered equivalence. Catalog review checks palette formulas, component ownership, declared states and explicit platform gaps against the cited symbols. Documentation links are checked with `python3 tools/docs/check_links.py`.

Native follow-up checks compare the same palette, input kind, screen shape and state: focus between neighbors, press before navigation, disabled action suppression, tab selection vs focus, context dismissal/restoration, long text, reduced motion, feedback preference toggles, and return from Settings without an unintended hero entrance. Relevant existing Android checks are named by their owning sources: `FocusSpacingTest` (`ui/FocusSpacing.kt:15`), `MotionTest` (`ui/Motion.kt:21`) and `FontCoverageTest` (`ui/Fonts.android.kt:13`). This catalog does not report them as run.

### Not verified

Native builds, devices, simulators, screen captures, pixel parity, controller traversal, sounds, haptics, shader output, accessibility, native disabled-state coverage and interrupted/return navigation are not verified. Browser samples outside shared-base primitives are labeled approximations; CSS backdrop blur is not Liquid Glass or Haze. A shared text-style API, complete Apple status-token consolidation, matching compact pill API and full update-card mapping are proposals or gaps, not implemented changes.

## Related

- [GUI.md](GUI.md): normative shell specification entry point.
- [Engineering rules](ENGINEERING_RULES.md): documentation style, code ownership and focus-spacing rule.
- [Icons](ICONS.md): icon vocabulary and mappings.
