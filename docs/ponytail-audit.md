What this repo does: Goldberry is a Java 25 desktop toolkit for Linux, macOS and Windows. It turns Java widgets or KDL markup and CSS into windows, handles input and draws the result. I assumed one user with several windows, a second launch opening files, background work, long media sessions and a busy editor or chart updating at 60 frames per second.

# Goldberry repository audit

**12 December 2026** · [Revision `5c129ab6`](https://github.com/DigitalSmile/goldberry/tree/5c129ab6b7beb502c31a73022e58cba84d57a48f)

## Progress

**128 of 128 done · 0 open.**
The descriptions, source locations and original checks below refer to the audited revision.
Each completed finding carries a **Done** marker. The table links to the regression checks for each batch.

| Done | Verification |
|---|---|
| 1–4, 58 | [Markdown, chart ticks and capture](verification.md#december-12-audit) |
| 5–9 | [Field menus, spelling and analytics consent](verification.md#field-menus-spelling-and-analytics-consent) |
| 10–13, 43–45 | [Single-instance handoff](verification.md#single-instance-handoff) |
| 14–17, 71 | [Large inputs and desktop shortcuts](verification.md#large-inputs-and-desktop-shortcuts) |
| 18–22, 28 | [Text input, focus and field validation](verification.md#text-input-focus-and-field-validation) |
| 23–27 | [Dates, times and option selection](verification.md#dates-times-and-option-selection) |
| 29–31 | [Unicode editing and text area scrolling](verification.md#unicode-editing-and-text-area-scrolling) |
| 32–38 | [Form values and controls](verification.md#form-values-and-controls) |
| 39–42 | [Hosted archives and bytecode weaving](verification.md#hosted-archives-and-bytecode-weaving) |
| 46–49 | [Notifications, subscriptions and dictionary imports](verification.md#notifications-subscriptions-and-dictionary-imports) |
| 50–54, 119 | [Hot reload and drag offers](verification.md#hot-reload-and-drag-offers) |
| 55–57 | [HTTP ranges and forward-only WAV](verification.md#http-ranges-and-forward-only-wav) |
| 59–64 | [Captions, capture notifications and decoder seeking](verification.md#captions-capture-notifications-and-decoder-seeking) |
| 65–69 | [Synthetic capture and time conversion](verification.md#synthetic-capture-and-time-conversion) |
| 70, 72–76 | [GPU transfers and native desktop services](verification.md#gpu-transfers-and-native-desktop-services) |
| 77–82 | [Window ownership, resizes, clipboard and directions](verification.md#window-ownership-resizes-clipboard-and-directions) |
| 83–118, 120–128 | [Remaining December 12 audit findings](verification.md#remaining-december-12-audit-findings) |

## Original findings

**128 findings** across 129 source, test, guide and configuration files. [Must fix](#must-fix) covers 102 defects, including uncommon boundary cases. [Should fix](#should-fix) covers 22 performance, failure-handling and documentation issues. [Nice to have](#nice-to-have) covers four ways to remove work. The highest-impact cases lead each group. Related fixes follow together.

**Reproduced** means a focused local check showed the reported behavior in at least one cited path. Some checks use simulated devices, browser pages or clocks. **Source trace** means the case follows from the linked branches. **API contract** compares a call with the library’s documented rules. I found 34 cases by tracing code and three by checking API contracts. The 91 reproductions are separate from the [test results](#checks-and-scope).

| Findings | Area | Reproduced | Source or contract |
|---:|---|---:|---:|
| 1–17 | [Data loss, freezes and privacy](#data-loss-freezes-and-privacy) | 12 | 5 |
| 18–38 | [Input and form values](#input-and-form-values) | 20 | 1 |
| 39–54 | [Files, packaging and model updates](#files-packaging-and-model-updates) | 15 | 1 |
| 55–69 | [Media, captions and capture](#media-captions-and-capture) | 12 | 3 |
| 70–82 | [Desktop windows and graphics](#desktop-windows-and-graphics) | 8 | 5 |
| 83–90 | [Charts and scrolling](#charts-and-scrolling) | 6 | 2 |
| 91–102 | [Markup, translations and images](#markup-translations-and-images) | 12 | 0 |
| 103–111 | [Memory and response times](#memory-and-response-times) | 2 | 7 |
| 112–121 | [Cleanup and error handling](#cleanup-and-error-handling) | 2 | 8 |
| 122–124 | [Guide and API examples](#guide-and-api-examples) | 2 | 1 |
| 125–128 | [Repeated work and code](#repeated-work-and-code) | 0 | 4 |

## Must fix

### Data loss, freezes and privacy

#### 1. A Markdown checkbox can erase part of the note

**Done** · *Reproduced* · [`Tasks.java:L74–114`](../optional/html/src/main/java/dev/goldberry/markdown/Tasks.java#L74-L114)

- **What this is:** The Markdown parser locates a checkbox by byte offset. Java needs a character index to change it.
- **Problem:** Start with Unicode character `U+1D800`, a blank line and `- [ ] keep`. Toggling task zero produced `- [ ]  eep` because narrowing the character to 16 bits counted one byte instead of four.
- **Fix:** Count characters above `U+FFFF` as four bytes before checking for an unpaired surrogate, a lone half of a UTF-16 pair. Test that toggling the box twice restores the exact text.
- **If we skip it:** Saving after a click can permanently overwrite the user's text.

#### 2. A line chart can freeze on two nearby readings

**Done** · *Reproduced* · [`Ticks.java:L138–168`](../widgets/src/main/java/dev/goldberry/widgets/data/plot/Ticks.java#L138-L168) · [`ChartSurface.java:L323–337`](../widgets/src/main/java/dev/goldberry/widgets/data/linechart/ChartSurface.java#L323-L337)

- **What this is:** The chart searches for evenly spaced numbers to put on its vertical axis.
- **Problem:** `Ticks.extended(3e9, 3e9 + 1, 5)` hits the largest Java `int` for both loop bounds. Incrementing it wraps to the smallest integer, so the loop condition stays true.
- **Fix:** Keep the starting position as a double and loop over a bounded count of offsets. Test this range with a hang guard and check that the labels cover the data.
- **If we skip it:** A counter near three billion that increases by one can stop the window from drawing.

#### 3. The capture device can close during a read

**Done** · *Reproduced* · [`DeviceCamera.java:L128–143`](../optional/camera/src/main/java/dev/goldberry/camera/DeviceCamera.java#L128-L143) · [`Recording.java:L165–182`](../optional/mic/src/main/java/dev/goldberry/mic/Recording.java#L165-L182) · [`SdlCamera.java:L90–147`](../native/libgoldberry/src/main/java/dev/goldberry/natives/sdl/camera/SdlCamera.java#L90-L147)

- **What this is:** Closing a microphone or camera asks its capture thread to stop, then waits for it.
- **Problem:** Interrupting the thread closing a fake camera released the stream while a read was in progress. Both close paths release the device after a timeout or interruption, and the native camera can reclaim frames still on loan.
- **Fix:** Let the capture thread release its device on exit and defer native camera closure until all borrowed frames return. Hold a fake read open and interrupt the closer in a regression test.
- **If we skip it:** A worker can read memory the device has already reclaimed. The test verified the order of calls with a fake device.

#### 4. A listener can silently stop a recording

**Done** · *Reproduced* · [`SampleBlock.java:L21–33`](../optional/mic/src/main/java/dev/goldberry/mic/source/SampleBlock.java#L21-L33) · [`Recording.java:L221–237`](../optional/mic/src/main/java/dev/goldberry/mic/Recording.java#L221-L237)

- **What this is:** Each microphone listener gets a read-only view of an audio block.
- **Problem:** The buffer's cursor and limit are still shared. A first listener calling `samples().limit(1)` killed the recording thread in `SampleRing.write` on the next block, with the status still active and only 481 of 960 frames available.
- **Fix:** Return a fresh read-only view over the exact frame range from `samples()`. Test a listener that changes its view followed by another listener and a second block.
- **If we skip it:** One consumer can interrupt every recorder and meter using that microphone. Even reading one sample left 479 of 480 for the next synthetic listener.

#### 5. An old Cut or Paste command can change a read-only field

**Done** · *Reproduced* · [`TextMenu.java:L165–181`](../widgets/src/main/java/dev/goldberry/widgets/form/edit/TextMenu.java#L165-L181) · [`TextInputState.java:L856–888`](../widgets/src/main/java/dev/goldberry/widgets/form/textinput/TextInputState.java#L856-L888) · [`TextAreaState.java:L930–957`](../widgets/src/main/java/dev/goldberry/widgets/form/textarea/TextAreaState.java#L930-L957)

- **What this is:** The context menu calculates which commands are enabled when it opens.
- **Problem:** Open the menu with text selected, then make the field read-only through a model change. In a mounted field, the saved Cut action deleted all three characters even though `canCut()` returned false.
- **Fix:** Check current permissions in the action before touching either the clipboard or the text. Test a field and an area that become read-only with the menu open.
- **If we skip it:** An edit can go through after the application has locked the field.

#### 6. A spelling suggestion can replace a different word

**Done** · *Source trace* · [`SpellingMenu.java:L78–91`](../widgets/src/main/java/dev/goldberry/widgets/form/spelling/SpellingMenu.java#L78-L91) · [`SpellingMenu.java:L111–117`](../widgets/src/main/java/dev/goldberry/widgets/form/spelling/SpellingMenu.java#L111-L117) · [`TextInputState.java:L797–802`](../widgets/src/main/java/dev/goldberry/widgets/form/textinput/TextInputState.java#L797-L802) · [`TextAreaState.java:L865–870`](../widgets/src/main/java/dev/goldberry/widgets/form/textarea/TextAreaState.java#L865-L870)

- **What this is:** The spelling menu remembers where a word was while it waits for suggestions.
- **Problem:** Open suggestions for `teh`, then let the model replace that text with `cat` while the menu stays open. The callback still replaces offsets 0 to 3 because the length still fits.
- **Fix:** Pass the original word to each replacement handler, including the rich editor. Verify that the current range still matches before changing it.
- **If we skip it:** A delayed correction can overwrite a newer edit.

#### 7. Declining analytics can load it again on reload

**Done** · *Reproduced* · [`consent.js:L29–45`](../site/assets/consent.js#L29-L45) · [`consent.js:L90–102`](../site/assets/consent.js#L90-L102) · [`consent.js:L175–177`](../site/assets/consent.js#L175-L177)

- **What this is:** The privacy page saves the visitor’s choice, clears analytics data and reloads to stop the script.
- **Problem:** I used the site’s fake browser with a prior grant and made storage reject the next write. After Decline, the saved choice was still `granted` and the simulated reload inserted the analytics tag again.
- **Fix:** If saving a denial fails, remove the old grant and verify that it is gone before reloading. If that also fails, stop tracking on the current page and tell the visitor the choice could not be saved.
- **If we skip it:** A visitor can explicitly withdraw consent and still restart analytics.

#### 8. Spell checking can copy field contents into warning logs

**Done** · *Source trace* · [`SpellCheck.java:L155–165`](../core/src/main/java/dev/goldberry/text/spell/SpellCheck.java#L155-L165) · [`SpellCheck.java:L256–275`](../core/src/main/java/dev/goldberry/text/spell/SpellCheck.java#L256-L275)

- **What this is:** The toolkit catches a dictionary failure and continues without flagging the word.
- **Problem:** If a checker throws while checking a customer's surname or suggesting a correction, the warning includes the exact word and the exception text.
- **Fix:** Log the operation, language and exception class. Test with a failing checker that repeats the input in its exception and assert neither log contains the input.
- **If we skip it:** An application sharing diagnostic logs can also share text from its users' documents.

#### 9. Other open tabs ignore a change to Decline

**Done** · *Reproduced* · [`consent.js:L90–102`](../site/assets/consent.js#L90-L102) · [`consent.js:L168–185`](../site/assets/consent.js#L168-L185) · [`privacy.html:L158–162`](../site/privacy.html#L158-L162)

- **What this is:** The book and site share the same saved consent choice.
- **Problem:** In two simulated pages sharing storage, declining in B changed A’s reported choice to `denied`. A still had its analytics tag and never reloaded because only the initiating page runs the shutdown logic.
- **Fix:** Listen for changes to the consent key in other tabs. If permission disappears, stop the loaded instance and reload without writing another choice.
- **If we skip it:** The analytics code in a long-lived guide tab can stay active after the visitor opts out.

#### 10. A second claim in one JVM can let another process take over

**Done** · *Reproduced* · [`SingleInstance.java:L154–183`](../core/src/main/java/dev/goldberry/instance/SingleInstance.java#L154-L183) · [`SingleInstance.java:L247–252`](../core/src/main/java/dev/goldberry/instance/SingleInstance.java#L247-L252)

- **What this is:** A file lock elects one running copy of the application. Other launches hand their arguments to that copy.
- **Problem:** On Linux I held a claim, handed off once in the same JVM, then started another JVM. It also became primary because closing the second channel released the process lock.
- **Fix:** Reuse the active claim for a same-process handoff before opening a second channel. Test with a child JVM while the first claim is still live.
- **If we skip it:** Both copies run, and the older one can remove the newer copy’s socket when it closes.

#### 11. A partial filename reaches the running window

**Done** · *Reproduced* · [`SingleInstance.java:L381–410`](../core/src/main/java/dev/goldberry/instance/SingleInstance.java#L381-L410)

- **What this is:** Each argument starts with the number of bytes the receiver should read.
- **Problem:** A local sender announced eight bytes, wrote `file` and disconnected. The listener received `[file]` because the last read accepted fewer bytes.
- **Fix:** Use `DataInputStream.readFully` for each declared length. Drop the whole message on premature end of input.
- **If we skip it:** A stopped launch can open a different file whose name happens to match the prefix.

#### 12. A relative file opens in the wrong directory

**Done** · *Source trace* · [`Launcher.java:L281–286`](../core/src/main/java/dev/goldberry/Launcher.java#L281-L286) · [`Launcher.java:L370–374`](../core/src/main/java/dev/goldberry/Launcher.java#L370-L374) · [`OpenTargets.java:L23–40`](../core/src/main/java/dev/goldberry/OpenTargets.java#L23-L40)

- **What this is:** The second launch passes its command line to the first process.
- **Problem:** Launch from directory A, then open `notes.txt` from directory B. The first process looks in A, even when both directories contain that name.
- **Fix:** Resolve file arguments to absolute file URIs in the launching process. Keep URLs, flags and the low-level raw argument API intact.
- **If we skip it:** The app opens A’s document or silently drops the request.

#### 13. A filename ending in a space can select its neighbour

**Done** · *Reproduced* · [`OpenTargets.java:L23–40`](../core/src/main/java/dev/goldberry/OpenTargets.java#L23-L40)

- **What this is:** The launcher separates paths from links and options.
- **Problem:** I created both `f` and `f ` on Linux. Passing the second path returned the URI for the first because `strip()` ran before the file lookup.
- **Fix:** Use the original text for the path lookup. Limit trimming to checking for blank input and parsing links.
- **If we skip it:** The window can show a different file from the one selected.

#### 14. A large paste of spaces can stall the window

**Done** · *Reproduced* · [`TextInputState.java:L875–885`](../widgets/src/main/java/dev/goldberry/widgets/form/textinput/TextInputState.java#L875-L885)

- **What this is:** The single-line field replaces line breaks and nearby spaces before clipping pasted text to its limit.
- **Problem:** With no line break, the pattern retries the remaining spaces at every position. Doubling the number of spaces roughly quadruples the work, even for a field limited to ten characters.
- **Fix:** Scan whitespace runs once and collapse only runs containing a line break. Preserve single spaces and tab handling in the other runs.
- **If we skip it:** A large indentation copied from a document can block typing and drawing.

#### 15. Subtitle downloads grow without a limit

**Done** · *Source trace* · [`Subtitles.java:L60–77`](../optional/media/src/main/java/dev/goldberry/media/subtitle/Subtitles.java#L60-L77) · [`MediaPlayer.java:L417–432`](../optional/media/src/main/java/dev/goldberry/media/MediaPlayer.java#L417-L432)

- **What this is:** The player can load a separate subtitle file over any supported connection.
- **Problem:** A live address supplied as a subtitle source never ends. Every successful read grows the byte array, and even a large finite file gets copied in full before format detection.
- **Fix:** Reject known oversize files and enforce the same byte limit inside the read loop. Use a fake source of unknown length to verify it closes on failure.
- **If we skip it:** A wrong address can exhaust memory and stop the desktop application.

#### 16. A failed shortcut worker leaves callers waiting indefinitely

**Done** · *Reproduced* · [`HotkeyWorker.java:L79–112`](../native/libgoldberry/src/main/java/dev/goldberry/natives/desktop/shortcuts/HotkeyWorker.java#L79-L112) · [`HotkeyWorker.java:L147–168`](../native/libgoldberry/src/main/java/dev/goldberry/natives/desktop/shortcuts/HotkeyWorker.java#L147-L168)

- **What this is:** A worker registers global keyboard shortcuts. Each request returns a future, an object that delivers the result later.
- **Problem:** Queue a registration while the worker waits for desktop events, then let that wait throw. A JDK 25 test worker exited with the registration future still incomplete.
- **Fix:** Stop accepting tasks and drain outstanding registrations as refused on every exit. Make the check and enqueue atomic with shutdown to cover concurrent closes too.
- **If we skip it:** A settings window can wait forever for shortcut registration, even after the backend closes.

#### 17. Deep HTML can parse successfully and then fail on the first text query

**Done** · *Source trace* · [`HtmlParser.java:L78–95`](../optional/html/src/main/java/dev/goldberry/html/HtmlParser.java#L78-L95) · [`Walk.java:L37–54`](../optional/html/src/main/java/dev/goldberry/html/model/Walk.java#L37-L54) · [`Walk.java:L103–115`](../optional/html/src/main/java/dev/goldberry/html/model/Walk.java#L103-L115)

- **What this is:** The parser stores open tags in a list. Reading text or finding elements makes nested Java calls.
- **Problem:** Thousands of nested `div` tags can be built without a depth check. Each layer then needs another call to `append` or `collect`, until the Java stack fills.
- **Fix:** Cap nesting during parsing with a documented recovery rule, or walk the tree using an explicit stack. Test text extraction and tag lookup on the same deep tree.
- **If we skip it:** A pasted document can break rendering or text extraction.

### Input and form values

#### 18. Moving from plain text to rich text can switch typing off

**Done** · *Reproduced* · [`PointerRouter.java:L1258–1278`](../core/src/main/java/dev/goldberry/input/PointerRouter.java#L1258-L1278) · [`TextInputState.java:L645–654`](../widgets/src/main/java/dev/goldberry/widgets/form/textinput/TextInputState.java#L645-L654) · [`RichInputBox.java:L171–179`](../widgets/src/main/java/dev/goldberry/widgets/form/richinput/render/RichInputBox.java#L171-L179)

- **What this is:** The input router tells the window when to deliver typed characters.
- **Problem:** The router enables input before notifying the old field. In a real element tree, moving from `TextInput` to `RichInput` left the router reporting `true` and the test host reporting `false`.
- **Fix:** Let the router own this switch. Have the text area and code field declare `wantsTextInput()` too, remove direct focus and disposal writes, and refresh the answer when editability changes.
- **If we skip it:** A rich editor can show a caret while the platform sends no text.

#### 19. Unlocking the focused field can leave text input switched off

**Done** · *Reproduced* · [`PointerRouter.java:L262–269`](../core/src/main/java/dev/goldberry/input/PointerRouter.java#L262-L269) · [`PointerRouter.java:L1314–1323`](../core/src/main/java/dev/goldberry/input/PointerRouter.java#L1314-L1323) · [`TextField.java:L250–253`](../widgets/src/main/java/dev/goldberry/widgets/form/textinput/TextField.java#L250-L253)

- **What this is:** The platform delivers typed text when the focused control is editable.
- **Problem:** Focus a read-only `TextInput`, rebuild it as editable and run `refocus()`. Both the router and test host still reported input disabled because the field stayed focusable. The reverse switch left input enabled.
- **Fix:** Recompute the focused control's text-input request when the tree refreshes even if focus stays put. Test both transitions with the same field mounted.
- **If we skip it:** Unlocking a field can leave it unable to receive typing until the user moves focus away and back.

#### 20. A removed list can still try to move focus

**Done** · *Reproduced* · [`ListState.java:L585–598`](../widgets/src/main/java/dev/goldberry/widgets/panel/list/ListState.java#L585-L598) · [`State.java:L160–164`](../core/src/main/java/dev/goldberry/widget/State.java#L160-L164)

- **What this is:** A long list schedules another focus attempt after it builds the row requested by End.
- **Problem:** Press End on a list of 10,000 rows and remove it before the callback fires. The callback asks `rowId()` for the disposed widget and throws `IllegalStateException` at line 592.
- **Fix:** Return from the callback when `!isMounted()` and ignore any request superseded by another row. Test with `TestHost.tick()` after unmounting.
- **If we skip it:** Changing screens during keyboard navigation can throw on the event loop.

#### 21. A required autocomplete checks its suggestions instead of the entered value

**Done** · *Reproduced* · [`Suggested.java:L38–53`](../widgets/src/main/java/dev/goldberry/widgets/controls/option/Suggested.java#L38-L53) · [`FieldState.java:L154–174`](../widgets/src/main/java/dev/goldberry/widgets/form/field/FieldState.java#L154-L174) · [`TextInput.java:L394–406`](../widgets/src/main/java/dev/goldberry/widgets/form/textinput/TextInput.java#L394-L406) · [`Select.java:L530–535`](../widgets/src/main/java/dev/goldberry/widgets/controls/select/Select.java#L530-L535)

- **What this is:** In markup, a wrapper watches changing suggestions or options while the control watches the value.
- **Problem:** The field takes the wrapper's list as the value to validate. A blank required input failed alone but passed inside `Suggested` because even an empty list becomes the nonblank string `[]`.
- **Fix:** Expose the control's value binding separately from the list the wrapper watches. Test both `suggestions=` and `options=` on a required field.
- **If we skip it:** A form can submit with no name or selection, and edits may leave the wrong error displayed.

#### 22. Required dates and multi-selects can pass with nothing chosen

**Done** · *Reproduced* · [`FieldState.java:L169–174`](../widgets/src/main/java/dev/goldberry/widgets/form/field/FieldState.java#L169-L174) · [`DatePicker.java:L447–458`](../widgets/src/main/java/dev/goldberry/widgets/form/datepicker/DatePicker.java#L447-L458) · [`Select.java:L405–421`](../widgets/src/main/java/dev/goldberry/widgets/controls/select/Select.java#L405-L421)

- **What this is:** A required field checks whether the bound value contains any text.
- **Problem:** With a direct binding, both `DateSelection.NONE` and an empty list of selections passed submission. Converting these empty values to strings gives a record description or `[]`.
- **Fix:** Treat empty date selections and empty collections as blank before running the field rules. Check both empty and populated models.
- **If we skip it:** A user can send a form without a required date or choice.

#### 23. Enter can commit a time the picker forbids

**Done** · *Reproduced* · [`TimeColumnsState.java:L111–120`](../widgets/src/main/java/dev/goldberry/widgets/form/timepicker/columns/TimeColumnsState.java#L111-L120) · [`TimeColumnsState.java:L158–162`](../widgets/src/main/java/dev/goldberry/widgets/form/timepicker/columns/TimeColumnsState.java#L158-L162) · [`TimePickerState.java:L138–145`](../widgets/src/main/java/dev/goldberry/widgets/form/timepicker/TimePickerState.java#L138-L145)

- **What this is:** An empty time picker shows a fallback time until the user picks one.
- **Problem:** With a 09:00 minimum and the default midnight fallback, Down refused 01:00 but Enter still reported 00:00. Space uses the same command.
- **Fix:** Apply the wheel's existing `allows` check in `commit()` and test both keys against a rejected fallback.
- **If we skip it:** A form can receive a time outside its allowed range.

#### 24. The calendar can finish a range with a rejected start date

**Done** · *Source trace* · [`DatePickerState.java:L113–136`](../widgets/src/main/java/dev/goldberry/widgets/form/datepicker/DatePickerState.java#L113-L136) · [`DatePickerState.java:L152–164`](../widgets/src/main/java/dev/goldberry/widgets/form/datepicker/DatePickerState.java#L152-L164) · [`DatePickerState.java:L260–264`](../widgets/src/main/java/dev/goldberry/widgets/form/datepicker/DatePickerState.java#L260-L264) · [`CalendarState.java:L269–278`](../widgets/src/main/java/dev/goldberry/widgets/panel/calendar/CalendarState.java#L269-L278)

- **What this is:** The calendar takes its starting selection from text in the date field.
- **Problem:** For a range starting no earlier than September 10, type September 9, then pick September 12. Typing rejects the 9th but `selection()` passes it to the calendar, which checks only the 12th and returns both dates.
- **Fix:** Treat an unreachable parsed selection as empty when opening the calendar. Run `reachable` on the full selection before committing it.
- **If we skip it:** The model can receive a disabled day through a combination of typing and clicking.

#### 25. Two-digit years can move a selected date forward a century

**Done** · *Reproduced* · [`DateFormat.java:L58–63`](../widgets/src/main/java/dev/goldberry/widgets/form/datepicker/DateFormat.java#L58-L63) · [`DatePickerState.java:L113–136`](../widgets/src/main/java/dev/goldberry/widgets/form/datepicker/DatePickerState.java#L113-L136)

- **What this is:** The picker builds its calendar selection by parsing the text it displays.
- **Problem:** The US default formatted January 1, 1999 as `1/1/99` and parsed it as January 1, 2099. Opening a calendar for a bound date can therefore show the wrong year.
- **Fix:** Use a four-digit year in the locale's date pattern or preserve the actual bound date while the displayed text is unchanged. Test dates on both sides of 2000.
- **If we skip it:** Historical dates can open in the wrong century and be saved there.

#### 26. Invalid day and time entries silently become different values

**Done** · *Reproduced* · [`DateFormat.java:L58–63`](../widgets/src/main/java/dev/goldberry/widgets/form/datepicker/DateFormat.java#L58-L63) · [`TimeFormat.java:L46–52`](../widgets/src/main/java/dev/goldberry/widgets/form/timepicker/TimeFormat.java#L46-L52)

- **What this is:** The default field formats decide whether typed dates and times can be committed.
- **Problem:** Java's default date handling turned `2/31/26` into February 28 in the US. In seconds mode `24:00:00` became midnight while the field kept the typed text.
- **Fix:** Make the built-in formats reject invalid dates and hours, preserving the locale's year and era rules. Leave application-supplied formatters alone.
- **If we skip it:** Users can see one value while the application receives another.

#### 27. Typing the full label selects a disabled option

**Done** · *Reproduced* · [`SelectState.java:L209–236`](../widgets/src/main/java/dev/goldberry/widgets/controls/select/SelectState.java#L209-L236) · [`Option.java:L348–356`](../widgets/src/main/java/dev/goldberry/widgets/controls/option/Option.java#L348-L356)

- **What this is:** An editable dropdown accepts an exact option match when focus leaves.
- **Problem:** Type `Blue` for a disabled option whose value is `b`, then leave the field. The model received `b` even though the same option cannot be clicked.
- **Fix:** Reject a matching disabled option before reporting it, including in free-text mode. Cover exact labels and exact values on blur.
- **If we skip it:** Keyboard users can commit an unavailable choice.

#### 28. Reordering fields with suggestions discards their editing state

**Done** · *Reproduced* · [`Suggested.java:L38–53`](../widgets/src/main/java/dev/goldberry/widgets/controls/option/Suggested.java#L38-L53) · [`TextInput.java:L378–400`](../widgets/src/main/java/dev/goldberry/widgets/form/textinput/TextInput.java#L378-L400) · [`Element.java:L687–735`](../core/src/main/java/dev/goldberry/widget/Element.java#L687-L735)

- **What this is:** The toolkit uses a stable key to keep a field's state when the parent moves it.
- **Problem:** The suggestions wrapper hides the field's key. Swapping two wrapped inputs with keys A and B unmounted the original A instead of moving it.
- **Fix:** Pass the child key to the wrapper at both markup creation sites and expose it through `key()`. Test that an edited field stays mounted after a swap.
- **If we skip it:** A reorder can discard focus, selection, undo history and unbound edits.

#### 29. An initial caret position can split a character in half

**Done** · *Reproduced* · [`TextEdit.java:L31–55`](../core/src/main/java/dev/goldberry/text/edit/TextEdit.java#L31-L55) · [`TextEdit.java:L271–279`](../core/src/main/java/dev/goldberry/text/edit/TextEdit.java#L271-L279)

- **What this is:** The public text edit value holds a string and the two ends of a selection.
- **Problem:** `new TextEdit("🥐", 1, 1).delete()` left a lone `U+D83E`. The constructor clamps numbers to the string length but accepts offsets inside one character.
- **Fix:** Snap external offsets to character boundaries using the rule already used by `caretTo`. Check both ends of a selection.
- **If we skip it:** Deleting or replacing text can leave broken Unicode in the model.

#### 30. Word commands can cut a flag or a joined emoji apart

**Done** · *Reproduced* · [`TextEdit.java:L225–237`](../core/src/main/java/dev/goldberry/text/edit/TextEdit.java#L225-L237) · [`TextEdit.java:L282–295`](../core/src/main/java/dev/goldberry/text/edit/TextEdit.java#L282-L295) · [`TextEdit.java:L358–386`](../core/src/main/java/dev/goldberry/text/edit/TextEdit.java#L358-L386)

- **What this is:** Word selection and word deletion use a different Java text iterator from single-character movement.
- **Problem:** On JDK 25, `TextEdit.of("🇩🇪").deleteWordBefore()` left `🇩` and `wordAt(0)` selected only `🇩`. The same split occurs inside joined emoji.
- **Fix:** Expand each word range to complete displayed characters before selecting or deleting. Cover both directions and double-click selection.
- **If we skip it:** A word edit can leave fragments even when the caret started at a legal position.

#### 31. Scrolling away from the caret snaps the text area back

**Done** · *Reproduced* · [`TextAreaState.java:L626–647`](../widgets/src/main/java/dev/goldberry/widgets/form/textarea/TextAreaState.java#L626-L647) · [`TextAreaState.java:L727–745`](../widgets/src/main/java/dev/goldberry/widgets/form/textarea/TextAreaState.java#L727-L745) · [`TextAreaState.java:L1044–1049`](../widgets/src/main/java/dev/goldberry/widgets/form/textarea/TextAreaState.java#L1044-L1049)

- **What this is:** The area scrolls its contents to keep the caret visible during editing.
- **Problem:** After focusing a long area, a three-line wheel movement changed its offset from 653.38 to 598.93 pixels. The next layout pushed it back to 653.38 because caret tracking stayed on.
- **Fix:** Stop following the caret after manual wheel or scrollbar movement. Resume on the next caret move or edit, and check the offset after rendering.
- **If we skip it:** Readers cannot scroll through a focused document without moving its caret.

#### 32. A custom range separator works only when writing

**Done** · *Reproduced* · [`DateFormat.java:L49–56`](../widgets/src/main/java/dev/goldberry/widgets/form/datepicker/DateFormat.java#L49-L56) · [`DateFormat.java:L71–77`](../widgets/src/main/java/dev/goldberry/widgets/form/datepicker/DateFormat.java#L71-L77) · [`DateFormat.java:L102–117`](../widgets/src/main/java/dev/goldberry/widgets/form/datepicker/DateFormat.java#L102-L117)

- **What this is:** Applications can choose the text between two dates.
- **Problem:** With the ISO date format and separator ` / `, the result `2025-01-01 / 2025-03-01` parsed back as `null`. The parser tries only its built-in separators.
- **Fix:** Try the configured separator before the built-in spellings and reject an empty separator. Test `parse(format(range))`.
- **If we skip it:** Reopening the calendar can lose a range the picker just displayed.

#### 33. Growing a code field can suppress its next completion event

**Done** · *Reproduced* · [`CodeInputState.java:L59–68`](../widgets/src/main/java/dev/goldberry/widgets/form/codeinput/CodeInputState.java#L59-L68) · [`CodeInputState.java:L153–172`](../widgets/src/main/java/dev/goldberry/widgets/form/codeinput/CodeInputState.java#L153-L172)

- **What this is:** The code field tells the application when its last box fills.
- **Problem:** Fill four boxes with `1234`, expand to six and type `56`. The field held `123456` but the only completion callback was `1234`, since resizing left `completed` true.
- **Fix:** Derive the prior completion state from `edit.isComplete()` before replacing the edit. Remove the separate flag and test the resize.
- **If we skip it:** A form waiting for all six digits never submits.

#### 34. A digits-only code field can complete with letters

**Done** · *Reproduced* · [`CodeInputState.java:L63–93`](../widgets/src/main/java/dev/goldberry/widgets/form/codeinput/CodeInputState.java#L63-L93) · [`CodeEdit.java:L113–130`](../widgets/src/main/java/dev/goldberry/widgets/form/codeinput/CodeEdit.java#L113-L130)

- **What this is:** The field supports both letters and digits or digits alone.
- **Problem:** Enter `ABC` in a four-box field, switch its type to digits and type `1`. The completion callback received `ABC1` because only new input was checked.
- **Fix:** When the type changes, run the held value through `withValue` using the new type. Recompute completion without emitting a user edit.
- **If we skip it:** The application can receive a code that the current field would refuse to accept.

#### 35. After a precision change the time picker edits an invisible column

**Done** · *Reproduced* · [`TimeColumnsState.java:L48–63`](../widgets/src/main/java/dev/goldberry/widgets/form/timepicker/columns/TimeColumnsState.java#L48-L63) · [`TimeColumnsState.java:L133–148`](../widgets/src/main/java/dev/goldberry/widgets/form/timepicker/columns/TimeColumnsState.java#L133-L148)

- **What this is:** Left and Right choose the part of the time that Up and Down change.
- **Problem:** Select the seconds column, change the same control to hours only and press Down. Starting from midnight, the callback reported `00:00:01` although only hours were visible.
- **Fix:** Clamp `column` to the new column count in `didUpdateWidget` and test shrinking the set of wheels.
- **If we skip it:** The keyboard can change hidden seconds instead of the visible hour.

#### 36. A custom validator can stop submission with no visible message

**Done** · *Reproduced* · [`Validator.java:L53–75`](../widgets/src/main/java/dev/goldberry/widgets/form/Validator.java#L53-L75) · [`FieldState.java:L198–207`](../widgets/src/main/java/dev/goldberry/widgets/form/field/FieldState.java#L198-L207) · [`FormState.java:L128–136`](../widgets/src/main/java/dev/goldberry/widgets/form/form/FormState.java#L128-L136)

- **What this is:** An invalid result should tell the user why a field failed.
- **Problem:** `new Validator.Result("")` bypasses the factory's blank-message check. In a mounted form, `submit()` returned false and `errors()` returned an empty list.
- **Fix:** Move the nonblank check into the record constructor for every non-null message. Keep `null` as the success value and test the public constructor.
- **If we skip it:** A form can appear valid while Save silently fails.

#### 37. An accepted custom choice disappears from the editor

**Done** · *Reproduced* · [`SelectState.java:L155–170`](../widgets/src/main/java/dev/goldberry/widgets/controls/select/SelectState.java#L155-L170) · [`Select.java:L447–458`](../widgets/src/main/java/dev/goldberry/widgets/controls/select/Select.java#L447-L458)

- **What this is:** Free-text dropdowns allow a model value outside the suggestions.
- **Problem:** With `free` on and `Purple` bound to a dropdown offering only `Blue`, the editor showed an empty string. It only looks for the label of a matching option.
- **Fix:** Fall back to the bound value in free-text mode when no option matches. Extend `freeKeepsIt` to assert the text after the model updates.
- **If we skip it:** A saved value looks empty when the form reopens.

#### 38. A knob skips the first reachable step when scrolled from its limit

**Done** · *Reproduced* · [`Knob.java:L504–520`](../widgets/src/main/java/dev/goldberry/widgets/controls/knob/Knob.java#L504-L520) · [`Knob.java:L565–578`](../widgets/src/main/java/dev/goldberry/widgets/controls/knob/Knob.java#L565-L578)

- **What this is:** A one-line wheel turn and a Down key should both move one step.
- **Problem:** For a knob ranging from 0 to 10 in steps of 3, a wheel turn from 10 returned 6 while Down returned 9. The wheel subtracts 3 before rounding to the grid.
- **Fix:** Use `stepFrom` for the first wheel step and apply any additional whole steps after that. Test a maximum between grid lines.
- **If we skip it:** A small scroll can skip a value that the keyboard can reach.

### Files, packaging and model updates

#### 39. Valid hosted Linux and macOS executables fail collection at certain sizes

**Done** · *Reproduced* · [`WorkerTar.java:L32–47`](../native/gradle-plugin/src/main/java/dev/goldberry/gradle/application/hosted/WorkerTar.java#L32-L47) · [`goldberry-native.yml:L144–146`](../native/gradle-plugin/src/test/fixtures/counter/.github/workflows/goldberry-native.yml#L144-L146)

- **What this is:** The hosted workflow uses Python’s TAR writer to package one Unix executable. The plugin checks the archive before installing it.
- **Problem:** Python pads the archive to a 10,240-byte boundary after two required end blocks. With a 1,033,216-byte file, the workflow’s writer produced 10,752 trailing bytes and the JDK 25 verifier rejected it, while 1,032,704 and 1,033,728 bytes passed.
- **Fix:** Allow the file padding plus two end blocks and up to 19 extra 512-byte blocks. Keep the zero-byte and end-of-file checks and test these sizes using the workflow’s format.
- **If we skip it:** An executable can pass the hosted smoke test yet fail download validation solely because its length changed.

#### 40. An incremental rebuild can leave calls to a removed binding setter

**Done** · *Reproduced* · [`ModelWeaver.java:L335–352`](../native/weaver/src/main/java/dev/goldberry/weaver/ModelWeaver.java#L335-L352) · [`ModelWeaver.java:L699–726`](../native/weaver/src/main/java/dev/goldberry/weaver/ModelWeaver.java#L699-L726)

- **What this is:** The build rewrites assignments to bound fields as calls to generated methods that notify listeners.
- **Problem:** A JDK 25 probe removed `@Bind` from `count`, kept another binding, recompiled only the model and ran `--models` again. The build succeeded, but the unchanged writer threw `NoSuchMethodError` calling `goldberry$set$count`.
- **Fix:** Detect calls to missing generated setters during the existing scan. Fail the build with the writer that must be recompiled and test that a fresh writer then runs.
- **If we skip it:** Removing an annotation can leave a seemingly successful build that fails on the first edit.

#### 41. A widget factory on an interface passes weaving and fails at startup

**Done** · *Reproduced* · [`CatalogWeaver.java:L96–120`](../native/weaver/src/main/java/dev/goldberry/weaver/CatalogWeaver.java#L96-L120) · [`CatalogWeaver.java:L169–178`](../native/weaver/src/main/java/dev/goldberry/weaver/CatalogWeaver.java#L169-L178)

- **What this is:** The build creates a catalogue of factories for the widget names used in markup.
- **Problem:** A public `@Markup` interface with the specified public static `inflate` method passed `--catalog`. Calling `Widgets.inflater()` on JDK 25 then threw `IncompatibleClassChangeError` because the generated call names a class method.
- **Fix:** Reject interface factories at build time with the type name, or emit an interface method reference for them. Test the generated catalogue by loading it.
- **If we skip it:** One factory can stop all markup from loading, including documents that never use it.

#### 42. An unannotated middle class hides a second model from the weaver

**Done** · *Reproduced* · [`ModelWeaver.java:L225–236`](../native/weaver/src/main/java/dev/goldberry/weaver/ModelWeaver.java#L225-L236) · [`RuntimeBinding.java:L411–420`](../core/src/main/java/dev/goldberry/bind/runtime/RuntimeBinding.java#L411-L420)

- **What this is:** Goldberry rejects a model that inherits another model because each would maintain a separate list of listeners.
- **Problem:** With a model base class, an ordinary middle class and a model subclass, JDK 25 rejected the unwoven object at binding time. The weaver checked only the direct parent and the same object bound successfully after weaving.
- **Fix:** Follow the parent chain during the class scan and apply the runtime rule to every ancestor. Test both paths with the same three classes.
- **If we skip it:** Application behavior depends on the build mode, and inherited bindings can disappear from the subclass’s registry.

#### 43. A paused launch blocks later handoffs and survives shutdown

**Done** · *Reproduced* · [`SingleInstance.java:L205–218`](../core/src/main/java/dev/goldberry/instance/SingleInstance.java#L205-L218) · [`SingleInstance.java:L353–392`](../core/src/main/java/dev/goldberry/instance/SingleInstance.java#L353-L392)

- **What this is:** The primary reads incoming launches in sequence. The two-second timeout covers connection setup.
- **Problem:** I paused a client halfway through `partly` and sent a complete second message. The reader stayed on the first client and delivered `partly` even after I closed the primary instance.
- **Fix:** Close the active client when its transfer deadline expires or the server shuts down. Suppress delivery once the claim has closed.
- **If we skip it:** Later launches can exit without reaching the window, and the old reader can outlive the claim.

#### 44. Failed socket cleanup keeps the app locked

**Done** · *Reproduced* · [`SingleInstance.java:L352–366`](../core/src/main/java/dev/goldberry/instance/SingleInstance.java#L352-L366)

- **What this is:** Closing the primary instance releases the socket, file lock and channel.
- **Problem:** I made the socket path impossible to unlink before closing. The next lock attempt threw `OverlappingFileLockException` because the catch skipped both releases and `closed` prevented retry.
- **Fix:** Use try-with-resources for the channel, lock and server so each closes even if deleting the socket fails. Keep the lock through deletion.
- **If we skip it:** A restart inside the same JVM can fail until the process exits.

#### 45. The launcher sends more arguments than it can receive

**Done** · *Reproduced* · [`SingleInstance.java:L369–409`](../core/src/main/java/dev/goldberry/instance/SingleInstance.java#L369-L409) · [`Launcher.java:L282–286`](../core/src/main/java/dev/goldberry/Launcher.java#L282-L286)

- **What this is:** The receiver accepts up to 1,024 arguments and up to 1 MiB per argument.
- **Problem:** I sent 1,025 one-letter names through the normal API. The writer got `UncheckedIOException`, and the listener received only the following launch.
- **Fix:** Validate count and encoded lengths against the existing limits before sending. Test the boundary on both sides.
- **If we skip it:** Opening a large file selection can fail after handoff has already begun, with no useful explanation of the limit.

#### 46. A nested model edit can reach widgets in reverse order

**Done** · *Reproduced* · [`FieldListeners.java:L223–231`](../core/src/main/java/dev/goldberry/bind/runtime/FieldListeners.java#L223-L231) · [`ModelWeaver.java:L890–913`](../native/weaver/src/main/java/dev/goldberry/weaver/ModelWeaver.java#L890-L913)

- **What this is:** Generated model setters call the field’s listeners immediately. A listener can change that same field again.
- **Problem:** In a `FieldListeners.fire` probe the first listener changed A to B. The second received B followed by stale A, whereas `Property.set` queues the second change.
- **Fix:** Queue nested changes in order as `Property.set` does. Pin the case with two observers on an actual woven model.
- **If we skip it:** A widget can keep displaying A while the model holds B.

#### 47. Closing a subscription twice cancels a different registration

**Done** · *Reproduced* · [`Subscription.java:L3–14`](../core/src/main/java/dev/goldberry/bind/Subscription.java#L3-L14) · [`PictureArrivals.java:L39–45`](../core/src/main/java/dev/goldberry/image/scalable/PictureArrivals.java#L39-L45) · [`PersonalDictionary.java:L96–101`](../core/src/main/java/dev/goldberry/text/spell/PersonalDictionary.java#L96-L101) · [`MediaPlayer.java:L535–542`](../optional/media/src/main/java/dev/goldberry/media/MediaPlayer.java#L535-L542) · [`ClipboardListeners.java:L31–43`](../core/src/main/java/dev/goldberry/render/clipboard/ClipboardListeners.java#L31-L43)

- **What this is:** The public `Subscription` contract says the second close does nothing.
- **Problem:** I registered the same picture callback twice, closed the first subscription twice and fired an arrival. It ran zero times because each close removed another matching entry.
- **Fix:** Give each registration its own holder, as `ClipboardListeners.add` does. Run the same two-registration test for picture, spelling, media, capture and crosshair listeners.
- **If we skip it:** A second cleanup by the owner can silence a still-live listener.

#### 48. Unsubscribing one observer can remove another

**Done** · *Reproduced* · [`Property.java:L119–133`](../core/src/main/java/dev/goldberry/bind/Property.java#L119-L133) · [`FieldListeners.java:L111–156`](../core/src/main/java/dev/goldberry/bind/runtime/FieldListeners.java#L111-L156) · [`FieldListeners.java:L188–207`](../core/src/main/java/dev/goldberry/bind/runtime/FieldListeners.java#L188-L207)

- **What this is:** Each subscription should detach its own callback.
- **Problem:** I registered two different consumers that compare equal and closed the second. Only the second ran on the next change because `remove` matched the first equal object.
- **Fix:** Give each registration a distinct callback identity and remove that registration on close. Use the same rule for field, repaint and restyle listeners.
- **If we skip it:** Detached views can still receive updates while the live view stops getting them.

#### 49. A failed dictionary import changes words without telling any field

**Done** · *Reproduced* · [`PersonalDictionary.java:L60–68`](../core/src/main/java/dev/goldberry/text/spell/PersonalDictionary.java#L60-L68)

- **What this is:** An application loads its saved personal words in one batch.
- **Problem:** Adding `["good", " "]` threw, but “good” remained installed, the revision stayed zero and no listener was called. Adding “good” again cannot trigger a change because the word is already present.
- **Fix:** Validate the whole input into a temporary collection before adding any words. Assert the previous words, revision and listeners are unchanged on failure.
- **If we skip it:** Existing fields can keep flagging a word that new fields accept.

#### 50. Failed watcher setup leaks operating system handles

**Done** · *Reproduced* · [`HotReload.java:L81–105`](../core/src/main/java/dev/goldberry/reload/HotReload.java#L81-L105)

- **What this is:** Hot reload opens one file watcher before registering the source directories.
- **Problem:** I removed a source directory between load and watch. Eight failed attempts took the Linux process from 9 to 33 open file descriptors, the handles used for files and watches.
- **Fix:** Close the new watch service if registration or thread startup fails, preserving the original exception. Transfer ownership only after successful startup.
- **If we skip it:** Repeated setup attempts leave watcher threads and handles behind.

#### 51. Unrelated writes can prevent an edit from appearing

**Done** · *Source trace* · [`HotReload.java:L87–92`](../core/src/main/java/dev/goldberry/reload/HotReload.java#L87-L92) · [`HotReload.java:L112–143`](../core/src/main/java/dev/goldberry/reload/HotReload.java#L112-L143)

- **What this is:** A short quiet period groups the multiple changes an editor makes in one save.
- **Problem:** The code discards event names and restarts the 120 ms wait for every file in the directory. A log written every 50 ms beside a stylesheet can postpone its reload indefinitely.
- **Fix:** Filter events by the watched paths before resetting the deadline. Treat a watcher overflow as a reason to check all sources.
- **If we skip it:** A developer can save valid markup and see the old window until the log stops.

#### 52. Cancelling a broken edit leaves a stale error

**Done** · *Reproduced* · [`ReloadableSource.java:L91–127`](../core/src/main/java/dev/goldberry/reload/ReloadableSource.java#L91-L127)

- **What this is:** The watcher keeps the last good value and exposes the most recent parse error.
- **Problem:** With `42 → bad → 42`, the final save compared equal to the last good text and skipped clearing `lastFailure()`. I still got the error for `bad`.
- **Fix:** Clear the failure when the saved text matches the last good text. Keep the empty reload result so no repaint is needed.
- **If we skip it:** An editor can show an error for a file the user already fixed.

#### 53. Dragging one Showcase picture offers two PNG files

**Done** · *Reproduced* · [`DragOutExports.java:L60–64`](../example/src/main/java/dev/goldberry/example/ui/input/drag/DragOutExports.java#L60-L64) · [`DragOutData.java:L87–97`](../core/src/main/java/dev/goldberry/render/backend/sdl3/dragout/DragOutData.java#L87-L97) · [`DragOffer.java:L112–116`](../core/src/main/java/dev/goldberry/input/dragout/DragOffer.java#L112-L116)

- **What this is:** Showcase supplies both an image and a named file. Each desktop adapter also makes a file from the image.
- **Problem:** The fallback appends another path even when the same picture was already exported. The image-plus-file probe returned two file paths.
- **Fix:** Use the existing named file as the fallback for this offer. Test both the image-only and already-exported picture cases.
- **If we skip it:** A file manager can copy two pictures for one drag, and Goldberry encodes and writes the image twice.

#### 54. A drag advertises text it cannot supply

**Done** · *Reproduced* · [`DragOutData.java:L39–55`](../core/src/main/java/dev/goldberry/render/backend/sdl3/dragout/DragOutData.java#L39-L55) · [`OfferedData.java:L47–86`](../core/src/main/java/dev/goldberry/render/dragout/OfferedData.java#L47-L86)

- **What this is:** Some desktop clients request UTF-8 text by the older name `UTF8_STRING`.
- **Problem:** With only a custom `text/plain;charset=utf-8` supplier, the returned types included the older name. Requesting its bytes returned `null`.
- **Fix:** Route the alias to the advertised UTF-8 supplier when no explicit alias is present. Add it only once.
- **If we skip it:** A target can select an advertised format and receive an empty drop.

### Media, captions and capture

#### 55. A complete HTTP range gets mistaken for a broken download or the entire file

**Done** · *Reproduced* · [`HttpIO.java:L723–735`](../optional/media/src/main/java/dev/goldberry/media/io/HttpIO.java#L723-L735) · [`HttpIO.java:L824–841`](../optional/media/src/main/java/dev/goldberry/media/io/HttpIO.java#L824-L841) · [`HttpIO.java:L863–873`](../optional/media/src/main/java/dev/goldberry/media/io/HttpIO.java#L863-L873)

- **What this is:** A media server can send a file in several partial responses.
- **Problem:** The reader discards the last byte number of each response. In an eight-byte test, `bytes 0-3/*` ended playback at byte four and `bytes 0-3/8` failed with retries off.
- **Fix:** Track each response's declared end. Continue a completed range at the next byte until the known end or a response confirming there are no more bytes, and reserve retries for actual short reads.
- **If we skip it:** Playback can truncate silently or wait through a reconnect delay for every part.

#### 56. A live WAV stream needs to rewind before it can play

**Done** · *Reproduced* · [`WavContainer.java:L181–218`](../optional/media/src/main/java/dev/goldberry/media/container/wav/WavContainer.java#L181-L218) · [`ByteReader.java:L80–90`](../optional/media/src/main/java/dev/goldberry/media/container/ByteReader.java#L80-L90)

- **What this is:** The player reads whole audio frames when a WAV writer has left the final data size unknown.
- **Problem:** It reads ahead, then seeks back to copy the same packet. A forward-only source delivering 1,024 bytes per read and 8,192 bytes of audio failed at line 217 with “the source cannot seek”.
- **Fix:** Fill the packet once and trim the last packet to the complete frames received. Test a short final packet and several small reads.
- **If we skip it:** A working audio feed stops when one packet spans two reads.

#### 57. Extra WAV metadata prevents playback on a pipe

**Done** · *Reproduced* · [`WavContainer.java:L77–103`](../optional/media/src/main/java/dev/goldberry/media/container/wav/WavContainer.java#L77-L103)

- **What this is:** WAV files can include extra sections before the music starts.
- **Problem:** Skipping a section uses an absolute seek. A 2,048-byte `JUNK` section on a forward-only stream with 1,024-byte reads failed during open, even with a known audio length.
- **Fix:** Validate each section's remaining length and pass it, including padding, to the existing `ByteReader.skip`. Cover a header that crosses a read boundary.
- **If we skip it:** Files that play locally can fail over a streaming connection before decoding starts.

#### 58. The camera can stay open if setup fails

**Done** · *Reproduced* · [`Cameras.java:L143–153`](../optional/camera/src/main/java/dev/goldberry/camera/Cameras.java#L143-L153) · [`DeviceCamera.java:L56–70`](../optional/camera/src/main/java/dev/goldberry/camera/DeviceCamera.java#L56-L70)

- **What this is:** Opening a camera acquires a stream, queries its permission and starts capture.
- **Problem:** When the fake camera threw on its first permission query, the caller received no camera and its stream remained open. The later polling loop already handles permission errors.
- **Fix:** Close the stream on construction failure as `Microphones.record` does. Have the fake camera throw on the first query and assert one close.
- **If we skip it:** A failed start can keep the device occupied.

#### 59. Old captions can reappear after switching to a subtitle file

**Done** · *Source trace* · [`Playback.java:L488–499`](../optional/media/src/main/java/dev/goldberry/media/engine/Playback.java#L488-L499) · [`Playback.java:L916–954`](../optional/media/src/main/java/dev/goldberry/media/engine/Playback.java#L916-L954)

- **What this is:** A background reader adds embedded captions while the application can replace them with an external file.
- **Problem:** The reader checks the stream number before parsing. If the application replaces the timeline during parsing, line 954 inserts the old caption into the new timeline.
- **Fix:** Guard replacement and the final stream check plus insertion with the same lock. Pause the reader before insertion in a test and switch sources.
- **If we skip it:** Captions in two languages can appear together after a switch.

#### 60. A queued subtitle selection can turn captions back on

**Done** · *Source trace* · [`Playback.java:L488–500`](../optional/media/src/main/java/dev/goldberry/media/engine/Playback.java#L488-L500) · [`Playback.java:L537–538`](../optional/media/src/main/java/dev/goldberry/media/engine/Playback.java#L537-L538) · [`Playback.java:L871–884`](../optional/media/src/main/java/dev/goldberry/media/engine/Playback.java#L871-L884)

- **What this is:** Selecting an embedded track queues a request. Hiding captions or loading a file takes effect immediately.
- **Problem:** If the reader is waiting for a packet, selecting a subtitle track then hiding it leaves the first request queued. When the packet arrives, the earlier choice wins.
- **Fix:** Order all subtitle changes through the same queue or discard superseded requests using a sequence number. Test the two actions while a fake read waits.
- **If we skip it:** The player can undo the user's last choice after a network delay.

#### 61. Capture listeners can get status changes in reverse order

**Done** · *Reproduced* · [`CameraFeed.java:L61–76`](../optional/camera/src/main/java/dev/goldberry/camera/backend/CameraFeed.java#L61-L76) · [`Recording.java:L254–263`](../optional/mic/src/main/java/dev/goldberry/mic/Recording.java#L254-L263)

- **What this is:** Subscribers update controls as recording and camera state changes.
- **Problem:** Closing from the first camera listener made the second see “Closed” then “Active”. Resuming from a pause callback likewise made the second microphone listener see “Paused” last while recording was active.
- **Fix:** Queue nested status changes until the current notification finishes. Test two listeners where the first changes state.
- **If we skip it:** A status label can show a paused microphone while it records.

#### 62. Seeking leaves old timing and success state in the FFmpeg decoder

**Done** · *Source trace* · [`FfmpegCliDecoder.java:L191–199`](../optional/media/src/main/java/dev/goldberry/media/ffmpegcli/FfmpegCliDecoder.java#L191-L199) · [`FfmpegCliDecoder.java:L246–255`](../optional/media/src/main/java/dev/goldberry/media/ffmpegcli/FfmpegCliDecoder.java#L246-L255) · [`FfmpegCliDecoder.java:L280–288`](../optional/media/src/main/java/dev/goldberry/media/ffmpegcli/FfmpegCliDecoder.java#L280-L288)

- **What this is:** A seek stops the external decoder and prepares a new one.
- **Problem:** The first packet without a timestamp inherits the last time before the seek. Earlier successful frames also prevent the new process from reporting that it decoded nothing.
- **Fix:** Reset `lastNanos` and `decoded` with the other fields in `flush()`. Test a seek after one good frame.
- **If we skip it:** Playback can resume at the wrong time or finish silently after a failed decode.

#### 63. A broken timestamp discards the rest of a subtitle file

**Done** · *Reproduced* · [`Subtitles.java:L98–126`](../optional/media/src/main/java/dev/goldberry/media/subtitle/Subtitles.java#L98-L126) · [`Subtitles.java:L180–191`](../optional/media/src/main/java/dev/goldberry/media/subtitle/Subtitles.java#L180-L191)

- **What this is:** Subtitle parsing promises to skip a broken block and keep valid cues.
- **Problem:** A 24-digit hour field followed by a valid second block threw `NumberFormatException`. A smaller number can fit in a Java integer and still overflow `Duration.ofHours`.
- **Fix:** Handle numeric and duration overflow per timing line. Assert that the valid second caption survives both cases.
- **If we skip it:** One bad timestamp prevents all captions from loading.

#### 64. A WebVTT comment can appear on screen

**Done** · *Reproduced* · [`Subtitles.java:L98–123`](../optional/media/src/main/java/dev/goldberry/media/subtitle/Subtitles.java#L98-L123)

- **What this is:** WebVTT files can include comments starting with `NOTE`.
- **Problem:** The parser searches every line in each block for a timestamp. A `NOTE archived` block followed by `00:01.000 --> 00:03.000` and `private` produced a caption reading “private”.
- **Fix:** Skip comment blocks before looking for times. Add a commented-out cue to the existing WebVTT test.
- **If we skip it:** Readers see annotations the author disabled.

#### 65. The synthetic camera keeps taking pictures after closure

**Done** · *Reproduced* · [`SyntheticCamera.java:L147–167`](../optional/camera/src/main/java/dev/goldberry/camera/synthetic/SyntheticCamera.java#L147-L167)

- **What this is:** Advancing the test clock can generate several camera pictures at once.
- **Problem:** The camera checks status only before the loop. At 30 frames per second, closing from the first picture callback still produced three frames over 100 milliseconds.
- **Fix:** Check active status on each iteration and return the number actually shown. Test closing and losing the camera in the first callback.
- **If we skip it:** A view can receive pictures after it has released its resources.

#### 66. A 60 Hz test camera misses the last frame

**Done** · *Reproduced* · [`SyntheticCamera.java:L81`](../optional/camera/src/main/java/dev/goldberry/camera/synthetic/SyntheticCamera.java#L81) · [`SyntheticCamera.java:L157–163`](../optional/camera/src/main/java/dev/goldberry/camera/synthetic/SyntheticCamera.java#L157-L163)

- **What this is:** The camera converts elapsed virtual time into frames.
- **Problem:** Rounding each frame to 16,666,667 nanoseconds gave 59 frames for exactly one second at 60 frames per second. The existing 30 Hz test rounds the other way.
- **Fix:** Compute cumulative frames from the format's exact rate numerator and denominator. Derive timestamps from the frame number.
- **If we skip it:** A test can miss the picture due exactly at its deadline.

#### 67. Splitting a synthetic microphone advance changes the recording

**Done** · *Reproduced* · [`SyntheticSource.java:L77–100`](../optional/mic/src/main/java/dev/goldberry/mic/source/SyntheticSource.java#L77-L100)

- **What this is:** Advancing virtual time delivers complete blocks and carries the remainder forward.
- **Problem:** At 44,100 Hz with 441-frame blocks, ten one-millisecond advances delivered zero frames while one ten-millisecond advance delivered 441. Each call drops a fraction of a frame.
- **Fix:** Keep the fractional remainder across advances and derive timestamps from total frames. Extend `SyntheticSourceTest.deterministic` with this rate.
- **If we skip it:** A meter or waveform depends on how the application divides its time steps.

#### 68. A negative microphone advance takes time away from future samples

**Done** · *Reproduced* · [`SyntheticSource.java:L79–86`](../optional/mic/src/main/java/dev/goldberry/mic/source/SyntheticSource.java#L79-L86)

- **What this is:** The synthetic source returns the count of frames delivered.
- **Problem:** A negative ten-millisecond step returned −480 frames. A negative five-millisecond step then suppressed the next positive ten-millisecond block.
- **Fix:** Reject a negative duration before touching the pending count, as `SyntheticCamera.advance` does.
- **If we skip it:** A bad clock delta silently changes later output.

#### 69. Large time conversions wrap or fail before validation

**Done** · *Reproduced* · [`SampleFormat.java:L26–34`](../optional/mic/src/main/java/dev/goldberry/mic/source/SampleFormat.java#L26-L34) · [`RecordingSpec.java:L47–55`](../optional/mic/src/main/java/dev/goldberry/mic/RecordingSpec.java#L47-L55)

- **What this is:** The microphone API converts time to sample counts and limits each block to one second.
- **Problem:** At 48 kHz, `withBlock(Duration.ofSeconds(89479))` accepted 24,704 frames after narrowing the result. Converting 60 hours threw even though 10,368,000,000 frames fit in a long.
- **Fix:** Validate block durations before narrowing. Split whole seconds from the remainder before multiplying in both conversion directions.
- **If we skip it:** A misconfigured block silently becomes a much shorter one and long recordings can fail during time conversion.

### Desktop windows and graphics

#### 70. The GPU uploads window pixels while the CPU still has them mapped

**Done** · *API contract* · [`MappedRaster.java:L97–106`](../optional/gpu/src/main/java/dev/goldberry/gpu/render/mapped/MappedRaster.java#L97-L106) · [`MappedRaster.java:L256–264`](../optional/gpu/src/main/java/dev/goldberry/gpu/render/mapped/MappedRaster.java#L256-L264) · [`SdlGpuCommandBuffer.java:L2047–2050`](../native/libgoldberry/src/main/java/dev/goldberry/natives/sdl/gpu/SdlGpuCommandBuffer.java#L2047-L2050)

- **What this is:** In-place painting lets Java write directly into the memory used to upload a frame to the graphics card.
- **Problem:** `MappedRaster.record` uploads while the painter still has access to the buffer. [SDL’s transfer buffer contract](https://wiki.libsdl.org/SDL3/SDL_MapGPUTransferBuffer) requires releasing that access before recording the upload.
- **Fix:** Use the existing staged copy path until the painter releases the mapping before upload and obtains a fresh view for the next paint. Update `SdlGpuDeviceTest.uploadsFromAPersistentMapping` to check this order.
- **If we skip it:** The current driver tests can pass while another driver shows stale or missing pixels. No visible corruption was reproduced.

#### 71. A timed-out shortcut connection can keep running without an owner

**Done** · *Reproduced* · [`HotkeyWorker.java:L40–47`](../native/libgoldberry/src/main/java/dev/goldberry/natives/desktop/shortcuts/HotkeyWorker.java#L40-L47) · [`PortalHotkeys.java:L99–138`](../native/libgoldberry/src/main/java/dev/goldberry/natives/desktop/shortcuts/PortalHotkeys.java#L99-L138)

- **What this is:** Desktop shortcut support gets five seconds to open a connection.
- **Problem:** Slow startup or interruption returns false, so the factory discards the worker. A JDK 25 probe interrupted startup, released the delayed connection, and saw the discarded worker enter its event loop.
- **Fix:** When the wait fails, mark the worker as closing and wake it. Let it close any connection it opens late.
- **If we skip it:** Each retry can leave another thread and desktop connection alive until the process exits.

#### 72. A malformed clipboard copy leaks native memory

**Done** · *Source trace* · [`SdlClipboard.java:L312–340`](../native/libgoldberry/src/main/java/dev/goldberry/natives/sdl/desktop/SdlClipboard.java#L312-L340) · [`SdlClipboard.java:L405–410`](../native/libgoldberry/src/main/java/dev/goldberry/natives/sdl/desktop/SdlClipboard.java#L405-L410)

- **What this is:** A copy can offer several formats. Java puts their bytes in an arena, a block of native memory that must be closed.
- **Problem:** Supply an image first and a null value second in an ordered map. The image is copied before validation fails, and `discard(id)` finds no arena because registration happens after the loop.
- **Fix:** Close the local arena on failure before registration. Keep the existing cleanup for offers that reached SDL.
- **If we skip it:** Every failed copy can retain an entire image even though `liveOffers()` reports zero.

#### 73. A texture upload accepts a starting byte inside a pixel

**Done** · *API contract* · [`CopyPass.java:L262–285`](../optional/gpu/src/main/java/dev/goldberry/gpu/CopyPass.java#L262-L285) · [`SdlGpuCommandBuffer.java:L2042–2067`](../native/libgoldberry/src/main/java/dev/goldberry/natives/sdl/gpu/SdlGpuCommandBuffer.java#L2042-L2067)

- **What this is:** An upload can read a picture starting at a specified byte in a larger buffer.
- **Problem:** A one-pixel RGBA image takes four bytes. A five-byte buffer, offset 1 and row length 4 pass both checks, although [SDL requires pixel-aligned upload data](https://wiki.libsdl.org/SDL3/SDL_UploadToGPUTexture).
- **Fix:** Reject unaligned offsets in the shared texture upload check. Test offsets 1 and 4 with enough buffer space for either.
- **If we skip it:** A request the toolkit accepts can fail on a driver that needs the promised alignment.

#### 74. An invalid native library override still passes the availability check

**Done** · *Reproduced* · [`NativeLibrary.java:L105–137`](../native/libgoldberry/src/main/java/dev/goldberry/natives/NativeLibrary.java#L105-L137)

- **What this is:** Before using native services, the application can check whether the platform library is present.
- **Problem:** With a classpath resource present and `goldberry.native.library` set to a missing file, a JDK 25 probe returned `true` from `isAvailable()`. Loading then threw `UnsatisfiedLinkError` because the explicit path takes priority.
- **Fix:** If an override is present, return the file check directly. Use packaged discovery only when the override is absent.
- **If we skip it:** Users see a native feature reported available and then fail when they use it.

#### 75. A tray handler that throws leaves an old menu update queued

**Done** · *Source trace* · [`SdlTray.java:L247–255`](../native/libgoldberry/src/main/java/dev/goldberry/natives/sdl/desktop/SdlTray.java#L247-L255) · [`SdlTray.java:L461–483`](../native/libgoldberry/src/main/java/dev/goldberry/natives/sdl/desktop/SdlTray.java#L461-L483)

- **What this is:** Menu changes requested by a tray click are deferred until the handler returns.
- **Problem:** A handler queues menu A and throws. The catch skips the pending update, so a later direct change to menu B can be overwritten by A on the next successful click.
- **Fix:** Drain the queued change when the outermost handler unwinds, including exceptional exits. Test a failed click followed by a new menu and a successful click.
- **If we skip it:** An unrelated action can restore old menu items and handlers.

#### 76. A failed tray rebuild leaves partial rows on screen

**Done** · *Source trace* · [`SdlTray.java:L205–221`](../native/libgoldberry/src/main/java/dev/goldberry/natives/sdl/desktop/SdlTray.java#L205-L221) · [`SdlTray.java:L266–283`](../native/libgoldberry/src/main/java/dev/goldberry/natives/sdl/desktop/SdlTray.java#L266-L283)

- **What this is:** Changing the menu structure removes the old native rows and inserts the replacement rows.
- **Problem:** If the second insertion fails, the first row is already in the native menu. Java records the rows only when the whole operation succeeds, so a retry cannot remove that partial row.
- **Fix:** Remove partially inserted rows on failure, or take the unusable tray down as its constructor already does. Test a failed second insertion.
- **If we skip it:** Retrying can produce duplicate entries or visible rows whose actions no longer work.

#### 77. A popup can outlive its owner on a different backend

**Done** · *Reproduced* · [`HeadlessBackend.java:L217–233`](../core/src/main/java/dev/goldberry/render/backend/headless/HeadlessBackend.java#L217-L233) · [`Sdl3Backend.java:L650–661`](../core/src/main/java/dev/goldberry/render/backend/sdl3/Sdl3Backend.java#L650-L661)

- **What this is:** Closing a window also closes the popup menus belonging to it.
- **Problem:** Both implementations check the owner’s class but accept an owner from a different instance. A JDK 25 probe opened a popup in headless session B for a window in A, closed the owner and observed the popup still open in B.
- **Fix:** Require `parent.backend() == this` before creating the popup. Extend `HeadlessPopupTest.ownerClosed` with a second backend.
- **If we skip it:** An orphaned popup can keep a session’s window list nonempty and prevent shutdown.

#### 78. Top-level child windows can attach to a closed or foreign parent

**Done** · *Reproduced* · [`HeadlessWindow.java:L295–305`](../core/src/main/java/dev/goldberry/render/backend/headless/HeadlessWindow.java#L295-L305) · [`Sdl3Window.java:L686–700`](../core/src/main/java/dev/goldberry/render/backend/sdl3/Sdl3Window.java#L686-L700)

- **What this is:** A child window belongs to a parent that takes it down when it closes.
- **Problem:** The headless backend accepted a closed parent and a parent from another session, whose child stayed open when the parent closed. SDL checks for closure but also misses the session check.
- **Fix:** Check the parent’s backend and open state in both implementations before changing the relationship.
- **If we skip it:** Modal windows can remain attached to a parent that can never close them.

#### 79. The headless backend applies the wrong resize

**Done** · *Reproduced* · [`HeadlessWindow.java:L440–454`](../core/src/main/java/dev/goldberry/render/backend/headless/HeadlessWindow.java#L440-L454) · [`HeadlessBackend.java:L374–378`](../core/src/main/java/dev/goldberry/render/backend/headless/HeadlessBackend.java#L374-L378)

- **What this is:** Headless tests ask a window to resize and see the new size when the event arrives.
- **Problem:** In a JDK 25 probe, requests for 200 then 300 pixels made the first handler see 300. A request for 250 followed by a simulated drag to 350 left the window at 250 after both events.
- **Fix:** Apply the size carried by each resize event in order instead of reading one shared pending size. Cover both sequences, including popups.
- **If we skip it:** A test can lay out and paint different window sizes for the same event.

#### 80. An empty clipboard write leaves earlier text available to paste

**Done** · *Reproduced* · [`HeadlessClipboard.java:L193–219`](../core/src/main/java/dev/goldberry/render/backend/headless/HeadlessClipboard.java#L193-L219) · [`Clipboard.java:L149–168`](../core/src/main/java/dev/goldberry/render/clipboard/Clipboard.java#L149-L168)

- **What this is:** An empty set of clipboard formats is a request to clear the clipboard.
- **Problem:** After copying `before`, a JDK 25 probe called `write(Map.of())`. It returned true and `text()` still returned `before`, unlike the native implementation.
- **Fix:** Route empty writes through `clear()`, preserving refusal and listener behavior. Repeat the native empty-offer test with text already present.
- **If we skip it:** Clipboard tests can still paste text that a desktop would have cleared.

#### 81. A rejected headless clipboard offer changes the clipboard silently

**Done** · *Reproduced* · [`HeadlessClipboard.java:L106–116`](../core/src/main/java/dev/goldberry/render/backend/headless/HeadlessClipboard.java#L106-L116)

- **What this is:** Headless tests can supply clipboard formats whose bytes are created only when pasted.
- **Problem:** A JDK 25 probe offered a valid first supplier and a null second one. After the expected exception the original formats were gone, only the first new format remained, and listeners had no notification.
- **Fix:** Validate the full ordered offer before clearing the old entries. Extend the existing null-supplier test to assert the previous contents.
- **If we skip it:** A failed setup changes later paste results and leaves the Paste action out of sync.

#### 82. A nonzero 3D direction can turn into the zero vector

**Done** · *Reproduced* · [`Vector3.java:L48–61`](../optional/gpu/src/main/java/dev/goldberry/gpu/raytrace/Vector3.java#L48-L61)

- **What this is:** Ray tracing scales a direction to length one.
- **Problem:** Squaring the components in single precision made `(1e20, 0, 0)` normalize to zero and made `(1e-25, 0, 0)` throw. Both should point along the positive x axis.
- **Fix:** Compute the norm and divide the components in double precision before casting the final components. Add both values to `RayTraceValuesTest`.
- **If we skip it:** Valid scene coordinates can cause ray creation or camera setup to fail.

### Charts and scrolling

#### 83. The chart gives the wrong numbers for quarter steps

**Done** · *Reproduced* · [`ChartSurface.java:L330–334`](../widgets/src/main/java/dev/goldberry/widgets/data/linechart/ChartSurface.java#L330-L334) · [`ChartSurface.java:L638–644`](../widgets/src/main/java/dev/goldberry/widgets/data/linechart/ChartSurface.java#L638-L644)

- **What this is:** The chart chooses how many decimal places to print from the distance between grid lines.
- **Problem:** A range of 0 to 10 with five labels gives a step of 2.5, but 2.5 prints as 3 and 7.5 as 8. A range of 0 to 1 uses 0.25, which prints as 0.3.
- **Fix:** Derive the decimal count from the step's significant digits, including the fractional part of 2.5. For a flat line use the value's own precision.
- **If we skip it:** The grid shows different values from the data plotted on it.

#### 84. Time labels can all fall before the plotted range when clocks turn back

**Done** · *Reproduced* · [`TimeTicks.java:L173–196`](../widgets/src/main/java/dev/goldberry/widgets/data/plot/TimeTicks.java#L173-L196) · [`ChartSurface.java:L356–366`](../widgets/src/main/java/dev/goldberry/widgets/data/linechart/ChartSurface.java#L356-L366)

- **What this is:** The chart aligns labels to the local clock in the selected time zone.
- **Problem:** For `Europe/Berlin` on October 25, 2026, from 01:15 to 01:25 UTC, asking for five labels returned 22 between 00:16 and 00:58 UTC. Converting the repeated local hour back to an instant picked its earlier occurrence.
- **Fix:** Preserve the starting offset through an overlap and skip any tick before `from`. Test both occurrences of the repeated hour.
- **If we skip it:** Users inspecting the second occurrence can see no correctly placed time labels.

#### 85. Small positive chart labels all print as zero

**Done** · *Reproduced* · [`LogTicks.java:L152–158`](../widgets/src/main/java/dev/goldberry/widgets/data/plot/LogTicks.java#L152-L158) · [`ChartSurface.java:L638–644`](../widgets/src/main/java/dev/goldberry/widgets/data/linechart/ChartSurface.java#L638-L644)

- **What this is:** A logarithmic chart spaces values by powers of ten.
- **Problem:** For `1e-9` through `1e-7`, all five generated tick values printed as `0.000000`. Both linear and logarithmic labels stop at six decimal places.
- **Fix:** Switch to scientific notation when the decimal limit would merge distinct ticks. Check the resulting label strings.
- **If we skip it:** A chart whose scale excludes zero can display zero at every grid line.

#### 86. A linked chart can ignore Home after the crosshair moves elsewhere

**Done** · *Reproduced* · [`ChartPlot.java:L155–191`](../widgets/src/main/java/dev/goldberry/widgets/data/linechart/ChartPlot.java#L155-L191) · [`CrosshairGroup.java:L67–83`](../widgets/src/main/java/dev/goldberry/widgets/data/CrosshairGroup.java#L67-L83)

- **What this is:** Linked charts share one vertical marker, with a readout on the active chart.
- **Problem:** I pressed Home on chart A, End on B, then Home on A. The shared index stayed at 2 because A remembered 0, and the same check ignored Home after `group.clear()`.
- **Fix:** Track which chart owns the current marker and skip an update only when both the owner and shared index match. Test moving the keyboard between two charts and clearing the group.
- **If we skip it:** The active chart can display a different point from the one the user requested.

#### 87. Extra timestamps can put several labels on the last point

**Done** · *Source trace* · [`TimeAxis.java:L86–98`](../widgets/src/main/java/dev/goldberry/widgets/data/TimeAxis.java#L86-L98) · [`ChartSurface.java:L352–377`](../widgets/src/main/java/dev/goldberry/widgets/data/linechart/ChartSurface.java#L352-L377) · [`PlotGeometry.java:L225–230`](../widgets/src/main/java/dev/goldberry/widgets/data/linechart/geometry/PlotGeometry.java#L225-L230)

- **What this is:** The chart accepts a timestamp list that covers at least the number of data points.
- **Problem:** Give two points the times 10:00 and 10:01 with one spare timestamp at 11:00. The geometry ends at 10:01, but the labels run to 11:00 and the painter clamps later labels onto the right edge.
- **Fix:** Use `timeAxis.at(points() - 1)` for the end of the plotted interval and the readout span. Add a case with a longer time list than data.
- **If we skip it:** Axis text can overlap and imply that the chart covers much more time than it does.

#### 88. A section header can leave every following list position stale

**Done** · *Reproduced* · [`MeasuredWindow.java:L234–243`](../widgets/src/main/java/dev/goldberry/widgets/panel/list/measure/MeasuredWindow.java#L234-L243) · [`MeasuredWindow.java:L271–300`](../widgets/src/main/java/dev/goldberry/widgets/panel/list/measure/MeasuredWindow.java#L271-L300)

- **What this is:** A virtual list remembers row positions so it can draw just the rows on screen.
- **Problem:** Use three sections, a 20-pixel row estimate and a measured first header of 30. After measuring the second header as 20, the third row still started at 100 instead of 90 because the code compared with the row estimate.
- **Fix:** Read the previous `leadOf` value before replacing the header estimate. Invalidate positions and account for any other headers affected by a changed estimate.
- **If we skip it:** Scrolling or jumping to a row can land at the wrong height.

#### 89. A histogram boundary reports the wrong bin

**Done** · *Reproduced* · [`Geometry.java:L32–61`](../optional/plot/src/main/java/dev/goldberry/plot/view/Geometry.java#L32-L61) · [`HistogramPlot.java:L114–127`](../optional/plot/src/main/java/dev/goldberry/plot/histogram/HistogramPlot.java#L114-L127)

- **What this is:** Pointing at a bar displays its interval and count.
- **Problem:** For values 0, 1 and 2 in two bins, pointing at x = 1 and y = 0.5 selected `[0, 1): 1`. The data and label place 1 in `[1, 2]: 2`, but both hit boxes include the edge and the first wins.
- **Fix:** Apply the same upper-edge rule to histogram hit testing as to counting. Keep the last bin's outer edge and test both cases.
- **If we skip it:** The displayed count can contradict the value directly under the pointer.

#### 90. A heatmap of zeroes can show a full colour gradient

**Done** · *Source trace* · [`PlotSurface.java:L142–150`](../optional/plot/src/main/java/dev/goldberry/plot/view/PlotSurface.java#L142-L150) · [`PlotDrawing.java:L209–227`](../optional/plot/src/main/java/dev/goldberry/plot/view/PlotDrawing.java#L209-L227)

- **What this is:** A constant grid uses the middle colour and a single legend value.
- **Problem:** A grid containing both `-0.0` and `0.0` maps every cell to the middle colour. `Double.compare` distinguishes the two zeroes, so the legend paints a gradient with zero at both ends.
- **Fix:** Compare the finite endpoints using `==`, as the plot axis does. Include both signs of zero in the constant-grid test.
- **If we skip it:** The legend suggests a range that the data does not have.

### Markup, translations and images

#### 91. A script string becomes visible HTML

**Done** · *Reproduced* · [`HtmlTokenizer.java:L134–148`](../optional/html/src/main/java/dev/goldberry/html/HtmlTokenizer.java#L134-L148)

- **What this is:** The tokenizer keeps script and style contents out of displayed prose.
- **Problem:** It treats any matching prefix as the end tag. Parsing `<script>const x='</scripted><b>inner</b>'</script><p>body</p>` displayed `inner ' body`.
- **Fix:** Check for a tag boundary after the name and keep searching when the next character continues the name. Test both raw-text tags.
- **If we skip it:** Hidden script or style text can appear as ordinary document content.

#### 92. The SVG view silently changes malformed text

**Done** · *Reproduced* · [`SvgSource.java:L142–156`](../optional/vector/src/main/java/dev/goldberry/vector/view/SvgSource.java#L142-L156) · [`SvgText.java:L47–61`](https://github.com/DigitalSmile/goldberry/blob/5c129ab6b7beb502c31a73022e58cba84d57a48f/optional/vector/src/main/java/dev/goldberry/vector/SvgText.java#L47-L61)

- **What this is:** Applications can pass the same Java text to the SVG parser or the SVG view.
- **Problem:** An unpaired UTF-16 character U+D800 was rejected by `Svg.parse`, but `SvgSource.text(...).read()` returned `<svg>?</svg>`. Converting to bytes first replaced the bad character.
- **Fix:** Check for malformed input before encoding the text source, or use a UTF-8 encoder that reports errors. Exercise the view source with the existing malformed string fixture.
- **If we skip it:** Bad document text can be silently rendered as a different drawing.

#### 93. A dotted capital I changes the image path and the crop

**Done** · *Reproduced* · [`ImageAddress.java:L49–57`](../core/src/main/java/dev/goldberry/image/ImageAddress.java#L49-L57)

- **What this is:** A sprite address names a file and the rectangle to display within it.
- **Problem:** Lowercasing `İ` creates two characters. The parser used that longer string’s index in the original and turned `İ.png#xywh=12,0,1,1` into `İ.png##xywh=2,0,1,1`.
- **Fix:** Locate the fragment in the original using a case-insensitive comparison at each candidate `#`. Keep the last matching marker.
- **If we skip it:** A valid file can disappear or be cropped from the wrong column.

#### 94. Exact plural cases can never match their number

**Done** · *Reproduced* · [`IcuMessage.java:L118–127`](../core/src/main/java/dev/goldberry/i18n/IcuMessage.java#L118-L127) · [`IcuMessage.java:L287–306`](../core/src/main/java/dev/goldberry/i18n/IcuMessage.java#L287-L306)

- **What this is:** A translation can supply special wording for one exact count before using the language’s plural rules.
- **Problem:** The parser stores exact keys verbatim but strips zeros from the value. I got the fallback for `=1.0` with `1`, and the parser accepted `=oops`.
- **Fix:** Parse and normalize the number after `=` using the same decimal rule as lookup. Reject malformed keys at parse time.
- **If we skip it:** An accepted translation silently uses the wrong wording.

#### 95. English can show “1 files”

**Done** · *Reproduced* · [`IcuMessage.java:L118–127`](../core/src/main/java/dev/goldberry/i18n/IcuMessage.java#L118-L127) · [`IcuMessage.java:L146–148`](../core/src/main/java/dev/goldberry/i18n/IcuMessage.java#L146-L148) · [`PluralOperands.java:L25–30`](../core/src/main/java/dev/goldberry/i18n/PluralOperands.java#L25-L30)

- **What this is:** The language rules distinguish a written decimal from a whole number.
- **Problem:** `BigDecimal("1.0")` chose the decimal branch, then the number formatter hid the zero. The probe printed `1 files`.
- **Fix:** Make the displayed precision and the plural operands agree. Preserve the visible fraction digits on `#` for explicitly scaled decimals.
- **If we skip it:** Labels can disagree with the number beside them.

#### 96. Markup accepts half of a Unicode character

**Done** · *Reproduced* · [`KdlParser.java:L353–365`](../core/src/main/java/dev/goldberry/kdl/KdlParser.java#L353-L365)

- **What this is:** A `\u{…}` escape represents one Unicode scalar value, a complete code point outside the surrogate range.
- **Problem:** The parser accepted `\u{d800}` and returned an isolated UTF-16 surrogate. `Character.toChars` accepts that number even though it is not a scalar.
- **Fix:** Reject `0xD800` through `0xDFFF` before conversion and retain the positioned syntax error. Test a valid supplementary character alongside it.
- **If we skip it:** Later encoding can replace the character and change the text.

#### 97. A comment breaks a continued KDL line

**Done** · *Reproduced* · [`KdlParser.java:L524–555`](../core/src/main/java/dev/goldberry/kdl/KdlParser.java#L524-L555)

- **What this is:** A trailing backslash lets the next line continue the current widget declaration.
- **Problem:** With `x \ // more` followed by `a="text"`, the parser stopped at the comment’s newline and failed at the equals sign on line two. A backslash without a newline also passes between two entries.
- **Fix:** Consume the allowed comments and spacing as part of the continuation, then require its line ending. Test both forms.
- **If we skip it:** Adding an explanatory comment can turn a working document into a syntax error.

#### 98. The high-density lookup can change a directory name on Windows

**Done** · *Reproduced* · [`ImageAddress.java:L84–95`](../core/src/main/java/dev/goldberry/image/ImageAddress.java#L84-L95) · [`Registry.java:L59–72`](../core/src/main/java/dev/goldberry/css/image/Registry.java#L59-L72)

- **What this is:** The high-density image should sit beside the original file with `@2x` added to its name.
- **Problem:** For `C:\ui.v2\button` the probe produced `C:\ui@2x.v2\button`. Only forward slashes count when deciding whether a dot starts the extension.
- **Fix:** Recognize both separators in Windows paths before searching the last component for its extension. Extend the existing dotted-directory test.
- **If we skip it:** The larger asset is missed on a high-resolution screen even when it exists.

#### 99. HTML numeric character references accept signs and mishandle large values

**Done** · *Reproduced* · [`Entities.java:L98–124`](../optional/html/src/main/java/dev/goldberry/content/entity/Entities.java#L98-L124)

- **What this is:** A reference such as `&#65;` spells a character by number.
- **Problem:** `&#+65;` and `&#６５;` both became A, while `&#2147483648;` remained literal. Java's number parser accepts signs and non-ASCII digits and treats overflow as a syntax error.
- **Fix:** Validate decimal or hexadecimal ASCII digits and handle a valid number beyond Unicode as the replacement character. Keep malformed references literal.
- **If we skip it:** Pasted text can change unexpectedly and the result depends on which side of the integer limit the number falls.

#### 100. A doubled sprite rectangle can wrap to a negative coordinate

**Done** · *Reproduced* · [`ImageAddress.java:L64–75`](../core/src/main/java/dev/goldberry/image/ImageAddress.java#L64-L75) · [`ImageAddress.java:L95–102`](../core/src/main/java/dev/goldberry/image/ImageAddress.java#L95-L102) · [`Registry.java:L59–72`](../core/src/main/java/dev/goldberry/css/image/Registry.java#L59-L72)

- **What this is:** The density lookup multiplies each coordinate and dimension by the image scale.
- **Problem:** The parser accepted x = 1,073,741,824, then `atDensity(2)` returned x = −2,147,483,648. A width of the same size can throw before the optional variant lookup handles failures.
- **Fix:** Use checked multiplication, reject overflow in the public conversion and skip an unrepresentable optional variant in the resolver.
- **If we skip it:** Invalid rectangles can escape the positive-region checks or interrupt painting.

#### 101. The smallest 64-bit integer breaks plural formatting

**Done** · *Reproduced* · [`PluralOperands.java:L19–30`](../core/src/main/java/dev/goldberry/i18n/PluralOperands.java#L19-L30) · [`PluralOperands.java:L49–63`](../core/src/main/java/dev/goldberry/i18n/PluralOperands.java#L49-L63) · [`IcuMessage.java:L118–125`](../core/src/main/java/dev/goldberry/i18n/IcuMessage.java#L118-L125)

- **What this is:** Plural rules use the absolute magnitude of a count.
- **Problem:** `PluralOperands.of(Long.MIN_VALUE)` returned negative magnitude fields. Formatting the same value through a plural message threw `ArithmeticException` because its positive magnitude exceeds `long`.
- **Fix:** Define and enforce the supported magnitude consistently at both entry points. If all long values must work, handle this magnitude without narrowing it to a signed long.
- **If we skip it:** One valid Java integer has two incompatible failure modes.

#### 102. Long delays can fire immediately

**Done** · *Reproduced* · [`TimerQueue.java:L69–86`](../core/src/main/java/dev/goldberry/render/event/TimerQueue.java#L69-L86) · [`TimerQueue.java:L143–158`](../core/src/main/java/dev/goldberry/render/event/TimerQueue.java#L143-L158)

- **What this is:** The timer queue adds the delay to the current nanosecond clock.
- **Problem:** With the clock at 1 ms, a delay of `Duration.ofNanos(Long.MAX_VALUE)` wrapped negative and fired in the first `fireDue()` call. A deadline exactly at the maximum also looks like an empty queue.
- **Fix:** Reject unrepresentable deadlines before enqueueing, or use checked addition and track emptiness separately. Test both boundary values with a fixed clock.
- **If we skip it:** An app using a very long delay to defer work may run it right away.

## Should fix

### Memory and response times

#### 103. One long HTML paragraph can trigger repeated full scans

**Done** · *Source trace* · [`Entities.java:L24–30`](../optional/html/src/main/java/dev/goldberry/content/entity/Entities.java#L24-L30) · [`Entities.java:L50–59`](../optional/html/src/main/java/dev/goldberry/content/entity/Entities.java#L50-L59)

- **What this is:** The tokenizer looks for a semicolon within 34 characters of each ampersand.
- **Problem:** It searches to the end of the text before checking the limit. A run of 100,000 ampersands with no semicolon requests searches spanning about five billion characters in total.
- **Fix:** Use the bounded `String.indexOf` overload with an exclusive end just past the last permitted position. Test a reference at the boundary.
- **If we skip it:** Paste and preview work can grow with the square of the text length.

#### 104. Open-ended streams keep every embedded caption

**Done** · *Source trace* · [`Playback.java:L941–954`](../optional/media/src/main/java/dev/goldberry/media/engine/Playback.java#L941-L954) · [`SubtitleTimeline.java:L23–63`](../optional/media/src/main/java/dev/goldberry/media/engine/SubtitleTimeline.java#L23-L63)

- **What this is:** The player stores captions by start time and looks up what should show now.
- **Problem:** The timeline only clears on a source change or when subtitles are hidden. One distinct caption every two seconds leaves 43,200 entries after a day, even on a forward-only stream.
- **Fix:** Drop expired cues behind the playback clock on streams that cannot seek. Keep overlapping and future cues and test that a long active one survives.
- **If we skip it:** A live player steadily retains text and timing entries until it closes.

#### 105. Fast resizing can queue a full render for every intermediate size

**Done** · *Source trace* · [`ScalableRasters.java:L143–172`](../core/src/main/java/dev/goldberry/image/scalable/ScalableRasters.java#L143-L172) · [`PictureArrivals.java:L32–36`](../core/src/main/java/dev/goldberry/image/scalable/PictureArrivals.java#L32-L36) · [`Launcher.java:L364`](../core/src/main/java/dev/goldberry/Launcher.java#L364)

- **What this is:** The UI sends expensive image draws to background threads and repaints when each finishes.
- **Problem:** When a slow picture is resized through 100 distinct widths, the pending map accepts 100 different keys. The cache limits finished images only, and every old completion requests another repaint.
- **Fix:** Bound concurrent renders for the same document and keep the latest pending size for each active view. Test with an intentionally blocked renderer and several new sizes.
- **If we skip it:** Old sizes compete with the visible one for memory and CPU, then wake every window.

#### 106. A single image can exceed the whole raster cache budget

**Done** · *Reproduced* · [`ScalableRasters.java:L196–211`](../core/src/main/java/dev/goldberry/image/scalable/ScalableRasters.java#L196-L211) · [`ScalableRastersTest.java:L59–74`](../core/src/test/java/dev/goldberry/image/scalable/ScalableRastersTest.java#L59-L74)

- **What this is:** A raster is the finished pixel image. The cache has a 64 MiB budget for these images.
- **Problem:** The eviction loop skips the newest entry. A 100-byte test cache retained 1,600 bytes after a single draw, and one 5,120 × 3,840 image needs 75 MiB.
- **Fix:** Check the requested byte count before starting a cached draw. Above budget, scale a smaller raster and verify that repaint never schedules the same oversized work again.
- **If we skip it:** A large zoom can evict every other image and still leave the cache over budget.

#### 107. Sticky section headers rescan the same rows on every scroll

**Done** · *Source trace* · [`MeasuredWindow.java:L246–261`](../widgets/src/main/java/dev/goldberry/widgets/panel/list/measure/MeasuredWindow.java#L246-L261) · [`ListState.java:L295–310`](../widgets/src/main/java/dev/goldberry/widgets/panel/list/ListState.java#L295-L310)

- **What this is:** The list looks up the current and next section to place a pinned header.
- **Problem:** In a single section of 10,000 rows, scrolling near the middle walks about 5,000 rows backwards and 10,000 forwards for one placement. The list already scans section keys when the model changes.
- **Fix:** Record the section starts during `sync` and look up the surrounding pair by binary search. Test a large section with a counting probe.
- **If we skip it:** A list that draws only a few rows still does work proportional to the whole section on each update.

#### 108. A multi-select repeatedly searches all earlier choices

**Done** · *Source trace* · [`Select.java:L389–400`](../widgets/src/main/java/dev/goldberry/widgets/controls/select/Select.java#L389-L400) · [`Select.java:L425–433`](../widgets/src/main/java/dev/goldberry/widgets/controls/select/Select.java#L425-L433) · [`SelectState.java:L430–444`](../widgets/src/main/java/dev/goldberry/widgets/controls/select/SelectState.java#L430-L444)

- **What this is:** The control turns a set of selected values into ordered chips and marks rows in the dropdown.
- **Problem:** For 5,000 distinct chosen values, `out.contains` alone does 12,497,500 comparisons. `selectedOptions` and the popup then perform more linear searches over the result.
- **Fix:** Use an insertion-ordered set to collect unique values and a set for membership when building chips and rows. Keep the public list order.
- **If we skip it:** A large selection can delay every rebuild of the dropdown.

#### 109. Moving over a timed plot scans every sample

**Done** · *Source trace* · [`PlotGeometry.java:L179–199`](../widgets/src/main/java/dev/goldberry/widgets/data/linechart/geometry/PlotGeometry.java#L179-L199) · [`ChartSurface.java:L572–606`](../widgets/src/main/java/dev/goldberry/widgets/data/linechart/ChartSurface.java#L572-L606)

- **What this is:** The chart finds the sample nearest the pointer on each motion event.
- **Problem:** A plot with 100,000 samples checks all 100,000 distances per event, even when the pointer remains over the same sample. At 60 events per second this is six million distance checks.
- **Fix:** For ordered timestamps, use binary search and compare the adjacent points, preserving the current tie rule. Keep the scan for unordered input if that remains supported.
- **If we skip it:** Dense charts spend time on invisible points even when no redraw is needed.

#### 110. Repainting can repeat a spelling check already in progress

**Done** · *Reproduced* · [`SpellCheck.java:L118–134`](../core/src/main/java/dev/goldberry/text/spell/SpellCheck.java#L118-L134) · [`SpellCheck.java:L224–253`](../core/src/main/java/dev/goldberry/text/spell/SpellCheck.java#L224-L253)

- **What this is:** Fields save spelling results by line and check new lines in background batches.
- **Problem:** Requesting “hello” twice before the first answer arrived ran the checker twice. The second request remains in the waiting set even after the first answer enters the cache.
- **Fix:** Remove newly answered lines from the waiting set when a batch matches the current revision. Cover a repeated request in the existing queued-executor test.
- **If we skip it:** A repaint can make another dictionary pass over every visible line.

#### 111. The next event pump can sleep while holding a mouse release

**Done** · *Source trace* · [`Sdl3Backend.java:L730–759`](../core/src/main/java/dev/goldberry/render/backend/sdl3/Sdl3Backend.java#L730-L759) · [`Sdl3EventPathTest.java:L440–466`](../core/src/test/java/dev/goldberry/render/backend/sdl3/Sdl3EventPathTest.java#L440-L466)

- **What this is:** A failing event handler leaves later events for the next trip through the desktop event loop.
- **Problem:** After a motion handler throws, a release can be waiting in `undelivered`. The pump waits for new native input before checking that list, and the test only checks eventual delivery.
- **Fix:** Choose a zero wait when `undelivered` is nonempty. Test the wait decision directly without a clock threshold.
- **If we skip it:** A quiet desktop can look stuck until the full timeout or another input event.

### Cleanup and error handling

#### 112. A screenshot failure can destroy an earlier capture

**Done** · *Source trace* · [`Captures.java:L20–36`](../core/src/main/java/dev/goldberry/Captures.java#L20-L36)

- **What this is:** The launcher writes a captured frame to the requested PNG path.
- **Problem:** Writing a new capture to an existing path truncates the old file first. A disk-full failure partway through leaves only a partial PNG.
- **Fix:** Write a sibling temporary file and replace the target after the write succeeds. Test that a failed replacement leaves the old capture readable.
- **If we skip it:** A failed diagnostic run can erase the last usable image.

#### 113. An export to an existing folder can overwrite and delete a note

**Done** · *Source trace* · [`DragOutExports.java:L53–57`](../example/src/main/java/dev/goldberry/example/ui/input/drag/DragOutExports.java#L53-L57) · [`DragOutExports.java:L83–91`](../example/src/main/java/dev/goldberry/example/ui/input/drag/DragOutExports.java#L83-L91) · [`Keepsake.java:L11–15`](../example/src/main/java/dev/goldberry/example/ui/input/drag/Keepsake.java#L11-L15)

- **What this is:** The example’s `in(folder)` helper accepts an existing directory. The ordinary Showcase uses a private temporary directory.
- **Problem:** If `goldberry-note.txt` already exists in that folder, offering a note overwrites it and schedules it for deletion at exit. Current calls to this helper use test directories.
- **Fix:** Create a private subdirectory or use a new unique file for a supplied folder. Test with a pre-existing sentinel file and keep it unchanged.
- **If we skip it:** Anyone reusing the example with an existing export folder can lose a file.

#### 114. A cancelled web view cookie request escapes page cleanup

**Done** · *Source trace* · [`Webview.java:L642–660`](../native/libgoldberry/src/main/java/dev/goldberry/natives/webview/Webview.java#L642-L660) · [`Webview.java:L716–719`](../native/libgoldberry/src/main/java/dev/goldberry/natives/webview/Webview.java#L716-L719) · [`Webview.java:L879–892`](../native/libgoldberry/src/main/java/dev/goldberry/natives/webview/Webview.java#L879-L892)

- **What this is:** Each pending browser request has an entry in a process-wide map and an identifier on its page.
- **Problem:** Cancelling a read or deletion removes the identifier from the page only. Close the page before the engine responds and its cleanup misses the global entry, which stays if no reply comes.
- **Fix:** Remove both registrations on completion, including cancellation. Keep the page’s identifier set safe when another thread cancels and test cancellation before close.
- **If we skip it:** Repeated cancelled requests can leave futures behind for the life of the application.

#### 115. GPU commands allow cancellation after a display image has been acquired

**Done** · *API contract* · [`SdlGpuCommandBuffer.java:L279–299`](../native/libgoldberry/src/main/java/dev/goldberry/natives/sdl/gpu/SdlGpuCommandBuffer.java#L279-L299) · [`SdlGpuCommandBuffer.java:L520–525`](../native/libgoldberry/src/main/java/dev/goldberry/natives/sdl/gpu/SdlGpuCommandBuffer.java#L520-L525)

- **What this is:** A command buffer records work for one submission. It can acquire the next image to show in a window.
- **Problem:** After a successful acquisition, `cancel()` still marks the commands finished and calls SDL. [SDL forbids that cancellation](https://wiki.libsdl.org/SDL3/SDL_CancelGPUCommandBuffer), so the caller cannot recover by submitting.
- **Fix:** Record a successful nonempty acquisition and reject cancellation before changing state. Test that submission still works afterward.
- **If we skip it:** A future error handler using cancellation can strand a display image. The current compositor submits on failure.

#### 116. Two native library extractors leave partial files after a copy error

**Done** · *Source trace* · [`NativeLibrary.java:L160–182`](../native/libgoldberry/src/main/java/dev/goldberry/natives/NativeLibrary.java#L160-L182) · [`WebviewLibrary.java:L169–187`](../native/libgoldberry/src/main/java/dev/goldberry/natives/webview/WebviewLibrary.java#L169-L187)

- **What this is:** The main and embedded browser libraries each extract a file from a platform jar before loading it.
- **Problem:** Both register the file and directory for deletion only after copying. If the disk fills during the copy, neither the directory nor the partial file is registered.
- **Fix:** Share one copy routine in `ClassifierJar`. Register the directory then the file before copying, as `HtmlNativeLibrary` does, and test with a stream that throws midway.
- **If we skip it:** Failed launches can strand files and consume more space on a disk that is already full.

#### 117. A module reader stays open after a failed resource read

**Done** · *Source trace* · [`ClassifierJar.java:L110–120`](../native/libgoldberry/src/main/java/dev/goldberry/natives/ClassifierJar.java#L110-L120)

- **What this is:** When the library is on Java’s module path, the loader opens a reader for its jar and transfers ownership to the returned stream.
- **Problem:** If the reader opens but `reader.open(resource)` throws, neither the absent-resource branch nor the returned stream closes the reader.
- **Fix:** Close the reader on every path that does not return a stream. Preserve the original read failure and test a reader that throws.
- **If we skip it:** Repeated failed reads can keep jar handles open until garbage collection.

#### 118. Device discovery leaks an SDL subsystem reference if a binding fails

**Done** · *Source trace* · [`SdlAudioDevices.java:L57–60`](../native/libgoldberry/src/main/java/dev/goldberry/natives/sdl/audio/SdlAudioDevices.java#L57-L60) · [`SdlCameras.java:L58–61`](../native/libgoldberry/src/main/java/dev/goldberry/natives/sdl/camera/SdlCameras.java#L58-L61) · [`SdlRecordingStream.java:L66–81`](../native/libgoldberry/src/main/java/dev/goldberry/natives/sdl/audio/SdlRecordingStream.java#L66-L81)

- **What this is:** Each audio or camera user starts a shared subsystem and releases its share when it closes.
- **Problem:** An older local library with a missing device function can fail when `Holder.CALLS` first loads. These methods start the subsystem before resolving those bindings and return no object that can release it.
- **Fix:** Resolve the bindings first, then unwind any failed open as `SdlAudioStream.open` already does. Test that a simulated failure leaves the subsystem count unchanged.
- **If we skip it:** A failed feature can keep its subsystem running after every successful user has closed.

#### 119. A failed image drag leaves a temporary file behind

**Done** · *Source trace* · [`DragOutData.java:L87–100`](../core/src/main/java/dev/goldberry/render/backend/sdl3/dragout/DragOutData.java#L87-L100)

- **What this is:** An image is written to a temporary PNG for desktop targets that accept files.
- **Problem:** The file exists before the image supplier runs. If that supplier throws or the write fails, the catch returns the original offer before cleanup is registered.
- **Fix:** Get the bytes first and delete the partial file on write failure. Retain the existing fallback to image-only transfer.
- **If we skip it:** Repeated failed drags leave empty or incomplete files even after process exit.

#### 120. One failed arrival callback blocks other windows

**Done** · *Reproduced* · [`PictureArrivals.java:L32–36`](../core/src/main/java/dev/goldberry/image/scalable/PictureArrivals.java#L32-L36) · [`Registry.java:L118–126`](../core/src/main/java/dev/goldberry/css/image/Registry.java#L118-L126) · [`StyleImages.java:L66–71`](../core/src/main/java/dev/goldberry/css/image/StyleImages.java#L66-L71)

- **What this is:** The picture loader calls all registered listeners so that newly available images appear.
- **Problem:** I registered a throwing listener and then a counting listener. The counter stayed at zero, and the loader discards the future that would expose the failure.
- **Fix:** Catch and log individual callback failures as `ClipboardListeners.changed()` does. Verify the remaining listener still runs.
- **If we skip it:** A successfully loaded image may stay blank until another edit forces repaint.

#### 121. A failed action replacement removes the old action

**Done** · *Reproduced* · [`ActionRegistry.java:L93–98`](../core/src/main/java/dev/goldberry/bind/registry/ActionRegistry.java#L93-L98) · [`ActionRegistry.java:L127–131`](../core/src/main/java/dev/goldberry/bind/registry/ActionRegistry.java#L127-L131)

- **What this is:** The registry lets an action that accepts a value replace a plain action.
- **Problem:** I bound a plain action and attempted a valued rebind with a null handler. It threw as expected, but the registry was empty afterward.
- **Fix:** Check the new handler before removing the old one, as the other overload does. Assert the original binding survives rejection.
- **If we skip it:** An app that handles the configuration error can still lose its working command.

### Guide and API examples

#### 122. The dictionary saving example fails to compile

**Done** · *Reproduced* · [`forms.md:L491–498`](../book/src/components/forms.md#L491-L498) · [`PersonalDictionary.java:L21–25`](../core/src/main/java/dev/goldberry/text/spell/PersonalDictionary.java#L21-L25) · [`PersonalDictionary.java:L96–101`](../core/src/main/java/dev/goldberry/text/spell/PersonalDictionary.java#L96-L101)

- **What this is:** The guide and Java API show how to save a user's personal dictionary between runs.
- **Problem:** JDK 25 rejected the example because `Files.write` can throw a checked exception and the change listener is a `Runnable`. Declaring an exception on the enclosing method does not cover the callback.
- **Fix:** Handle the write failure inside the callback and show how the application reports it. Compile the example in a documentation test.
- **If we skip it:** Developers cannot use the persistence example as printed.

#### 123. The sample form lets an empty required name through

**Done** · *Source trace* · [`forms.md:L620–640`](../book/src/components/forms.md#L620-L640) · [`Field.java:L48–58`](../widgets/src/main/java/dev/goldberry/widgets/form/field/Field.java#L48-L58)

- **What this is:** The guide shows a form with a required Name field in Java and markup.
- **Problem:** Both examples leave the control unbound. The documented behavior and `FormTest.unboundIsLayoutOnly` make such a field layout-only even when marked required.
- **Fix:** Bind the displayed name and send changes to that value in both examples. Verify submission fails before the first edit.
- **If we skip it:** A developer copying the example gets a required marker without any validation.

#### 124. The dictionary documentation promises a case match it does not make

**Done** · *Reproduced* · [`PersonalDictionary.java:L27–29`](../core/src/main/java/dev/goldberry/text/spell/PersonalDictionary.java#L27-L29) · [`PersonalDictionary.java:L80–84`](../core/src/main/java/dev/goldberry/text/spell/PersonalDictionary.java#L80-L84)

- **What this is:** Applications can ask the personal dictionary directly whether it knows a spelling.
- **Problem:** After adding “Goldberry”, `contains("GOLDBERRY")` returned false. The class description promises this spelling, while the method checks the original and lowercase forms only.
- **Fix:** Document the exact and lowercase checks on the class. The field scanner already skips words in capitals.
- **If we skip it:** Programs using direct lookup can display different results from what the class description predicts.

## Nice to have

### Repeated work and code

#### 125. Graphics and compute shaders repeat the same file-loading loop

**Done** · *Source trace* · [`ShaderCode.java:L160–177`](../optional/gpu/src/main/java/dev/goldberry/gpu/ShaderCode.java#L160-L177) · [`ComputeCode.java:L82–99`](../optional/gpu/src/main/java/dev/goldberry/gpu/ComputeCode.java#L82-L99)

- **What this is:** Both shader loaders try each file extension, read its bytes and report missing or unreadable files.
- **Problem:** A change to how a missing or unreadable shader is reported must be made in both loops. Only the label and the builder receiving the bytes differ.
- **Fix:** Keep one package-local loader in `ShaderCode` and pass the label and `builder::code`. Exercise missing and unreadable resources through both entry points.
- **If we skip it:** The two public loading paths can drift when file handling changes.

#### 126. The log chart calculates the same label candidates repeatedly

**Done** · *Source trace* · [`LogTicks.java:L63–87`](../widgets/src/main/java/dev/goldberry/widgets/data/plot/LogTicks.java#L63-L87) · [`LogTicks.java:L91–101`](../widgets/src/main/java/dev/goldberry/widgets/data/plot/LogTicks.java#L91-L101) · [`LogTicks.java:L118–131`](../widgets/src/main/java/dev/goldberry/widgets/data/plot/LogTicks.java#L118-L131)

- **What this is:** The scale tries different sets of labels and keeps the one closest to the requested count.
- **Problem:** For a 1 to 100 range and five labels, the first set is generated by `powers` and again by `within`. The winning set is then generated once more.
- **Fix:** Build the first list with `within` and retain the best list while scoring. Drop the duplicate `powers` helper, saving roughly eight lines.
- **If we skip it:** Every render allocates and discards extra label lists.

#### 127. The model scan reopens the same class for each writer

**Done** · *Source trace* · [`WeaverMain.java:L148–158`](../native/weaver/src/main/java/dev/goldberry/weaver/WeaverMain.java#L148-L158) · [`WeaverMain.java:L185–194`](../native/weaver/src/main/java/dev/goldberry/weaver/WeaverMain.java#L185-L194)

- **What this is:** The weaver checks which compiled classes need access to the generated setters.
- **Problem:** If 50 different classes write to one model, the second pass reads and parses the same model file 50 extra times just to identify its enclosing class.
- **Fix:** Save each model’s enclosing class when collecting the model map. Use that value in the writer scan.
- **If we skip it:** Build time grows with the number of writers even when the models have not changed.

#### 128. Quoted KDL arguments are parsed twice

**Done** · *Source trace* · [`KdlParser.java:L197–221`](../core/src/main/java/dev/goldberry/kdl/KdlParser.java#L197-L221) · [`KdlParser.java:L239–249`](../core/src/main/java/dev/goldberry/kdl/KdlParser.java#L239-L249)

- **What this is:** The parser checks whether a quoted or raw string names a property or supplies a value.
- **Problem:** In `text "Hello"` it builds the string, rewinds the cursor, then builds the same string again. Escaped and long raw strings pay the full cost twice.
- **Fix:** When the token was quoted or raw and no `=` follows, return the parsed word as `KdlValue.Str`. Keep the rejection of unquoted values.
- **If we skip it:** Every markup load allocates extra strings for ordinary text nodes.

## Checks and scope

The starting tree was clean. The inventory at this revision contained 6,453 tracked files, including 4,599 Java files, 657 Markdown files and 15 GitHub workflows. Of the Java files, 2,998 were in main source sets and 1,549 in test source sets. The review mapped [20 Gradle projects](../settings.gradle) and the included build. It used CodeGraph to follow calls and checked the relevant tests, fixtures, guide, [dependency pins](../gradle/libs.versions.toml) and [build lanes](verification.md#ci-matrix).

| Flow | What the review followed |
|---|---|
| Application | Launch arguments, process lock, local socket, file or link selection, window dispatch, timers and cleanup |
| Input and forms | Markup, model fields, callbacks, validation, keyboard focus, menus, selection, list measurement and chart labels |
| Rendering | Stylesheet reload, image addresses and caches, background draws, desktop presentation, headless windows and clipboard |
| Documents and capture | Markdown byte positions, HTML tokens, spell checks, microphone buffers, camera frames and shutdown |
| Playback | HTTP byte ranges, WAV packets, seeking, subtitle selection and retained captions |
| Build and site | Asset download checks, generated model setters and widget catalogues, hosted archive collection, publication configuration, page generation and consent storage |

### Test results

Linux x64, Temurin 25.0.5.1+2, Gradle 9.9.3, Node 22.22.1. The final Gradle XML reports contain **15,791 passed, 156 skipped, 0 failed**. The table counts each suite once, using its last result. The site and book added **23 passed**. The license check matched 29 components.

| Gradle project | Passed | Skipped | Failed |
|---|---:|---:|---:|
| `tooling/build-logic` | 447 | 0 | 0 |
| `common` | 38 | 0 | 0 |
| `core` | 6,338 | 4 | 0 |
| `example` | 1,106 | 1 | 0 |
| `native/gradle-plugin` | 52 | 12 | 0 |
| `native/libgoldberry` | 826 | 45 | 0 |
| `native/weaver` | 110 | 0 | 0 |
| `optional/camera` | 52 | 0 | 0 |
| `optional/emoji` | 20 | 0 | 0 |
| `optional/gpu` | 276 | 0 | 0 |
| `optional/html` | 455 | 33 | 0 |
| `optional/math` | 35 | 0 | 0 |
| `optional/media` | 2,099 | 60 | 0 |
| `optional/mic` | 75 | 0 | 0 |
| `optional/plot` | 42 | 0 | 0 |
| `optional/spell` | 27 | 0 | 0 |
| `optional/vector` | 316 | 1 | 0 |
| `tooling/assets` | 90 | 0 | 0 |
| `widgets` | 3,387 | 0 | 0 |
| **Total** | **15,791** | **156** | **0** |

The first run reused five suites and failed two tests. The installed Vector library from 24 November predated the cubic subdivision fix. It produced a transparent centre pixel instead of blue. Media reported dav1d 1.5.4 where this revision requires 1.5.5. Both suites passed after rebuilding their libraries in isolated directories. Neither initial failure counts as a source defect. All five reused suites passed on a forced run.

The 156 skips include platform-specific desktop, tray, browser, capture, decoder, sanitizer and plugin integration cases. The ordinary GPU project tests are separate from the live hardware lane. A pass here covers the available tests on this host.

### Verification commands

The Java runs used a private Gradle home and the existing Linux core library. The first run used the installed Media and Vector directories under their modules. These commands show the final library locations and the same test selections. `work` is an ignored build directory.

```sh
export JAVA_HOME="$HOME/.sdkman/candidates/java/current"
work="$PWD/build/ponytail-audit"
export GRADLE_USER_HOME="$work/gradle"
corelib="$PWD/native/libgoldberry/build/native/linux-x64/install/lib/libgoldberry.so"
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$corelib" \
  -Pgoldberry.media.libdir="$PWD/optional/media/build/media-natives/linux-x64/install/lib" \
  -Pgoldberry.vector.libdir="$PWD/optional/vector/build/vector-natives/linux-x64/install/lib" \
  test :build-logic:test checkLicenses
./gradlew --offline --no-daemon --no-build-cache --max-workers=4 --continue \
  -Pgoldberry.skipNative=true -Dgoldberry.native.library="$corelib" \
  -Pgoldberry.media.libdir="$work/media/install/lib" \
  -Pgoldberry.vector.libdir="$work/vector/install/lib" \
  :optional:media:test :optional:vector:test
./gradlew --offline --no-daemon --no-build-cache --max-workers=3 --continue \
  -Pgoldberry.skipNative=true :common:test --rerun :optional:spell:test --rerun \
  :tooling:assets:test --rerun :native:weaver:test --rerun :build-logic:test --rerun
node --test "site/test/*.test.mjs" "book/test/*.test.mjs"
./gradlew --offline --no-daemon --no-build-cache --max-workers=3 -Pgoldberry.skipNative=true checkMarkdown :build-logic:test
```

For the two rebuilds, CMake used Ninja in Release mode with `GOLDBERRY_TARGET_ID=linux-x64`, Meson and a private install prefix. The source directories were `optional/vector/src/main/cmake` and `optional/media/src/main/cmake`. The builds used cached dependencies plus the pinned dav1d commit `6c7bee68`. The Vector build checked ThorVG `47658a80` and applied all three project patches. These were local builds only.

```sh
cmake --build "$work/vector" --target install
cmake --build "$work/media" --parallel 4 --target install
```

### Focused checks

- Temporary Java 25 programs used the compiled classes and test hosts. The chart check had a two-second hang guard. The loop bounds explain the hang. The guard is not a performance target.
- Process checks used temporary lock directories, a local Unix socket and a second JVM. The watcher check counted open descriptors in the test process. Clipboard, resize and focus checks used headless windows.
- Media checks used an in-memory HTTP client, short forward-only reads, fake devices and synthetic time. Markdown used the Linux native parser. Packaging checks used Python-generated TAR files and fresh classes before and after the build rewrote them.
- The consent checks used the repository’s Node test doubles. No analytics requests were sent. The graphics checks compared the Java calls with the linked SDL contracts. Operation counts illustrate work for specific inputs and do not predict frame times.
- The temporary probes are evidence for this audit. They are outside the tracked tree. Each finding gives the input or sequence to turn into a regression test. The report is the only change to repository content.

**Original verdict:** Protect note edits and unblock chart rendering first. Fix capture ownership and isolate each audio listener before relying on continuous recording.

**Lean: -28 lines, -0 dependencies possible.** This is a net estimate for sharing native extraction and shader loading and removing the duplicate chart tick helper. It excludes any lines needed for correctness fixes or tests.

**Not checked:** A line-by-line read of every source, fixture, historical decision, generated binding, native dependency or guide page. No hosted CI, publishing, native-image build, other operating systems or architectures, live GPU or physical device scenarios, external playback services, sanitizer runs or timing benchmarks. The review did not perform a full security assessment or test a deployed service.
