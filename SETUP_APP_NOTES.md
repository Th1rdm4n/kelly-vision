# Kelly Vision Setup — the Windows companion app

**File:** `Kelly-Vision-Setup.exe` (6.4 MB, single file, no installer, unsigned —
Windows SmartScreen may warn the first time; choose "More info → Run anyway").
**Source:** `setup-app/` in this project (Go + one embedded HTML page — the same
recipe as the AD5X Profile Maker).

## What it does

Double-click the exe and it opens in your web browser (a small black window
stays open behind it — that's the app; close that window to quit). Four steps,
top to bottom:

1. **Your Service** — your Xtream host, username, and password (or a plain M3U
   playlist link instead). **Load My Channels** downloads your playlist and
   lists every category and channel it finds.
2. **Kelly's List** — tick the categories Kelly sees, drag them into order with
   the ▲▼ buttons, click a category to see its channels. There you can hide
   individual channels and type a special channel number (locals like 2, 4, 11).
   Every other channel numbers itself automatically, in list order — the app
   shows the number each channel will get.
3. **The 24/7 List** — a second, separate checklist. Tick as many categories as
   you like; the TV merges them into the one 24/7 guide, in your order, with
   duplicates shown once.
4. **Your TVs** — every TV you've paired, by name and address. Send the setup
   to one TV or to all of them at once. The summary bar at the top always shows
   "Kelly's list: N categories, M channels • 24/7: P categories, Q channels".

Everything auto-saves as you work — close the app and reopen it, and your
service, both lists, number choices, and TVs are all still there.

## Pairing a TV, step by step

1. On the TV, open Kelly Vision. (On a brand-new install it opens on the setup
   screen by itself.)
2. **Long-press the ⓘ (Info) button** on the TV remote — the setup screen
   appears, showing the TV's **address** (like `192.168.1.50`) and a **6-number
   code**. (Long-pressing the TV-icon Guide button works on some TVs too.)
3. In the app, step 4: type the TV's name and address, type the code, and click
   **Add TV & Send Setup**.
4. The TV says **"Setup received!"** and loads Kelly's guide. Done — the TV
   remembers the setup from then on.
5. Later changes: edit the lists, then click **Send Setup** next to that TV
   (or **Send Setup to ALL TVs**). Each TV needs its current code typed in —
   the code changes every time the setup screen opens, so glance at the TV
   first. Sending a new setup replaces the old one completely.

The app checks each TV is really Kelly Vision before sending (it asks the TV
on port 8848), and every send reports its own plain-word result under that TV.

## Where your settings live — and about the password

Settings are saved in **`Kelly-Vision-Setup-settings.json`, in the same folder
as the exe**. Move the folder and the settings move with it; delete that file
and the app starts fresh.

That file contains your Xtream password in plain text — it has to, so the app
can hand it to your TVs. It exists **only in that file on your PC**, and the
password is sent **only to your TVs (on your home network) and to your
service** when loading the channel list. It never goes anywhere else. Keep the
folder somewhere private, like your other documents — not on a shared drive.

## What was verified vs. what your first run confirms

Verified here, before delivery:

- The exe is a real Windows program (`PE32+ executable (console) x86-64, for
  MS Windows`).
- The playlist reader was tested against a sample Xtream-style playlist:
  categories, channel names, logos, stream ids, and the "no tvg-id" fallback
  key all parse the way the TV expects.
- The setup file the app generates was checked field-by-field against the TV
  app's `CONFIG.md` contract (version, service block, category order, hidden
  channels, number overrides as text, 24/7 list) — including the rule that
  number overrides for channels no longer in the playlist are left out.
- The send path was tested against a stand-in "TV" on this machine, over the
  real port 8848: right code (typed with the space, the way the TV shows it)
  is accepted with exactly the envelope the TV expects; a wrong code and a
  missing TV each come back with the plain-word message you'll see in the app.
