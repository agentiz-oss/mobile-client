# Brief for UI mockups (images, not code)

Product: Agentiz — a mobile/desktop client for a team of AI agents. Tasks, runs, and decisions that wait
for a person (approve work, answer an agent's question, review a diff). UI language of the mockups: Russian.

Design source of truth: design/01-inventory-and-ia.md (read it). Visual language: the current app
(attached screenshots) — clean, light surfaces, blue accent, rounded cards, status pills, Lucide-style line icons,
Inter-like font. Keep that look but make it feel new and polished, like a modern product (Linear / GitHub Mobile / Vercel).

Key rule: a PROJECT SWITCHER at the top of every screen. Everything below follows the selected project.
First entry "Все проекты". Each project row shows a name, a status dot and a "needs you" counter.
Phone: a compact header (project name + chevron on the left, avatar on the right) and a bottom tab bar:
Обзор · Входящие · Задачи · Запуски · Ещё. Desktop: left sidebar with the project switcher at its top,
the same four sections, a "Ещё" block (Воркеры, Ассистент, Уведомления, Настройки) at the bottom, account row last.

Use realistic Russian content (projects: smm-agent, restoapp, lyapka-rf; tasks like "Договор пока не делаем,
юридические проверки — только минимальные"; run statuses: выполняется, успешно, ошибка, на проверке).

Output: PNG files only, saved to the given paths, phone 390x844 and desktop 1440x900 canvas.
No code, no explanations in the image, no device frames, no watermark.

## Hard requirements (a first attempt failed these)
- This is a REDESIGN, not a copy of the attached screenshots. Use them only for content and brand colour.
  Make the layout better: clear hierarchy, one primary "needs you" focus, generous spacing, tasteful depth.
- Content must be CONSISTENT with the selected project. Project smm-agent selected => every row,
  task and run belongs to smm-agent. Never show rows of another project (except on "Все проекты").
- Workers/subscriptions are NOT project data: never on Обзор, Входящие, Задачи, Запуски. They live under "Ещё".
- The project name is always visible in the header (phone) / sidebar switcher (desktop).
- Save the image at the generator's FULL native resolution (do NOT downscale or resize). Just copy the
  generated file from $CODEX_HOME/generated_images to the requested path.
- Light theme unless told otherwise. Russian UI text, no typos, no lorem ipsum.
- Phone images: portrait. Desktop images: landscape (sidebar + content), roughly 16:10.
