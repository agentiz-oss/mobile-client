# Porting brief: the Agentiz client onto Superizer

Temporary working document (deleted with `legacy/` when the port is done). Read it whole before
touching a file.

## What is going on

`/prj/agentiz/mobile-client` is the Agentiz mobile/desktop/web client (Kotlin Multiplatform, Compose
Multiplatform). It is being rebuilt the way **RestoApp touch** is built
(`/prj/layers-fw/cloud-panel/restoapp-touch/restoapp-mobile-admin`): a **host on Superizer** with an
adaptive shell (phone / tablet / desktop, light and dark theme), every screen drawn with
**Superizer's ui-kit**, the product split into **apps**.

The old UI was moved, unchanged, to `legacy/` — it is **the specification**. Every behaviour a
legacy screen has must exist after the port: every request, every button, every state (loading,
empty, error, stale), every piece of text, every edge case its comments describe. What changes is
the look and the structure, never the feature set. Read the comments in the legacy files: they
explain *why* a thing is the way it is, and most of those reasons still hold — carry the relevant
ones over (rewritten for the new code, in English, as the rest of the client).

```
legacy/commonMain/screens/*.kt      the old screens (package com.example.app.screens)
legacy/commonMain/components/*.kt   the old hand-made widgets (replaced by the kit)
legacy/commonMain/theme/AppTheme.kt the old tokens (replaced by Kit.colors / Kit.typography …)
legacy/commonMain/App.kt            the old root: navigation, polling of counters, push routing
legacy/commonMain/{DiffViewer,JsonViewer,MarkdownText}.kt
legacy/desktopTest/…                the old UI tests — port the ones about your files
```

## The new layout

```
shared/     :shared    data (AgentizApi, Dtos, Session, LocalStore), i18n (strings), format, markdown/diff/json
                       models, platform (file picker, haptics, clipboard), host/AgentizHost, ui/ primitives.
                       STABLE — owned by the lead. Do not edit unless your task says so.
screens/    :screens   the task and run screens and their blocks (package com.example.app.screens)
apps/inbox  apps/projects  apps/runs  apps/workers  apps/assistant     one Superizer app each
composeApp/            the host: sign-in, session, push, shell, settings screens
superizer/             a link to Superizer's sources (read-only for you)
```

Dependencies: an app → `:shared` (inbox and projects also → `:screens`). Never `superizer:host`,
never `:composeApp`, never another app.

## Read before drawing anything

Superizer's own documentation — it is short and it is the law here:

- `superizer/docs/12-ui-kit.md` — how a screen is built from the kit, which component for what.
- `superizer/docs/13-ui-guidelines.md` — what a finished screen is: window classes, templates
  T0–T7, the status dictionary, colour norm, type roles, rhythm, forms, the "never" list.
- `superizer/docs/03-app-guide.md` — how an app is written (manifest, config, setup, instance).
- The kit's source, for exact signatures:
  `superizer/ui-kit/src/commonMain/kotlin/cx/m42/superizer/kit/*.kt`.
- Real screens to imitate:
  `/prj/layers-fw/cloud-panel/restoapp-touch/restoapp-mobile-admin/render/src/commonMain/kotlin/cx/m42/restoapp/render/`
  (`Screens.kt`, `Components.kt`, `Parts.kt`) and `…/apps/assistant/…/AssistantScreen.kt`,
  `…/apps/system/`.

## The rules (the ones that get broken)

1. **Only the kit.** `cx.m42.superizer.kit.*` (`Text`, `Button`, `IconButton`, `Input`, `Field`,
   `Card`, `Panel`, `Page`, `Item`/`ItemGroup`/`SwitchItem`/`ChoiceItem`, `StatusBadge`, `Pill`,
   `Chip`, `LineTabs`, `Tabs`, `Notice`, `Alert`, `EmptyState`, `FactRow`, `Stat`, `Meter`, `Ring`,
   `Dialog`, `ConfirmDialog`, `SideSheet`, `Menu`, `Select`, `Skeleton`, `Terminal`, `ActionBar`,
   `AppSections`, `DataTable`, `Grid`…) and `compose.foundation`. No Material, no compose-unstyled
   (it is gone from the build), nothing from `cx.m42.superizer.ui.components` (deprecated).
   Import kit names one by one (no `kit.*` star import next to another star import).
2. **Icons are Lucide**: `import com.composables.icons.lucide.Lucide` + one import per icon, drawn
   with the kit's `Icon(...)` / `IconButton(...)`. The old hand-drawn Octicons are gone. No emoji.
3. **No invented colours, sizes or fonts.** `Kit.colors.*`, `Kit.palette.*`, `Kit.spacing.*`,
   `Kit.shapes.*`, `Kit.typography.*`, `Kit.textStyles.*`, and `Tone` (`color()`, `textColor()`,
   `softColor()`). No `Color(0xFF…)`. The app must look right in the dark theme and in every accent.
   A status is `StatusBadge(label, tone)` — use `statusTone()` / `RunStatusBadge` / `TaskStatusBadge`
   from `:shared` (`ui/Statuses.kt`); never a raw constant on screen.
4. **A screen is a kit `Page`** (`Page(PageWidth.Default) { … }` — it sets gutters, max width,
   rhythm and is the one vertical scroller) that starts with `ScreenHeader(title, …)` from
   `:shared` (the kit's `PageHeader` with the stack's crumbs). Long, lazily built lists may use a
   `LazyColumn` instead of `Page(scroll = true)` — then `Page(scroll = false)` around it, or keep
   the same gutters by hand; never a `LazyColumn` inside a scrolling column.