- The whole app was also run end-to-end here (state saving, channel loading
  from a local playlist, config generation, settings file written).

**Not** verified here, because this machine can't run a Windows screen:

- The first double-click on the EliteDesk: that the browser opens and the
  page looks right (same recipe as Profile Maker, which already runs there).
- Loading your *real* playlist (needs your login — it never leaves your PC)
  and the first real send to the game room TV.

If anything misbehaves on the first run, the black window behind the browser
shows the address the app is running at and where your settings file is.

## Rebuilding (for Muse)

```
cd setup-app
GOOS=windows GOARCH=amd64 CGO_ENABLED=0 ~/workspace/tools/go/bin/go build \
  -ldflags="-s -w" -o ../Kelly-Vision-Setup.exe .
~/workspace/tools/go/bin/go test ./...   # parser, config contract, mock-TV push
```

## Setup app fix — live channels only (Dec 28, 2026)

**The problem:** an Xtream playlist mixes three different things — live TV
channels, movies, and TV-show episodes. The first version of this app
downloaded the whole playlist at once (the service's `get.php` address), so
the category and channel lists filled up with movies and episodes and
Matthew's live channels were buried in them.

**The fix, Xtream services:** the app no longer downloads the combined
playlist. It now asks the service's `player_api` for live TV only —
`get_live_categories` and `get_live_streams`. Movies and shows live behind
different questions (`get_vod_streams`, `get_series`) that the app never
asks, so they can't get in. Each channel's number, picture, and guide id
come from those answers, and its stream address is built the same way the
playlist itself writes it. The setup file sent to the TV is unchanged —
same format, same fields (checked field-by-field against `CONFIG.md` in
the tests, from API-shaped data as well as playlist-shaped data).

**The fix, playlist links (M3U):** a pasted playlist link can still mix
everything together, so the app now leaves out any entry whose address
points at a movie or an episode: an address containing `/movie/` or
`/series/`, or one ending in a movie-file ending (`.mp4`, `.mkv`, `.avi`,
`.mov`, `.mpg`). Live addresses (`.ts`, `.m3u8`, or no ending) stay.

**What you'll see:** after **Load My Channels**, the green status line now
says exactly what happened, in plain words:

- Xtream: "Loaded N live channels in M categories."
- Playlist link: "Loaded N channels in M categories — left out X movies
  and shows." (The "left out" part only appears when something was
  actually left out.)

If a playlist link turns out to hold *only* movies and shows, the app says
so and asks you to check the link, instead of showing an empty list.

Nothing else changed: both list builders, channel numbers, your TVs,
pairing, and your saved setup all work exactly as before, and a setup
saved by the older version still loads. (One thing to know: if your saved
list still shows movie categories from an earlier load, just press **Load
My Channels** again — the list is rebuilt live-only, and any ticked
categories that no longer exist simply drop out of the setup sent to the
TV.)

Verified for this fix: unit tests for the player_api answers (including
panels that send ids as numbers instead of text, a channel with no
picture, and one with no guide id), a config built from API-shaped data
checked against the contract, the playlist filter against a playlist
mixing live channels with `/movie/`, `/series/`, and `.mp4` entries, and a
full end-to-end run here — a local stand-in service answering the
player_api, the app loading from it, building the setup, and sending it
to a stand-in TV on the real port 8848. Still to confirm on the first real
run, as before: loading Matthew's actual service and sending to the game
room TV.

## List builder rework — pick channels, drag to order (Dec 28, 2026)

This section supersedes the step-2 description above. Matthew's verdict
on the first builder: whole categories were too coarse (no way to choose
individual channels out of a category), and stepping channels and
categories one ▲▼ click at a time was miserable. Step 2 is now a
two-window picker:

