# Resolver

Award ceremony resolver for ICPC-style contests.

During the last hour of a contest the scoreboard is frozen: results of the runs submitted in that
hour are hidden behind orange `?` cells. At the award ceremony the presenter walks the standings
from the bottom up and reveals those cells one at a time; every time a team solves something it
climbs to its new place, and once a team can no longer move, its award is shown full screen.

## Requirements

* Java 21

## Setup

Use the same config directory as [ICPC Live](https://github.com/icpc/live-v3). That's all.

Examples:

* [CLICS format (ICPC WF)](https://github.com/icpc/live-v3/blob/main/config/_examples/clics/settings.json)
* [Codeforces](https://github.com/icpc/live-v3/blob/main/config/_examples/codeforces/settings.json)
* …and every other system in [`config/_examples`](https://github.com/icpc/live-v3/tree/main/config/_examples)

You can customize the data the same way, with
[`advanced.json`](https://github.com/icpc/live-v3/blob/main/docs/advanced.json.md) and
`custom-fields.csv` in the config directory.

> [!IMPORTANT]
>
> Your CDS credentials must give access to the results of the submissions made during the freeze.
> Also CDS must export the freeze time. In case it does not, put the time in `advanced.json`:
>
> ```json
> { "type": "overrideContestSettings", "freezeTimeSeconds": 10800 }
> ```

### Awards

Awards come from the contest data. If your system does not provide them, declare them in
`advanced.json`:

```json
[
  {
    "type": "addKnownAwards",
    "medals": { "gold": 4, "silver": 4, "bronze": 4 },
    "championTitle": "Champion of the Contest",
    "rankAwardsMaxRank": 12
  }
]
```

#### Qualifiers

If the award has ID `qualified`, it is processed separately. This award
is not shown during the resolving process. After all results have been resolved,
each step highlights next team having such an award from top to the bottom.

```json
[
  {
    "type": "addAwardChain",
    "awards": { "id": "qualified", "citation": "Qualified to the next stage", "maxRank": 12 }
  }
]
```

## Launch

From a ZIP release:

```bash
./resolver.sh    # Unix-like systems
resolver.bat     # Windows
```

Or directly:

```bash
java -jar resolver.jar -c path/to/config --host-password 123456789 --view-password 12345678
```

Open in your browser:

* http://localhost:8002/host/ — the presenter view, you can control the resolver from here
* http://localhost:8002/ — the spectator view, you can only observe the ceremony

When everything is on one machine, you can just use:

```bash
java -jar resolver.jar -c path/to/config --local
```

It will open the browser automatically.

Passwords are optional, but strongly recommended. You can customize port with `-p`.

If you're using reverse proxy, make sure it forwards websockets. Also you can use `--base-path /prefix`.

## Appearance

You probably want to customize the screen shown for each team that received an award. To achieve that,
put SVG image in config directory or pass it via `--award-template`.

See example in [`award.svg`](src/main/resources/award.svg). SVG is text-based format, so you can use
substitutions — either in text tags, or in parameters for other tags. `{some.key}` is replaced with
the value and XML-escaped; `{!some.key}` is replaced as is, for urls and raw markup.

| Key | |
| --- | --- |
| `{award.id}`, `{award.citation}` | The award being handed out. |
| `{rank}`, `{solved}`, `{penalty}` | The team's final result. |
| `{contest.name}` | The name the contest system reports. Override it in `advanced.json` with `{ "type": "overrideContestSettings", "name": "…" }`. |
| `{team.fullName}`, `{team.displayName}`, `{team.id}`, `{team.hashTag}` | And everything else ICPC Live exposes about a team, including its custom fields both as `{team.customFields.x}` and as plain `{x}`. |
| `{org.fullName}`, `{org.displayName}`, `{org.country}` | The team's organization. |
| `{logo}`, `{flag}` | The organization logo and the country flag, ready to drop into an `<image href>`: a url when the contest system gives one, the file inlined when the contest data is a local package, and a transparent pixel when there is none — so a missing logo never becomes a broken-image icon on the big screen. |
| `{members}` | The team's people, one per line, contestants first, each followed by its role unless it is a plain contestant. Meant for a `<foreignObject>` block with `white-space: pre-line`. |
| `{memberCount}`, `{memberList.0.name}`, `{memberList.0.role}`, `{memberList.0.label}` | The same people one at a time, for a template that places each line itself. |
| `{awardBackground}` | The color from the visual config. A template paints its own canvas with it — see below. |
| `{media}` | Where the media directory is served, for a file the template names itself: `{media}/seal.png`. An award screen is a document of its own, so a plain relative path in it points somewhere else, and `{media}` is also what keeps it right under `--base-path`. |
| `{medal}` | `gold`, `silver`, `bronze` or `none`, guessed from the award id. |
| `{medalColor}` | A color to match `{medal}`. |
| `{teamNameSize}`, `{citationSize}`, `{membersSize}` | Font sizes that keep a long name, a long citation or a big squad inside the box the built-in template gives them. |


If the template does not have the same proportions as the screen, use `{awardBackground}` to fix white margins:

```xml
<style>
  svg { background: {awardBackground}; }
</style>
```

Also you can customize any part of the UI using [`visual-config.json`](src/main/resources/visual-config.json).

You can change the appearance using query parameters as well.

| Parameter | Example | Meaning |
| --- | --- | --- |
| `scale` | `/?scale=1.3` | Font scale. |
| `rows` | `/?rows=8` | Minimum rows. |
| `cursorRow` | `/?cursorRow=5` | How many teams are shown above the team being resolved. |
| `noControls` | `/host?noControls` | Hide the control bar by default |

## Keybindings

| Key | Button | What it does |
| --- | --- | --- |
| <kbd>→</kbd>, <kbd>Space</kbd>, <kbd>PgDn</kbd> | `→` | One step, with animation. |
| <kbd>Shift</kbd>+<kbd>→</kbd> | `Shift →` | One step, no animation. |
| <kbd>Ctrl</kbd>+<kbd>→</kbd> | `Ctrl →` | Fast resolve until the team solved more problems or until the next award. |
| <kbd>Ctrl</kbd>+<kbd>Shift</kbd>+<kbd>→</kbd> | | The same, without animation. |
| <kbd>Shift</kbd>+<kbd>,</kbd>, <kbd>Shift</kbd>+<kbd>.</kbd> | `1×` … `3×` | How fast <kbd>Ctrl</kbd>+<kbd>→</kbd> resolves: 1x, 1.5x, 2x (the default), 2.5x, 3x. |
| <kbd>←</kbd>, <kbd>PgUp</kbd> | `←` | One step back. |
| <kbd>Ctrl</kbd>+<kbd>←</kbd> | | Back to the previous group of teams. |
| <kbd>0</kbd> | `reset` | Back to the frozen standings. |
| <kbd>Ctrl</kbd>+<kbd>E</kbd> | | Jump to the final standings, before any team is announced as going on. |
| <kbd>Esc</kbd> | | Cut the running animation short. |
| <kbd>R</kbd> | `reload data` | Reload contest data. |
| <kbd>H</kbd> | `hide` | Hide or show the control bar. |
| <kbd>F</kbd> | | Full screen. |

## Development

The backend is Kotlin/Ktor, the frontend is React built with Vite. Node and pnpm are downloaded by
Gradle unless you pass `-Pnpm.download=false`, in which case the ones on your `PATH` are used.

```bash
# backend only, frontend served from the dev server
./gradlew run --args="-c path/to/config"

# frontend dev server with hot reload, proxying to the backend on :8002
cd frontend && pnpm install && pnpm dev

# a jar with the frontend baked in
./gradlew shadowJar

# the release ZIP, with example configs pulled from ICPC Live
./gradlew release

# checks
./gradlew lintKotlin test
cd frontend && pnpm exec eslint .
```

## License

MIT, see [LICENSE](LICENSE).