5. **Adaptive, by window class only.** Read `LocalWindowClass.current` / `byWindow(compact, medium,
   expanded)`; never measure widths, never ask the platform. Phone: rows; tablet/desktop: use the
   width (`Grid`, a `DataTable` instead of rows where a table is the honest form, main + side rail
   on a record). A phone layout stretched over 1400 dp is a defect.
6. **No top bar, no drawer, no own back button.** The host draws the frame. Back inside an app is
   the frame stack (below). Dialogs/sheets/menus are the kit's.
7. **Strings.** Every text the app writes comes from `com.example.app.i18n.strings` (shared,
   three languages, compiler-checked). The legacy screens' texts are all there already — reuse the
   same entries. If you genuinely need a new one, do **not** edit the shared tables (several
   agents would collide): put a small `private interface XWords` with `Ru`/`En`/`Es` objects in
   your own file and pick by `AppLocale.lang`. What the *server* writes (an inbox row's badge and
   facts, an activity label, a run summary) is shown as it comes — never translated client-side.
8. **Test tags**: every node a test touches gets `Modifier.testTag("<area>:<element>")`
   (`inbox:row-<id>`, `task:run`, `run:log`). Tests assert on tags, not on text.
9. **Formatters** are in `com.example.app.format` (`formatTimestamp`, `formatDuration`,
   `formatWaiting`, `formatTokens`, …) — one of each; do not write a second.
10. Keep each legacy function's **name and parameters** when you port it (minus `menu`,
    `onOpenSettings`, `onOpenProfile`, which were the old scaffold's and are gone) — other agents
    are coding against those names right now.
11. Kotlin style of this repo: comments explain *why* (constraints, incidents, invariants), in
    English; no decorative comments. No new dependencies.

## Primitives you are given (`:shared`, read the files — they are short)

`shared/src/commonMain/kotlin/com/example/app/`:

- `host/AgentizHost.kt` — the host's service: `session: StateFlow<Session>`, `summary`,
  `activeRuns`, `refreshSummary()`, `updateSession()`, `unauthorized()`, `openNotifications()`.
  In an app: `runtime.require(AgentizHost.Key)`; in a composable: `LocalAgentizHost.current`.
- `ui/Frames.kt` — `Frame(kind, args, title)`, `Frames.task(…)`, `Frames.run(…)`, `FrameNav`
  (`open`, `back`, `backTo`, `find`, `retitle`), `LocalFrameNav`, `LocalFrameActive` (false while
  another frame covers this one — **gate every polling loop on it**), `StackInstance` (the base of
  an app's instance: stack, chrome, snapshot, back handling), `FrameScreens.register(kind) { scope -> … }`,
  `ScreenHeader(title, description, leading, badge, meta, actions)`.
- `ui/Feedback.kt` — `rememberApi(session)`, `rememberErrorText()` (maps a Throwable to the text
  to show **and reports a 401 to the host** — use it for every failed request), `CenterMessage`,
  `RetryState`, `StaleNotice`, `SkeletonRows`.
- `ui/PullToRefresh.kt` — `PullToRefresh(refreshing, onRefresh, modifier, enabled) { … }`.
- `ui/SwipeActions.kt` — `SwipeableRow(start, end) { … }`, `SwipeAction(label, tone, icon, onAction)`.
- `ui/Statuses.kt` — `ACTIVE_RUN_STATES`, `statusTone`, `runStatusPresentation`, `RunStatusBadge`,
  `TaskStatusBadge`, `StatusIcon`, `StatusLine`, `MetaChip(text, icon)`, `Fact`, `FactGrid`.
- `platform/` — `rememberFilePicker`, `PickedFile`, `rememberClipboardWriter()`, `hapticActionComplete()`.
- `markdown/Markdown.kt` — `parseMarkdown`, `markdownInline(text, MarkdownColors(codeBackground, link))`.

Loading rule (guidelines §2.5): first frame = what is cached (`LocalStore`) or a `Skeleton` in the
shape of what is coming — never a blank screen or a full-screen spinner; a failed refresh keeps the
data and says so in one line (`StaleNotice`); lists refresh by pull and by their existing polling.

## Building

Other agents are working in other modules at the same time, in the same checkout.

```bash
cd /prj/agentiz/mobile-client
./gradlew :<your module>:compileKotlinDesktop --console=plain -q      # e.g. :apps:runs, :screens
./gradlew :<your module>:desktopTest --console=plain -q
```

- Compile **only your module** (never `build`, never `assemble`, never another module's tasks).
- A compile error in a file you do not own (another agent is mid-edit) is not yours to fix: wait a
  minute and retry, and if it persists, say so in your report. Errors in *your* files must be zero.
- Gradle may wait on a lock held by another agent's build — that is expected, let it wait.
- Do not run `git add/commit/stash/checkout/restore`. Do not edit files outside the ones your task
  names. Do not touch `legacy/` (read only).

## Done means

- Your module compiles for desktop with no error in your files; your tests pass.
- Every behaviour of the legacy files you were given is present (go through them function by
  function at the end and check).
- `grep -n "Color(0x\|composeunstyled\|AppTheme\.\|ui\.components" <your files>` finds nothing.
- Your final report (plain text, concise): the files you wrote; a **parity table** — legacy
  feature → where it lives now; anything you could **not** carry over and why; anything you need
  from another module that is missing; the public signatures other code should call.