- **Left — "All Channels" (the sources).** A category dropdown shows one
  category's channels at a time ("All categories" is also there), and a
  search box filters by channel name, within the chosen category or
  across all of them. Every channel row has a checkbox; ticked means
  it's in Kelly's list. An **"Add all in this category"** button ticks a
  whole category at once (with a search typed, it becomes "Add all
  matching"). Because a category can hold thousands of channels, the
  list never renders more than 300 rows at once — a note under the list
  says how many there are and asks for a search to narrow it down.
  Ticking and unticking is remembered by each channel's stream id, so
  the right boxes stay ticked however the list is filtered.
- **Right — "Kelly's List" (the custom list).** The picked channels, in
  order. Each row shows its number, the channel name, and the category
  it came from in small text, plus a ✕ to take it back out (unticking it
  on the left does the same). **To reorder, drag a row by its ⋮⋮
  handle** — a gold line shows where it will land. There are no ▲▼
  buttons anymore, here or in the 24/7 list (step 3's categories drag
  the same way).
- **Numbers are just positions now: 1, 2, 3, …** The old "special
  number" boxes are gone. Kelly's channel numbers are exactly her
  list's order — move a channel, its number moves with it. (What the TV
  receives is unchanged in shape: the app still sends the categories
  her channels came from, hides everything she didn't pick, and writes
  each channel's number as its position, so the guide on the TV matches
  this list.)
- **A Save button** sits at the right of the yellow summary bar. The app
  still auto-saves every change as a safety net, but the button is the
  explicit control: click it and it writes the setup file and answers
  **"Saved ✓"** with the time, right next to the button.

**Your old setup carries over.** A settings file from the earlier
builder (categories ticked, some channels hidden, special numbers typed)
is converted the first time the new app opens it: Kelly's list becomes
the channels of the ticked categories — in category order, then
playlist order — with the hidden ones left out. Special numbers are
dropped, since numbers are positions now. The 24/7 list, your TVs, and
your service login are untouched. If a channel later disappears from
your playlist, it quietly drops out of Kelly's list on the next load.

Verified for this rework: config generation from a hand-arranged picked
list (category order and positional numbers checked against
`CONFIG.md`, including an interleaved list picked from two categories),
the old-settings conversion (a first-builder settings file loaded and
checked pick by pick, then saved and reloaded), every earlier test
(playlist parsing, live-only loading, the send path), a clean
`go vet`, the exe confirmed as a real Windows program (PE32+ x86-64),
and an end-to-end run here — the app serving the new page, converting an
old settings file over its own API, building the matching setup, and
sending a picked-list setup to a stand-in TV on the real port 8848.
Still to confirm at the PC, as before: the drag feel in the real
browser (standard HTML5 drag-and-drop with a mouse) and the first send
to the game room TV.

## Fix — a 24/7-only setup can be sent (Dec 28, 2026)

Matthew's report from live testing: he added channels to the 24/7
list only, pressed Send, and the app refused — it insisted something
be added to Kelly's list first. A 24/7-only setup is a complete,
legitimate setup, so the rule changed:

- **Send is allowed when either list has something in it** — at
  least one channel picked for Kelly's list, **or** at least one
  24/7 category ticked. The check lives in `BuildConfig`, which is
  the one gate every send (and the config preview) passes through;
  there was no second check hiding in the page or the summary counts.
- **Only a setup with both lists empty is blocked**, and it now says
  so plainly: *"Nothing to send yet — add channels to Kelly's list
  or tick a category in the 24/7 list."*
- A 24/7-only config is exactly the contract shape with the main
  side empty: `main_categories` is present as an empty list,
  `guide247_categories` carries the ticked categories, and the
  `hidden` / `channel_numbers` blocks are left out entirely (they
  only mean anything when main channels are picked).

Covered by new tests: a 24/7-only state passes validation and builds
that contract config, the both-empty state is blocked with the exact
message above, and the mock-TV push smoke was re-run with a
24/7-only config (the stand-in TV received the empty-main envelope
and answered OK). All earlier tests still pass and `go vet` is
clean. New exe: 6,483,968 bytes, SHA-256
`f735e908aa8767afc05e6de7b0429d9d419017e4efda82574c53bce9bbb8b5f9`.

