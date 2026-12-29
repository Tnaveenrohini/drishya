# Next update: noted, not merged or released

Wait for the owner to say "update" before merging or releasing anything.

| Item | Where | State |
|---|---|---|
| Popcorn download screen, Wi-Fi only, Status clip/GIF, month card, Backup | PR #24 | Ready, tested on the emulator |
| Cutting films with Dolby or DTS sound | PR #24 | Ready, tested on the emulator; the player's own cut not run |
| Christmas / New Year mode | PR #23 | Ready |
| Pause button label | PR #21 | Ready |
| Animated buttons, look **B (Neon line)** | `notes/neon-buttons-draft.patch` | Chosen. Draft only: never built or tested |

## To finish the buttons
- Apply the patch on `claude/popcorn-download` at 272ea49 (`git apply`).
- Dock: the old bounce still runs together with the new movement; keep only the new one.
- Dock colour setting "Match app theme" now gives each tab its own neon colour; rename that label in en/te/hi/ta.
- Build, then check on the emulator in dark and light themes.