## Fix pass — lost-reply sends, the visible 24/7 list, source sort (Dec 28, 2026)

Three things from Matthew's live testing, one pass.

### 1. "The TV stopped answering while the setup was being sent"

His photo: a send to the Bedroom TV, code freshly typed, ending in
the red *stopped answering* message. The TV was fine — the bug was
in the TV's pairing listener, and it is a good one:

- **Root cause (TV side).** The listener read the POST body as
  *decoded characters*, filling a `char[]` sized by the
  Content-Length header — which counts **bytes**. For pure ASCII
  those are the same number, but Matthew's real config is full of
  non-ASCII characters (an emoji in a category name — 🎯, 🔞 — is
  4 bytes but 2 chars; accented letters differ too). The character
  count therefore came up short of the byte count, the read blocked
  waiting for characters that would never arrive, and after the
  socket's 10-second timeout the listener closed the connection
  **without sending any reply**. The PC quite reasonably reported
  that the TV stopped answering. The config never even got parsed.
  Every test fixture here is pure ASCII, which is why it hid.
- **TV fix (v0.1.7).** The request is now read as raw bytes —
  headers byte-wise, then exactly Content-Length bytes — and decoded
  as UTF-8 afterwards, so any characters survive. Also, the success
  reply is now written and flushed **before** the config is handed
  to the app to save and load, so applying a setup can never tear
  down the connection the reply is travelling on.
- **PC fix — ask the TV before declaring failure.** Every send now
  carries a `send_id` tag. The TV remembers the last tag it accepted
  and reports it in `/ping` (new fields `config_applied` and
  `last_send_id`). If the POST connection drops before the reply
  arrives, the app re-pings for a few seconds: if the TV names the
  tag it just sent, the send **succeeded** and the app says so —
  *"Sent — the TV confirmed it has the setup"* — instead of the
  failure message. If the TV can't confirm (or never answers), the
  original stopped-answering message stays; it's still the truth
  for a TV that's genuinely off or on the wrong screen. The
  protocol addition is documented in `CONFIG.md`.

Covered by new tests: a stand-in TV that accepts the config and then
drops the connection (push reports a confirmed success, and the
envelope's `send_id` matches what the TV recorded), a stand-in that
drops the connection and took nothing (the genuine failure message
survives), and a slow-but-answering TV (a plain success, not a
confirmation case). All earlier tests still pass; `go vet` is clean.

### 2. "Where is the 24/7 custom list? When you check things?"

Fair point — section 3 showed only category checkboxes and a count
in the summary bar, so there was no way to *see* what the ticks add
up to. Section 3 now has a **"What Kelly will see"** panel under the
categories: the actual merged 24/7 channels, in the TV's merge order
(ticked categories in order, duplicates shown once), each with its
source category, under a live count — *"24/7 list: N channels from
M categories."* It refreshes the moment a category is ticked,
unticked, or dragged. It's a read-only view (building the 24/7 list
stays category-based, by design), and like the source pane it
renders at most 300 rows with a note when the merge is bigger. The
summary bar now counts from the same merge, so the two can never
disagree.

### 3. Alphabetical sort for the source pane

The left (source) pane in step 2 has a **Sort** toggle:
**Playlist order ⇄ A–Z**. It is display-only — it changes how
source channels are listed (single category, search results, and
All-categories views alike) and nothing else. Kelly's list order,
her channel numbers, and the 24/7 order are untouched, and the
"Add all" button still walks playlist order, so a bulk add can't
smuggle the alphabet into Kelly's numbering. The choice is
remembered in the settings file (`source_sort`) between runs.

New exe: 6,491,136 bytes, SHA-256
`7043f54d390585ed2dcf0cc3c9bfb305c4bdfde8ab40aaaef09783dff0a2733f`.
New TV APK (v0.1.7) goes with it — the send fix needs both sides.
The new app still talks to an older TV exactly as before (the
confirmation step just finds no `last_send_id` to match), but a TV
still on v0.1.6 keeps the byte/character bug, so update the TVs to
v0.1.7 for the fix itself.

## Unified list builder — both lists, one pattern (Dec 28, 2026)

Matthew's feedback on the previous pass: the two list builders
worked differently, the 24/7 categories couldn't be opened up to
see (and pick) their individual channels, and the A–Z sort only
sorted channels — the categories themselves stayed in playlist
order. Steps 2 and 3 are now the **same builder**, twice:

- **Left — "All Channels" (the sources).** Every category is an
  expandable row: a ▸/▾ chevron, the category name, its channel
  count (plus how many are already in the list), and an **Add all**
  button that takes the whole category in one click. Opening a
  category shows its channels inline, each with a checkbox —
  ticked means it's in the built list, and unticking removes just
  that channel. A search box filters across category names *and*
  channel names (a category whose name matches shows all its
  channels; otherwise only its matching channels show, already
  opened). At most 300 channel rows are ever drawn at once, with a
  note saying how many there are — a category can hold thousands.
- **Sort — Playlist order ⇄ A–Z, per section.** The toggle now
  sorts the **categories** as well as the channels inside them.
  It is still display-only: it never reorders the built list on
  the right, and **Add all** always walks the category in playlist
  order, so the alphabet can't leak into Kelly's numbering. Each
  section remembers its own choice (`source_sort` /
  `guide247_sort` in the settings file).
- **Right — the built list.** Identical mechanics in both
  sections: positional numbers, drag the ⋮⋮ handle to reorder, ✕
  to take a channel out, and a live count. The read-only "What
  Kelly will see" panel is gone — the 24/7 right pane *is* the
  list now.

**The 24/7 list is a picked list now, under the hood.** It used to
be whole ticked categories that the app merged for display. It is
now an explicit ordered channel list (`guide247_picks` in the
settings file), built and stored exactly like Kelly's picks, with
one difference in identity: a 24/7 entry is its channel *key*, so
a channel that appears in two categories can only be picked once
— first pick wins, which is the TV's own merge rule. What goes to
the TV is unchanged in shape: the picks compile to
`guide247_categories` (their categories, in the order they first
appear in the list) plus a `hidden` entry with the unpicked
complement for any category that belongs only to the 24/7 list —
the same compile Kelly's picks already used. One guard: a category
that is in *both* lists keeps Kelly's complement in `hidden`, so
removing a channel from the 24/7 list can never hide a channel
Kelly's list picked. (Within a category, the TV still orders
channels by playlist order; the built list's category order is
what carries over, same as Kelly's list.)

**Your old 24/7 setup carries over.** A settings file with ticked
24/7 categories converts the first time the new app opens it: the
built list becomes the merged channels of the ticked categories —
in their saved order, playlist order within, duplicates shown
once. The ticked setup and the converted setup send the identical
config (checked in the tests and in a live run of the app: same
`guide247_categories`, no new `hidden` entries). Kelly's picks,
your TVs, your service login, and both sort choices are untouched
by the conversion, and if the channels haven't been loaded yet the
conversion simply waits until they are.

One wording change that comes with it: with both lists empty, Send
now says *"Nothing to send yet — add channels to Kelly's list or
to the 24/7 list."*

Verified for this rework: new Go tests for the 24/7 pick compile
(first-appearance category order, the unpicked-complement `hidden`,
duplicate keys dropped, the both-lists guard above), the
ticked-to-picks migration (including a channel key shared by two
ticked categories, and the waits-for-channels case), and the whole
earlier suite — parsing, live-only loading, config contract,
settings roundtrip (24/7 picks and both sort choices included),
the mock-TV sends, and the end-to-end smoke — 25 tests, all
passing, `go vet` clean. The page's script passes a node syntax
check, and the built app was run live here: an old-shape settings
file went in, the migrated 24/7 picks and the compiled config came
out over its own API, and a per-channel removal landed in `hidden`
exactly as designed. The exe is a real Windows program (PE32+
x86-64). Still to confirm at the PC, as ever: the feel of the
expand/drag interactions in the real browser.

New exe: 6,496,256 bytes, SHA-256
`c5bf6493a043e459ff7419f6dadb3f34a66295368b9fdfd7507f08cbb9ad9385`.

## Companion fix — `guide247_numbers` (Dec 28, 2026)

The unified builder made the 24/7 list an explicit pick list, but
the TV merged its 24/7 guide from the categories alone: it never
applied `hidden` there (a channel removed from the middle of a
24/7 category still showed), and it kept playlist order within
the merge (the drag order never arrived). The config now carries
one more field, documented in CONFIG.md: **`guide247_numbers`** —
every 24/7 pick's channel key mapped to its 1-based position in
the built list, the exact analogue of `channel_numbers` for
Kelly's list. It's emitted whenever there are 24/7 picks and
omitted when there are none, so older TVs see nothing new. TV
v0.1.9 reads it: `hidden` applies to the 24/7 categories (a pick's
number wins over `hidden` — in a shared category `hidden` holds
the main list's complement, which can name a 24/7 pick), and the
merged guide is ordered by the numbers. Three new Go tests pin
the compile (pick order across interleaved categories, the
shared-category case, omission when empty); the full suite is
28 tests, all passing, `go vet` clean.

New exe: 6,496,768 bytes, SHA-256
`b0c9891fe3c247f965001dfeb50b419baff3fb4508ada3f9319e9da9bf648133`.

## Clear all on the 24/7 list (Dec 28, 2026)

The 24/7 pane's built list has a **Clear all** button in its
header, next to the channel count (Kelly's List pane does not —
it wasn't asked for there). One click doesn't clear: the first
click arms the button, turning it red and asking "Sure — clear
N channels?"; a second click while armed empties the whole 24/7
pick list through the normal change path — settings save, source
checkboxes un-tick in place, the summary bar updates. The arm
lasts about 4 seconds and cancels on any other interaction
(typing in the search box, flipping the sort, changing any pick,
or clicking anywhere else on the page), so an accidental click
can't wipe a built list. The button is disabled while the list
is empty. A new Go test pins the end state: a cleared list
survives the settings save/load roundtrip and compiles to a
config with no `guide247_categories` or `guide247_numbers` at
all, Kelly's list untouched. Full suite: 29 tests, all passing,
`go vet` clean; the page's script passes a node syntax check,
and a live run of the built app confirmed the button is served
wired to the 24/7 builder only.

New exe: 6,498,816 bytes, SHA-256
`085408964c57f57a07edb77d72553c881f901977d3d5734d5ea581b5b9f76aec`.

## 24/7 list order — A–Z by default (Dec 28, 2026)

Matthew asked for the 24/7 custom list to default to alphabetical.
The 24/7 built list now has an **order mode** (Kelly's list is
untouched — it stays his order, always):

- **A–Z mode (the default).** The list keeps itself alphabetical
  by channel name, case-insensitive (channels with equal names
  keep their relative order). *Every* change re-sorts: ticking a
  channel, Add all, a ✕, Clear all — new channels simply file
  themselves in. There are no drag handles in this mode (dragging
  a list that sorts itself would be meaningless), and the pane
  header says so plainly: **"Order: A–Z"**, next to a **Use my
  order** button. The default applies to every settings file —
  new ones, and existing ones written before the mode existed:
  the first time this build opens your setup, your 24/7 list is
  sorted A–Z once and stays that way. A list converted from the
  old ticked categories is sorted too.
- **My-order mode.** Pressing **Use my order** hands the list
  over: picks append and the ⋮⋮ drag handles come back, exactly
  like Kelly's list. The header then reads **"Order: mine"**,
  with a **Sort A–Z** button — one press sorts the list once
  *and* switches back to A–Z mode. Switching is the only way the
  mode ever changes; nothing flips it silently.
- The mode is remembered in the settings file
  (`guide247_order_mode`: `"az"` or `"mine"` — named to steer
  clear of the old `guide247_order` tick list). The app enforces
  the sort itself on every load and every save, so the list on
  disk, the list on screen, and the `guide247_numbers` sent to
  the TV always agree: the numbers are simply positions in
  whatever the list's current order is. The summary bar counts
  and the Clear all arm/cancel behavior work the same in both
  modes.

Verified: three new Go tests — a settings file with an unsorted
24/7 list and no mode field loads sorted (mixed-case names and a
same-name tie included) and compiles `guide247_numbers` in
alphabetical positions; "mine" mode preserves a hand-arranged
order through load and a save/load roundtrip, numbers following
his order; and a ticked-categories file migrates *and* sorts
under the default (the older migration test now pins its file
to "mine" mode, so migration semantics stay pinned in merge
order). Full suite: 32 tests, all passing, `go vet` and `gofmt`
clean. The page's script passes a node syntax check, and a live
run of the built app confirmed the whole loop: a seeded settings
file with unsorted picks and no mode came back over the app's
own API as mode `"az"` with the picks in A–Z order and the
compiled numbers to match, and the served page carries the new
order header. Still to confirm at the PC, as ever: the feel of
the switch in the real browser.

New exe: 6,517,248 bytes, SHA-256
`1ec869a773315844a01b7d41774476c9f84e6e3bb32520fdea9f20dae8c8d211`.

## "Show all" for big categories (Dec 28, 2026)

Matthew: "The 247 categories seems list they dont show the entire
list." Right — the source builder rendered at most 300 channel
rows *in total* across every expanded category (one shared
budget, first come first served) and ended with a dead-end note
("Showing the first N of M — type in the search box"). With
categories running to thousands of channels, most of a category
was simply unreachable.

The cap is now per category and is a door, not a wall:

- Each expanded category renders its first 300 rows, then a
  **Show all N channels** button — N is that category's row
  count *after* any search filter, so mid-search the button
  counts the matches. Clicking renders the rest of the category
  in place; the button becomes **Show fewer**, which folds the
  category back to 300. Collapsing and re-opening a category
  also resets it to the capped view.
- Rows are built as one HTML string per category (a 5,000-row
  category renders in one insert, not 5,000 DOM appends), and
  checkbox changes run through one delegated listener per
  category box instead of one listener per row — the box
  survives row rebuilds, and each checkbox carries the index of
  its channel in the rendered list.
- Nothing else moved: checkbox states, the "N in list" counts,
  Add all (still walks the full catalog in playlist order,
  never the rendered rows), search, and both built-list order
  modes behave exactly as before. The fix is in the shared
  builder, so Kelly's pane gets it too — the 24/7 side is just
  where it bit.

Verified: full Go suite green (`go vet` clean), the page's
script passes a node syntax check, and a jsdom smoke against
the real page with a seeded 5,000-channel category passed all
15 checks — 300 rows + "Show all 5000 channels" on expand,
5,000 rows on click, "Show fewer" back to 300, collapse/
re-expand resets to the cap, a tick still saves a pick through
the delegated listener, a search matching 1,000 channels labels
the button "Show all 1000 channels" and renders all 1,000,
the 24/7 pane behaves identically, and a 5-channel category
renders fully with no button. A live run of the built app
confirmed the served page carries the new code. Still to
confirm at the PC, as ever: the feel of a fully expanded
5,000-row category in the real browser.

New exe: 6,519,296 bytes, SHA-256
`e2d89b466f5911b35ce25e2d0d5cb0d19b2d12131fd48593e30cafea3aefb1da`.
